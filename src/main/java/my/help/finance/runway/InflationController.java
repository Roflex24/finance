package my.help.finance.runway;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

@RestController
public class InflationController {
    private static final Logger log = LoggerFactory.getLogger(InflationController.class);
    private static final String CBR_ORIGIN = "https://www.cbr.ru";
    private static final String ACTUAL_PATH = "/hd_base/infl/";
    private static final String FORECAST_INDEX_PATH = "/dkp/mp_dec/decision_key_rate/";
    private static final Pattern COMMENTARY_PATH = Pattern.compile(
            FORECAST_INDEX_PATH + "comment_(\\d{8})/?");
    private static final Pattern END_OF_YEAR = Pattern.compile("4\\s*к\\s*(\\d{2}|\\d{4})(?:\\s.*)?", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern INFLATION_ROW = Pattern.compile("Инфляция,\\s*%,?\\s*г/г", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final String NUMBER = "([−-]?\\d+(?:[.,]\\d+)?)";
    private static final Pattern RATE = Pattern.compile(NUMBER);
    private static final Pattern RATE_RANGE = Pattern.compile(NUMBER + "(?:\\s*[-–—]\\s*" + NUMBER + ")?");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MM.uuuu").withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter PUBLICATION_DATE = DateTimeFormatter.ofPattern("ddMMuuuu").withResolverStyle(ResolverStyle.STRICT);
    private static final Duration REFRESH_INTERVAL = Duration.ofHours(6);
    private static final Duration RETRY_INTERVAL = Duration.ofMinutes(5);

    private final SourceCache<ActualIndicators> actualCache = new SourceCache<>();
    private final SourceCache<Forecast> forecastCache = new SourceCache<>();

    @GetMapping("/api/runway/inflation")
    public InflationResponse inflation() {
        var actual = actualCache.read("фактическая инфляция", () -> parseActual(fetch(ACTUAL_PATH)));
        var forecast = forecastCache.read("прогноз инфляции", () -> {
            Commentary commentary = findLatestCommentary(fetch(FORECAST_INDEX_PATH));
            return parseForecast(fetch(commentary.path()), commentary);
        });
        ActualIndicators indicators = actual.value();
        return new InflationResponse(indicators == null ? null : indicators.actual(), forecast.value(),
                indicators == null ? null : indicators.targetRatePct(), actual.stale(), forecast.stale());
    }

    private static Document fetch(String path) throws IOException {
        return Jsoup.connect(CBR_ORIGIN + path)
                .userAgent("Mozilla/5.0 (compatible; FinanceRunway/1.0)")
                .followRedirects(false)
                .timeout(3000)
                .get();
    }

    static ActualIndicators parseActual(Document document) throws IOException {
        YearMonth latest = null;
        ActualIndicators result = null;
        for (Element row : document.select("table.data tr")) {
            var cells = row.select("> td");
            if (cells.size() != 4) continue;
            YearMonth month;
            try {
                month = YearMonth.parse(cells.get(0).text(), MONTH);
            } catch (DateTimeParseException e) {
                continue;
            }
            BigDecimal rate = parseSingleRate(cells.get(2).text());
            if (rate != null && (latest == null || month.isAfter(latest))) {
                latest = month;
                result = new ActualIndicators(new Actual(month.toString(), rate), parseSingleRate(cells.get(3).text()));
            }
        }
        if (result == null) throw new IOException("В таблице Банка России нет опубликованных данных об инфляции");
        return result;
    }

    static Commentary findLatestCommentary(Document index) throws IOException {
        Commentary latest = null;
        for (Element link : index.select("a[href]")) {
            String path = link.attr("href");
            if (path.startsWith(CBR_ORIGIN)) path = path.substring(CBR_ORIGIN.length());
            var matcher = COMMENTARY_PATH.matcher(path);
            if (!matcher.matches()) continue;

            LocalDate date;
            try {
                date = LocalDate.parse(matcher.group(1), PUBLICATION_DATE);
            } catch (DateTimeParseException e) {
                continue;
            }
            if (latest == null || date.isAfter(latest.date())) {
                latest = new Commentary(date, FORECAST_INDEX_PATH + "comment_" + matcher.group(1) + "/");
            }
        }
        if (latest == null) throw new IOException("В материалах Банка России нет страницы среднесрочного прогноза");
        return latest;
    }

    static Forecast parseForecast(Document document, Commentary commentary) throws IOException {
        var rows = document.select("table#comment tr");
        for (int i = 1; i < rows.size(); i++) {
            var cells = rows.get(i).children();
            if (cells.isEmpty() || !INFLATION_ROW.matcher(normalizeSpace(cells.first().text())).matches()) continue;
            var headings = rows.get(i - 1).children();
            if (headings.size() != cells.size()) break;

            Map<Integer, BigDecimal> rates = new LinkedHashMap<>();
            for (int column = 1; column < headings.size(); column++) {
                var period = END_OF_YEAR.matcher(normalizeSpace(headings.get(column).text()));
                if (!period.matches()) continue;
                int year = Integer.parseInt(period.group(1));
                if (year < 100) year += commentary.date().getYear() / 100 * 100;
                if (year < commentary.date().getYear()) continue;

                // The caption is the previous forecast, displayed below the current value.
                Element value = cells.get(column).clone();
                value.select(".table-caption, sup").remove();
                var range = RATE_RANGE.matcher(normalizeSpace(value.text()));
                if (!range.matches()) throw new IOException("Не удалось прочитать прогноз инфляции на " + year + " год");
                BigDecimal low = decimal(range.group(1));
                BigDecimal high = range.group(2) == null ? low : decimal(range.group(2));
                if (low.compareTo(high) > 0 || !validRate(low) || !validRate(high)) {
                    throw new IOException("Некорректный прогноз инфляции на " + year + " год");
                }
                rates.put(year, low.add(high).divide(BigDecimal.valueOf(2)));
            }
            if (!rates.isEmpty()) return new Forecast(commentary.date().toString(), CBR_ORIGIN + commentary.path(), Map.copyOf(rates));
        }
        throw new IOException("В среднесрочном прогнозе Банка России не найдены годовые значения инфляции");
    }

    private static String normalizeSpace(String value) {
        return value.replaceAll("[\\p{Z}\\s]+", " ").trim();
    }

    private static BigDecimal parseSingleRate(String text) {
        if (!RATE.matcher(text).matches()) return null;
        BigDecimal rate = decimal(text);
        return validRate(rate) ? rate : null;
    }

    private static BigDecimal decimal(String text) {
        return new BigDecimal(text.replace(',', '.').replace('−', '-'));
    }

    private static boolean validRate(BigDecimal rate) {
        return rate.compareTo(BigDecimal.valueOf(-100)) > 0;
    }

    public record InflationResponse(Actual actual, Forecast forecast, BigDecimal targetRatePct,
                                    boolean actualStale, boolean forecastStale) {}

    public record Actual(String month, BigDecimal annualRatePct) {}

    public record Forecast(String publishedOn, String sourceUrl, Map<Integer, BigDecimal> rates) {}

    record ActualIndicators(Actual actual, BigDecimal targetRatePct) {}

    record Commentary(LocalDate date, String path) {}

    private record CachedValue<T>(T value, boolean stale) {}

    @FunctionalInterface
    private interface SourceLoader<T> {
        T load() throws IOException;
    }

    private static final class SourceCache<T> {
        private CachedValue<T> cached = new CachedValue<>(null, false);
        private Instant nextAttempt = Instant.EPOCH;

        synchronized CachedValue<T> read(String source, SourceLoader<T> loader) {
            if (Instant.now().isBefore(nextAttempt)) return cached;
            try {
                cached = new CachedValue<>(loader.load(), false);
                nextAttempt = Instant.now().plus(REFRESH_INTERVAL);
            } catch (IOException e) {
                log.warn("Не получены данные Банка России ({}): {}", source, e.getMessage());
                cached = new CachedValue<>(cached.value(), cached.value() != null);
                nextAttempt = Instant.now().plus(RETRY_INTERVAL);
            }
            return cached;
        }
    }
}
