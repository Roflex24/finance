package my.help.finance.runway;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InflationControllerTest {
    @Test
    void selectsMostRecentPublishedInflationAndTarget() throws Exception {
        var document = Jsoup.parse("""
                <table class="data">
                  <tr><th>Дата</th><th>Ключевая ставка, % годовых</th><th>Инфляция, % г/г</th><th>Цель по инфляции, %</th></tr>
                  <tr><td>11.2026</td><td>14,00</td><td>—</td><td>4,00</td></tr>
                  <tr><td>09.2026</td><td>14,00</td><td>6,35</td><td>4,00</td></tr>
                  <tr><td>10.2026</td><td>14,00</td><td>6,87</td><td>4,00</td></tr>
                </table>
                """);

        var result = InflationController.parseActual(document);
        assertThat(result.actual().month()).isEqualTo("2026-10");
        assertThat(result.actual().annualRatePct()).isEqualByComparingTo("6.87");
        assertThat(result.targetRatePct()).isEqualByComparingTo("4");
    }

    @Test
    void followsLatestReportOnOfficialHostOnly() throws Exception {
        var index = Jsoup.parse("""
                <a href="/dkp/mp_dec/decision_key_rate/comment_05082026/">Комментарий</a>
                <a href="https://example.com/dkp/mp_dec/decision_key_rate/comment_10022027/">Комментарий</a>
                <a href="//example.com/dkp/mp_dec/decision_key_rate/comment_10022027/">Комментарий</a>
                <a href="https://www.cbr.ru/dkp/mp_dec/decision_key_rate/comment_05112026">Комментарий</a>
                <a href="/dkp/mp_dec/decision_key_rate/comment_32122026/">Комментарий</a>
                """);

        var commentary = InflationController.findLatestCommentary(index);
        assertThat(commentary.date()).isEqualTo(LocalDate.of(2026, 11, 5));
        assertThat(commentary.path()).isEqualTo("/dkp/mp_dec/decision_key_rate/comment_05112026/");
    }

    @Test
    void usesCurrentYearEndValuesAndMidpointOfForecastRanges() throws Exception {
        var document = Jsoup.parse("""
                <table id="comment"><tbody>
                  <tr><td colspan="3"></td><th>Факт</th><th>Оценка</th><th colspan="3">Прогноз</th></tr>
                  <tr><td colspan="3"></td><th>4к25</th><th>3к26</th><th>4к26<br></th><th>4к27</th><th>4к28 (прогноз)</th></tr>
                  <tr>
                    <td colspan="3"><span>Инфляция, <br>%&nbsp;г/г</span></td>
                    <td>5,6</td><td>6,4</td>
                    <td><span class="nowrap">7,1&#8201;–&#8201;7,6</span><br><span><span class="table-caption">6,0-7,0</span></span></td>
                    <td>4,0<br><span class="table-caption">4,5</span></td>
                    <td>4,0</td>
                  </tr>
                </tbody></table>
                """);
        var commentary = new InflationController.Commentary(LocalDate.of(2026, 11, 5),
                "/dkp/mp_dec/decision_key_rate/comment_05112026/");

        var forecast = InflationController.parseForecast(document, commentary);
        assertThat(forecast.publishedOn()).isEqualTo("2026-11-05");
        assertThat(forecast.sourceUrl()).isEqualTo("https://www.cbr.ru/dkp/mp_dec/decision_key_rate/comment_05112026/");
        assertThat(forecast.rates()).containsOnlyKeys(2026, 2027, 2028);
        assertThat(forecast.rates().get(2026)).isEqualByComparingTo("7.35");
        assertThat(forecast.rates().get(2027)).isEqualByComparingTo(BigDecimal.valueOf(4));
    }

    @Test
    void failsExplicitlyIfSourceStructureChanges() {
        var document = Jsoup.parse("<table><tr><td>Нет данных</td></tr></table>");
        var commentary = new InflationController.Commentary(LocalDate.of(2026, 11, 5),
                "/dkp/mp_dec/decision_key_rate/comment_05112026/");

        assertThatThrownBy(() -> InflationController.parseActual(document)).isInstanceOf(IOException.class);
        assertThatThrownBy(() -> InflationController.parseForecast(document, commentary)).isInstanceOf(IOException.class);
    }
}
