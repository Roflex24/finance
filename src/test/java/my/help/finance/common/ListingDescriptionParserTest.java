package my.help.finance.common;

import my.help.finance.avito.entity.Apartment;
import my.help.finance.avito.service.AvitoDetailPageParserService;
import my.help.finance.cian.entity.CianApartment;
import my.help.finance.cian.service.CianDetailPageParserService;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class ListingDescriptionParserTest {
    @Test
    void prefersVisibleDescriptionAndPreservesParagraphsWithoutMarkup() {
        var root = Jsoup.parse("""
                <div itemprop="description"><p>Собственник &amp; семья.</p><p>Торг.<br>После просмотра.</p><script>alert(1)</script></div>
                <script type="application/ld+json">{"@type":"Apartment","description":"Metadata"}</script>
                """);
        assertThat(ListingDescriptionParser.parse(root, "[itemprop=description]"))
                .contains("Собственник & семья.", "\n", "Торг.", "После просмотра.")
                .doesNotContain("<", "alert", "Metadata");
    }

    @Test
    void readsJsonLdGraphAndIgnoresUnrelatedOrBrokenMetadata() {
        var root = Jsoup.parse("""
                <script type="application/ld+json">broken</script>
                <script type="application/ld+json">{"@type":"Organization","description":"Agency"}</script>
                <script type="application/ld+json">{"@graph":[{"@type":["Apartment"],"description":"<p>Прямая продажа.</p>"}]}</script>
                """);
        assertThat(ListingDescriptionParser.parse(root)).isEqualTo("Прямая продажа.");
        assertThat(ListingDescriptionParser.parse(Jsoup.parse("<p>Навигация сайта</p>"))).isNull();
    }

    @Test
    void bothDetailParsersKeepExistingDescriptionWhenNewPageHasNone() {
        var avito = new Apartment();
        avito.setAvitoId("123");
        avito.setDescription("Сохранённое описание");
        var avitoParser = new AvitoDetailPageParserService();
        assertThat(avitoParser.enrichFromDetailHtml(avito, "<h1 data-marker='item-view/title-info'>Квартира</h1>" )).isTrue();
        assertThat(avito.getDescription()).isEqualTo("Сохранённое описание");
        var cian = new CianApartment();
        cian.setCianId("123");
        cian.setDescription("Сохранённое описание");
        var cianParser = new CianDetailPageParserService();
        String html = "<link rel='canonical' href='https://nn.cian.ru/sale/flat/123/'><h1>Квартира</h1><span data-mark='MainPrice'>8000000 ₽</span>";
        assertThat(cianParser.enrichFromDetailHtml(cian, html)).isTrue();
        assertThat(cian.getDescription()).isEqualTo("Сохранённое описание");
        assertThat(cianParser.enrichFromDetailHtml(cian, html.replace("/123/", "/999/") + "<div data-name='Description'>Чужое описание</div>")).isFalse();
        assertThat(cian.getDescription()).isEqualTo("Сохранённое описание");
        assertThat(cianParser.enrichFromDetailHtml(cian, html + "<div data-name='Description'>Новое описание</div>")).isTrue();
        assertThat(cian.getDescription()).isEqualTo("Новое описание");
    }
}
