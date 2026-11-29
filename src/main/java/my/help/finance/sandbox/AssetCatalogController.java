package my.help.finance.sandbox;

import lombok.RequiredArgsConstructor;
import my.help.finance.avito.repository.ApartmentRepository;
import my.help.finance.avito.service.AvitoUrls;
import my.help.finance.cian.repository.CianApartmentRepository;
import my.help.finance.cian.service.CianUrls;
import my.help.finance.common.exception.BusinessValidationException;
import my.help.finance.invest.bond.BondDailyData;
import my.help.finance.invest.bond.BondDailyDataRepository;
import my.help.finance.invest.deposit.DepositRateEntity;
import my.help.finance.invest.deposit.DepositRateRepository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

@RestController
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AssetCatalogController {
    private static final ZoneId MOSCOW = ZoneId.of("Europe/Moscow");
    private static final DateTimeFormatter DISPLAY_DATE = DateTimeFormatter.ofPattern("dd.MM.uuuu");
    private static final Comparator<AssetCatalogItem> BY_NAME = Comparator
            .comparing(AssetCatalogItem::name, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(AssetCatalogItem::id);

    private final BondDailyDataRepository bondRepository;
    private final DepositRateRepository depositRepository;
    private final ApartmentRepository avitoRepository;
    private final CianApartmentRepository cianRepository;

    @GetMapping("/api/asset-sandbox/catalog")
    public List<AssetCatalogItem> catalog(@RequestParam(defaultValue = "") String type) {
        List<AssetCatalogItem> items = switch (type) {
            case "bond" -> bonds();
            case "deposit" -> deposits();
            case "property" -> properties();
            default -> throw new BusinessValidationException("Укажите тип актива для каталога");
        };
        return items.stream().sorted(BY_NAME).toList();
    }

    private List<AssetCatalogItem> bonds() {
        LocalDate today = LocalDate.now(MOSCOW);
        Set<String> seen = new HashSet<>();
        List<AssetCatalogItem> result = new ArrayList<>();
        for (BondDailyData bond : bondRepository.findLatestSnapshot()) {
            Double quote = positive(bond.getPrice());
            LocalDate maturity = parseDate(bond.getMaturityDate());
            String bondType = bond.getBondTypeDisplay();
            if (quote == null || maturity != null && !maturity.isAfter(today)
                    || bondType != null && bondType.toLowerCase(Locale.ROOT).contains("валют")
                    || !seen.add(bond.getSecid())) {
                continue;
            }

            // The stored quote converts a percentage of nominal to rubles using a 1,000-ruble nominal.
            BigDecimal price = BigDecimal.valueOf(quote);
            if (bond.getFaceValue() != null && bond.getFaceValue() > 0) {
                price = price.multiply(BigDecimal.valueOf(bond.getFaceValue())).movePointLeft(3);
            }
            price = price.setScale(2, RoundingMode.HALF_UP);
            if (price.signum() == 0) continue;

            String detail = bond.getIsin();
            if (maturity != null) detail += " · Погашение " + maturity.format(DISPLAY_DATE);
            result.add(new AssetCatalogItem("bond:" + bond.getSecid(), "bond",
                    valueOr(bond.getShortname(), bond.getSecid()), detail, price, positive(bond.getYield()),
                    bond.getDate().toString(), "Мосбиржа", "/page/ofz"));
        }
        return result;
    }

    private List<AssetCatalogItem> deposits() {
        Set<DepositOffer> seen = new HashSet<>();
        List<AssetCatalogItem> result = new ArrayList<>();
        for (DepositRateEntity deposit : depositRepository.findLatestSnapshot()) {
            String bank = valueOr(deposit.getBankName(), null);
            String interestPayment = valueOr(deposit.getPercentCalculation(), null);
            Double rate = positive(deposit.getRateMin());
            if (bank == null || !seen.add(new DepositOffer(bank, interestPayment, rate))) continue;
            result.add(new AssetCatalogItem("deposit:" + deposit.getId(), "deposit", bank,
                    interestPayment, null, rate, deposit.getParseDate().toString(), "Банки.ру", "/page/deposits"));
        }
        return result;
    }

    private List<AssetCatalogItem> properties() {
        var avito = avitoRepository.findAll().stream().map(property -> property(
                "avito:" + property.getAvitoId(), property.getTitle(), property.getAddress(), property.getPrice(),
                property.getCurrency(), property.getUpdatedAt(), "Авито", AvitoUrls.offerUrl(property.getUrl()), "/page/avito"));
        var cian = cianRepository.findAll().stream().map(property -> property(
                "cian:" + property.getCianId(), property.getTitle(), property.getAddress(), property.getPrice(),
                property.getCurrency(), property.getUpdatedAt(), "Циан",
                property.getUrl() == null ? null : CianUrls.offerUrl(property.getUrl()), "/page/cian"));
        return Stream.concat(avito, cian).filter(Objects::nonNull).toList();
    }

    private static AssetCatalogItem property(String id, String title, String address, Long price, String currency,
                                             LocalDateTime updatedAt, String source, String url, String fallbackUrl) {
        if (price == null || price <= 0 || !"RUB".equalsIgnoreCase(valueOr(currency, "RUB"))
                || url != null && url.contains("/rent/flat/")) {
            return null;
        }
        String name = valueOr(title, valueOr(address, "Недвижимость"));
        String detail = name.equals(address) ? null : valueOr(address, null);
        String asOf = updatedAt == null ? null : updatedAt.toLocalDate().toString();
        return new AssetCatalogItem(id, "property", name, detail, BigDecimal.valueOf(price),
                null, asOf, source, valueOr(url, fallbackUrl));
    }

    private static String valueOr(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.strip();
    }

    private static Double positive(Double value) {
        return value != null && Double.isFinite(value) && value > 0 ? value : null;
    }

    private static LocalDate parseDate(String date) {
        if (date == null || date.isBlank()) return null;
        try {
            return LocalDate.parse(date);
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    public record AssetCatalogItem(String id, String type, String name, String detail, BigDecimal price,
                                   Double annualRatePct, String asOf, String source, String sourceUrl) {}

    private record DepositOffer(String bank, String interestPayment, Double rate) {}
}
