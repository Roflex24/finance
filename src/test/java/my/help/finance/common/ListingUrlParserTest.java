package my.help.finance.common;

import my.help.finance.avito.entity.Apartment;
import my.help.finance.avito.service.AvitoDetailPageParserService;
import my.help.finance.avito.service.AvitoUrls;
import my.help.finance.cian.service.CianUrls;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class ListingUrlParserTest {
    @Test
    void readsCanonicalOpenGraphAndJsonLdForBothSources() {
        for (String source : new String[]{"avito", "cian"}) {
            String path = source.equals("avito") ? "/city/kvartiry/flat_123" : "/sale/flat/123/";
            java.util.function.Function<String, String> normalize = source.equals("avito") ? AvitoUrls::offerUrl : CianUrls::offerUrl;
            String expected = "https://www." + source + ".ru" + path;
            for (String html : new String[]{
                    "<link rel='canonical' href='" + path + "?tracking=1#photo'>",
                    "<head><link itemprop='url' href='" + path + "'></head>",
                    "<meta property='og:url' content='" + expected + "'>",
                    "<script type='application/ld+json'>{\"@graph\":[{\"@type\":\"Apartment\",\"url\":\"" + expected + "\"}]}</script>"}) {
                assertThat(ListingUrlParser.parse(Jsoup.parse(html), normalize)).isEqualTo(expected);
            }
            assertThat(normalize.apply("https://" + source + ".ru.evil.test" + path)).isNull();
            assertThat(normalize.apply("https://user@www." + source + ".ru" + path)).isNull();
            assertThat(normalize.apply("javascript:alert(1)")).isNull();
        }
    }

    @Test
    void readsSeoCanonicalUrlFromPlainAndEscapedAvitoState() {
        String url = "https://www.avito.ru/nizhniy_novgorod/kvartiry/3-k._kvartira_744_m_1212_et._8120561663";
        String json = "{\"slide\":null,\"seo\":{\"canonicalUrl\":\"" + url + "\",\"description\":\"3-к. квартира\"}}";
        for (String state : new String[]{json, "JSON.parse(\"" + json.replace("\"", "\\\"") + "\")"}) {
            String html = "<h1 data-marker='item-view/title-info'>Квартира</h1><script>" + state + "</script>";
            var apartment = new Apartment();
            var parser = new AvitoDetailPageParserService();
            assertThat(parser.enrichFromDetailHtml(apartment, html)).isTrue();
            assertThat(apartment.getAvitoId()).isEqualTo("8120561663");
            assertThat(apartment.getUrl()).isEqualTo(url);
            assertThat(parser.enrichFromDetailHtml(apartment, html.replace("8120561663", "123"))).isFalse();
            assertThat(apartment.getUrl()).isEqualTo(url);
        }
    }

    @Test
    void readsAvitoDetailLinkOnlyForTheDisplayedId() {
        var apartment = new Apartment();
        String html = "<h1 data-marker='item-view/title-info'>Квартира</h1>"
                + "<span data-marker='item-view/item-id'>№ 123</span>"
                + "<a href='/city/flat_999'>Похожая квартира</a>"
                + "<a href='/city/flat_123?from=share'>Поделиться</a>";
        assertThat(new AvitoDetailPageParserService().enrichFromDetailHtml(apartment, html)).isTrue();
        assertThat(apartment.getUrl()).isEqualTo("https://www.avito.ru/city/flat_123");
    }

    @Test
    void avitoUsesOpenGraphIdentityAndRejectsAnotherListingBeforeMutating() {
        var apartment = new Apartment();
        var parser = new AvitoDetailPageParserService();
        String html = "<h1 data-marker='item-view/title-info'>Квартира</h1><meta property='og:url' content='https://www.avito.ru/city/flat_123'>";
        assertThat(parser.enrichFromDetailHtml(apartment, html)).isTrue();
        assertThat(apartment.getAvitoId()).isEqualTo("123");
        assertThat(apartment.getUrl()).isEqualTo("https://www.avito.ru/city/flat_123");
        assertThat(parser.enrichFromDetailHtml(apartment, html.replace("_123", "_999"))).isFalse();
        assertThat(apartment.getUrl()).endsWith("_123");
        assertThat(parser.enrichFromDetailHtml(apartment, "<h1 data-marker='item-view/title-info'>Квартира</h1>")).isTrue();
        assertThat(apartment.getUrl()).endsWith("_123");
    }
}
