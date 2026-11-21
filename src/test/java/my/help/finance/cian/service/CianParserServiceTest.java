package my.help.finance.cian.service;

import my.help.finance.cian.entity.CianApartment;
import my.help.finance.cian.repository.CianApartmentRepository;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CianParserServiceTest {
    private final CianApartmentRepository repository = mock(CianApartmentRepository.class);
    private final CianDetailPageParserService details = new CianDetailPageParserService();
    private final CianParserService parser = new CianParserService(repository, details);

    @Test
    void parsesCardsDeduplicatesLinksAndRejectsForeignHosts() {
        var items = parser.parseHtml("""
            <article data-name="CardComponent">
              <a href="https://nn.cian.ru/sale/flat/123/?utm_source=test">Объявление</a>
              <a href="https://nn.cian.ru/sale/flat/123/">Фото</a>
              <span data-mark="OfferTitle">2-комн. квартира, 60,5 м², 3/9 эт.</span>
              <span data-mark="MainPrice">9 500 000 ₽</span>
              <div data-name="Geo">Нижний Новгород, ул. Тестовая, 1</div>
            </article>
            <a href="https://evil.test/sale/flat/999/">Foreign</a>
            <a href="https://cian.ru.evil.test/sale/flat/999/">Lookalike</a>
            <a href="/sale/house/999/">House</a>
            <a href="/sale/flat/456/">Relative</a>
            """);
        assertThat(items).hasSize(2);
        var first = items.getFirst();
        assertThat(first.getCianId()).isEqualTo("123");
        assertThat(first.getUrl()).isEqualTo("https://nn.cian.ru/sale/flat/123/");
        assertThat(first.getPrice()).isEqualTo(9500000L);
        assertThat(first.getTotalArea()).isEqualTo(60.5);
        assertThat(first.getRooms()).isEqualTo(2);
        assertThat(first.getFloor()).isEqualTo(3);
        assertThat(first.getTotalFloors()).isEqualTo(9);
        assertThat(items.getLast().getUrl()).isEqualTo("https://www.cian.ru/sale/flat/456/");
    }

    @Test
    void parsesJsonLdAndDoesNotVisitWrongListingOrCaptcha() {
        var apartment = new CianApartment();
        apartment.setCianId("123");
        String html = """
            <link rel="canonical" href="https://nn.cian.ru/sale/flat/123/">
            <script type="application/ld+json">
            {"@type":"Apartment","name":"Квартира","floorSize":{"value":50},
             "offers":{"price":"7500000.00","priceCurrency":"RUB"},
             "geo":{"latitude":56.32,"longitude":44.0},
             "address":{"addressLocality":"Нижний Новгород","streetAddress":"ул. Тестовая, 1"}}
            </script>
            """;
        assertThat(details.enrichFromDetailHtml(apartment, html)).isTrue();
        assertThat(apartment.getPrice()).isEqualTo(7500000L);
        assertThat(apartment.getPricePerMeter()).isEqualTo(150000L);
        assertThat(apartment.getLatitude()).isEqualTo(56.32);
        assertThat(details.enrichFromDetailHtml(apartment, html.replace("/123/", "/999/"))).isFalse();
        assertThat(details.enrichFromDetailHtml(apartment, "<h1>Подтвердите, что вы человек</h1>")).isFalse();
        assertThat(apartment.getPrice()).isEqualTo(7500000L);
    }

    @Test
    void repeatedImportsUpdatePriceAndPreserveDetailData() {
        var existing = new CianApartment();
        existing.setCianId("123");
        existing.setDetailVisited(true);
        existing.setYearBuilt(2000);
        when(repository.findByCianId("123")).thenReturn(Optional.of(existing));
        when(repository.save(any())).thenAnswer(call -> call.getArgument(0));
        String html = "<article><a href='/sale/flat/123/'>Квартира</a><span data-mark='MainPrice'>8000000 ₽</span></article>";
        var saved = parser.parseAndSaveMultiple(List.of(html, html));
        assertThat(saved).hasSize(1);
        assertThat(saved.getFirst().getPrice()).isEqualTo(8000000L);
        assertThat(saved.getFirst().getYearBuilt()).isEqualTo(2000);
        assertThat(saved.getFirst().getDetailVisited()).isTrue();
        verify(repository, times(1)).save(existing);
    }

    @Test
    void reportsEmptyOrBlockedSearchAndValidatesBotUrls() {
        assertThatThrownBy(() -> parser.parseHtml("<h1>Captcha</h1>"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("не найдены");
        for (String url : List.of("file:///C:/test", "https://evil.test/", "https://cian.ru@evil.test/", "http://cian.ru/"))
            assertThatThrownBy(() -> CianUrls.validate(url)).isInstanceOf(IllegalArgumentException.class);
        assertThat(CianUrls.validate("https://nn.cian.ru/kupit-kvartiru/")).contains("nn.cian.ru");
    }
}
