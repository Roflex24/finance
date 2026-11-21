package my.help.finance;

import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "navigation.home-url=https://portal.example/",
        "spring.datasource.url=jdbc:h2:mem:finance;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.liquibase.enabled=false"
})
class FinanceApplicationTests {
    @Autowired EntityManagerFactory entityManagerFactory;
    @Autowired JdbcTemplate jdbc;
    @Autowired my.help.finance.avito.repository.ApartmentRepository avito;
    @Autowired my.help.finance.cian.repository.CianApartmentRepository cian;
    @LocalServerPort int port;

    @Test
    void importsFavoriteApartmentsOnceAndPreservesDetailedFields() throws Exception {
        String html = """
                <favorite-items-list><script data-mfe-state="true" type="mime/invalid">
                {"state":{"favoriteItems":{"items":[
                  {"item":{"id":321,"categoryId":24,"uri":"/city/kvartiry/flat_321?context=123",
                           "title":"Квартира","address":"ул. Мира","price":{"formattedValue":"9 800 000 ₽"},"isActive":true}},
                  {"item":{"id":323,"categoryId":24,"isActive":false}},
                  {"item":{"id":322,"categoryId":1,"uri":"/city/other_322"}},
                  {"pageFeatures":{}}
                ]}}}</script></favorite-items-list>
                """;
        var apartment = new my.help.finance.avito.entity.Apartment();
        apartment.setAvitoId("321");
        apartment.setDescription("Подробное описание");
        avito.save(apartment);
        avito.save(my.help.finance.avito.entity.Apartment.builder().avitoId("323").build());
        avito.save(my.help.finance.avito.entity.Apartment.builder().avitoId("324").build());
        try {
            var json = new com.fasterxml.jackson.databind.ObjectMapper();
            var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/apartments/parse-html"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(java.util.Map.of("html", html))))
                    .build();
            var client = HttpClient.newHttpClient();
            for (int attempt = 0; attempt < 2; attempt++) {
                var response = client.send(request, HttpResponse.BodyHandlers.ofString());
                assertThat(response.statusCode()).isEqualTo(200);
                var rows = json.readTree(response.body());
                assertThat(rows.size()).isOne();
                assertThat(rows.get(0).path("url").asText()).isEqualTo("https://www.avito.ru/city/kvartiry/flat_321");
                assertThat(rows.get(0).path("price").asLong()).isEqualTo(9800000L);
                assertThat(rows.get(0).path("description").asText()).isEqualTo("Подробное описание");
                assertThat(avito.findAll()).extracting("avitoId").containsExactly("321");
            }
        } finally {
            avito.deleteById(apartment.getId());
        }
    }

    @Test
    void incompleteFavoritesPreserveApartmentsAndCompleteEmptyFavoritesClearThem() {
        var parser = new my.help.finance.avito.service.AvitoParserService(avito,
                new my.help.finance.avito.service.AvitoDetailPageParserService());
        String empty = """
                <favorite-items-list><script data-mfe-state="true">
                {"state":{"favoriteItems":{"isListResponseSuccessful":true,"items":[]},
                "favoritesWidgets":{"categories":{"options":{"24":{"count":0}}}}}}</script></favorite-items-list>
                """;
        var saved = avito.save(my.help.finance.avito.entity.Apartment.builder().avitoId("325").build());
        try {
            org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                    parser.parseAndSaveMultiple(java.util.List.of(empty.replace("\"count\":0", "\"count\":1"))))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(avito.existsById(saved.getId())).isTrue();
            assertThat(parser.parseAndSaveMultiple(java.util.List.of(empty))).isEmpty();
            assertThat(avito.count()).isZero();
        } finally {
            avito.deleteById(saved.getId());
        }
    }

    @Test
    void importsClipboardHtmlAndRejectsWrongApartmentForBothSources() throws Exception {
        var client = HttpClient.newHttpClient();
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        String avitoHtml = """
                <meta property="og:url" content="https://www.avito.ru/city/kvartiry/test_123456">
                <h1 data-marker="item-view/title-info">Квартира</h1>
                <div data-marker="domoteka-entry-block"><h2>Проверка в Росреестре</h2>
                  <p data-marker="TeaserData.item">1 собственник</p>
                  <p data-marker="TeaserData.item">Обременение зарегистрировано<span hidden>подсказка</span></p>
                </div>
                <div data-marker="item-view/item-description"><p>Один собственник.</p><p>Торг после просмотра.</p></div>
                <span data-marker="item-view/item-price">8000000 ₽</span>
                """;
        String cianHtml = """
                <meta property="og:url" content="https://nn.cian.ru/sale/flat/123456/">
                <h1>Квартира</h1><span data-mark="MainPrice">8000000 ₽</span>
                <div data-name="Description"><p>Один собственник.</p><p>Торг после просмотра.</p></div>
                """;
        try {
            for (String source : new String[]{"avito", "cian"}) {
                String api = "http://localhost:" + port + "/api/" + (source.equals("cian") ? "cian/" : "") + "apartments";
                String html = source.equals("cian") ? cianHtml : avitoHtml;
                var response = client.send(HttpRequest.newBuilder(URI.create(api + "/parse-html"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(java.util.Map.of("html", html))))
                        .build(), HttpResponse.BodyHandlers.ofString());
                assertThat(response.statusCode()).isEqualTo(200);
                assertThat(response.body()).contains("8000000", "123456");
                String description = source.equals("cian") ? cian.findByCianId("123456").orElseThrow().getDescription()
                        : avito.findByAvitoId("123456").orElseThrow().getDescription();
                assertThat(description).contains("Один собственник.", "Торг после просмотра.").doesNotContain("<p>");
                var prompt = client.send(HttpRequest.newBuilder(URI.create(api + "/analysis/prompt?listingId=123456")).build(), HttpResponse.BodyHandlers.ofString());
                assertThat(prompt.statusCode()).isEqualTo(200);
                String savedUrl = source.equals("cian") ? cian.findByCianId("123456").orElseThrow().getUrl()
                        : avito.findByAvitoId("123456").orElseThrow().getUrl();
                assertThat(savedUrl).isEqualTo(source.equals("cian") ? "https://nn.cian.ru/sale/flat/123456/" : "https://www.avito.ru/city/kvartiry/test_123456");
                assertThat(json.readTree(prompt.body()).get("prompt").asText()).contains(description, savedUrl);
                if (source.equals("avito")) {
                    String registry = "1 собственник\nОбременение зарегистрировано";
                    assertThat(avito.findByAvitoId("123456").orElseThrow().getRegistryCheck()).isEqualTo(registry);
                    assertThat(json.readTree(prompt.body()).get("prompt").asText()).contains(registry);
                }

                for (boolean wrongId : new boolean[]{true, false}) {
                    String update = html.replace("8000000", "9000000");
                    if (wrongId) update = update.replace("123456", "999999");
                    var result = client.send(HttpRequest.newBuilder(URI.create(api + "/123456/parse-html"))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(java.util.Map.of("html", update))))
                            .build(), HttpResponse.BodyHandlers.ofString());
                    assertThat(result.statusCode()).isEqualTo(wrongId ? 400 : 200);
                    Long price = source.equals("cian") ? cian.findByCianId("123456").orElseThrow().getPrice()
                            : avito.findByAvitoId("123456").orElseThrow().getPrice();
                    assertThat(price).isEqualTo(wrongId ? 8000000L : 9000000L);
                }
                var empty = client.send(HttpRequest.newBuilder(URI.create(api + "/parse-html"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"html\":\"\"}"))
                        .build(), HttpResponse.BodyHandlers.ofString());
                assertThat(empty.statusCode()).isEqualTo(400);
            }
        } finally { avito.deleteAll(); cian.deleteAll(); }
    }

    @Test
    void runsWithOnlyItsOwnEntitiesAndPages() throws Exception {
        assertThat(entityManagerFactory.getMetamodel().getEntities()).isNotEmpty().allSatisfy(entity ->
                assertThat(entity.getJavaType().getPackageName()).startsWith("my.help.finance"));
        assertThat(jdbc.queryForObject("select count(*) from accounts", Long.class)).isZero();
        var client = HttpClient.newHttpClient();
        var response = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/page/finance")).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).containsIgnoringCase("<html");
        assertThat(entityManagerFactory.getMetamodel().getEntities()).noneMatch(e -> e.getName().startsWith("Chat"));
    }

    @Test
    void apartmentPagesAndApisKeepSourcesSeparate() throws Exception {
        var client = HttpClient.newHttpClient();
        String base = "http://localhost:" + port;
        for (String page : new String[]{"apartments", "avito", "cian", "cian/analysis"}) {
            var response = client.send(HttpRequest.newBuilder(URI.create(base + "/page/" + page)).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            if (page.equals("apartments")) assertThat(response.body()).contains("/page/avito", "/page/cian");
            if (page.equals("cian")) assertThat(response.body()).contains("/api/cian/apartments").doesNotContain("/api/apartments");
        }
        var first = new my.help.finance.avito.entity.Apartment();
        first.setAvitoId("same-id");
        first.setTitle("Avito only");
        avito.save(first);
        var second = new my.help.finance.cian.entity.CianApartment();
        second.setCianId("same-id");
        second.setTitle("Cian only");
        second.setPrice(8000000L);
        cian.save(second);
        try {
            var response = client.send(HttpRequest.newBuilder(URI.create(base + "/api/cian/apartments")).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(response.body()).contains("Cian only").doesNotContain("Avito only");
            var prompt = client.send(HttpRequest.newBuilder(URI.create(base + "/api/cian/apartments/analysis/prompt")).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(prompt.statusCode()).isEqualTo(200);
            assertThat(prompt.body()).contains("8000000");
            var delete = client.send(HttpRequest.newBuilder(URI.create(base + "/api/cian/apartments")).DELETE().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(delete.statusCode()).isEqualTo(204);
            assertThat(cian.count()).isZero();
            assertThat(avito.findByAvitoId("same-id")).isPresent();
        } finally {
            avito.deleteAll();
            cian.deleteAll();
        }
    }
    @Test
    void navigationUsesConfiguredAddresses() throws Exception {
        var client = HttpClient.newHttpClient();
        var response = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/home")).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(302);
        assertThat(response.headers().firstValue("Location")).contains("https://portal.example/");
        for (String path : new String[] {"/page/finance", "/page/analysis", "/page/cian", "/page/cian/analysis", "/page/avito"}) {
            var page = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(page.statusCode()).isEqualTo(200);
            assertThat(page.body()).contains("/home").doesNotContain("/page/ai/chat", "AI Chat");
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"avito", "cian"})
    void searchFiltersPersistAndValidateUrls(String source) throws Exception {
        var client = HttpClient.newHttpClient();
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        String api = "http://localhost:" + port + "/api/" + source + "/search-filters";
        try {
            for (String name : new String[]{"Первый", "Второй"}) {
                var created = client.send(HttpRequest.newBuilder(URI.create(api))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(java.util.Map.of(
                                "name", name, "url", "https://www." + source + ".ru/kvartiry?f=test&price=100"))))
                        .build(), HttpResponse.BodyHandlers.ofString());
                assertThat(created.statusCode()).isEqualTo(201);
            }
            var listed = client.send(HttpRequest.newBuilder(URI.create(api)).build(), HttpResponse.BodyHandlers.ofString());
            var items = json.readTree(listed.body());
            assertThat(items.size()).isEqualTo(2);
            String other = source.equals("cian") ? "avito" : "cian";
            var otherList = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/" + other + "/search-filters")).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(json.readTree(otherList.body()).size()).isZero();
            long id = items.get(0).get("id").asLong();
            String url = "https://" + source + ".ru/kvartiry?f=changed&price=200";
            var updated = client.send(HttpRequest.newBuilder(URI.create(api + "/" + id))
                    .header("Content-Type", "application/json")
                    .PUT(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(java.util.Map.of("name", "Новый", "url", url))))
                    .build(), HttpResponse.BodyHandlers.ofString());
            assertThat(updated.statusCode()).isEqualTo(200);
            assertThat(jdbc.queryForObject("select url from " + source + "_search_filters where id = ?", String.class, id)).isEqualTo(url);
            for (String invalid : new String[]{"javascript:alert(1)", "https://" + source + ".ru.evil.test/", "https://" + source + ".ru@evil.test/", "https://" + (source.equals("cian") ? "avito" : "cian") + ".ru/", "", "https://example.org/"}) {
                var rejected = client.send(HttpRequest.newBuilder(URI.create(api + "/" + id))
                        .header("Content-Type", "application/json")
                        .PUT(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(java.util.Map.of("name", "Bad", "url", invalid))))
                        .build(), HttpResponse.BodyHandlers.ofString());
                assertThat(rejected.statusCode()).isEqualTo(400);
            }
            assertThat(jdbc.queryForObject("select name from " + source + "_search_filters where id = ?", String.class, id)).isEqualTo("Новый");
            var deleted = client.send(HttpRequest.newBuilder(URI.create(api + "/" + id)).DELETE().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(deleted.statusCode()).isEqualTo(204);
            assertThat(jdbc.queryForObject("select count(*) from " + source + "_search_filters", Long.class)).isEqualTo(1);
            var missing = client.send(HttpRequest.newBuilder(URI.create(api + "/" + id)).DELETE().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(missing.statusCode()).isEqualTo(404);
        } finally {
            jdbc.update("delete from " + source + "_search_filters");
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"avito", "cian"})
    void purchasePromptUsesSelectedListingAndHandlesMissingData(String source) throws Exception {
        var a = new my.help.finance.avito.entity.Apartment();
        a.setAvitoId("purchase-target");
        a.setTitle("Avito selected apartment");
        a.setRooms(2); a.setTotalArea(50.0);
        avito.save(a);
        var c = new my.help.finance.cian.entity.CianApartment();
        c.setCianId("purchase-target");
        c.setTitle("Cian selected apartment");
        c.setRooms(2); c.setTotalArea(50.0);
        cian.save(c);
        try {
            var client = HttpClient.newHttpClient();
            String api = "http://localhost:" + port + "/api/" + (source.equals("cian") ? "cian/" : "") + "apartments/analysis/prompt";
            var response = client.send(HttpRequest.newBuilder(URI.create(api + "?listingId=purchase-target")).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            String prompt = new com.fasterxml.jackson.databind.ObjectMapper().readTree(response.body()).get("prompt").asText();
            assertThat(prompt).contains(source.equals("cian") ? "Cian selected apartment" : "Avito selected apartment")
                    .doesNotContain(source.equals("cian") ? "Avito selected apartment" : "Cian selected apartment")
                    .contains("Вопросы продавцу", "Чек-лист просмотра", "Рекомендуемая цена", "Торг:", "Цена: неизвестно", "Кандидатов нет");
            var missing = client.send(HttpRequest.newBuilder(URI.create(api + "?listingId=does-not-exist")).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(missing.statusCode()).isEqualTo(404);
        } finally {
            avito.deleteAll(); cian.deleteAll();
        }
    }
}
