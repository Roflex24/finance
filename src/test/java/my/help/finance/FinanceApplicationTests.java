package my.help.finance;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManagerFactory;
import my.help.finance.avito.entity.Apartment;
import my.help.finance.cian.entity.CianApartment;
import my.help.finance.invest.bond.BondDailyData;
import my.help.finance.invest.bond.BondDailyDataRepository;
import my.help.finance.invest.deposit.DepositRateEntity;
import my.help.finance.invest.deposit.DepositRateRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "navigation.home-url=https://portal.example/",
        "spring.datasource.url=jdbc:h2:mem:finance;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.liquibase.enabled=false"
})
class FinanceApplicationTests {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired EntityManagerFactory entityManagerFactory;
    @Autowired JdbcTemplate jdbc;
    @Autowired my.help.finance.avito.repository.ApartmentRepository avito;
    @Autowired my.help.finance.cian.repository.CianApartmentRepository cian;
    @Autowired BondDailyDataRepository bonds;
    @Autowired DepositRateRepository depositRates;
    @LocalServerPort int port;

    @Test
    void assetSandboxPageAndBrowserResourcesAreAvailable() throws Exception {
        var client = HttpClient.newHttpClient();
        String root = "http://localhost:" + port;
        var page = client.send(HttpRequest.newBuilder(URI.create(root + "/page/asset-sandbox")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(page.statusCode()).isEqualTo(200);
        assertThat(page.body()).contains("Песочница активов", "/css/asset-sandbox.css", "/js/asset-sandbox.js");
        for (String resource : List.of("/css/asset-sandbox.css", "/js/asset-sandbox.js", "/js/runway-forecast.js")) {
            var response = client.send(HttpRequest.newBuilder(URI.create(root + resource)).build(),
                    HttpResponse.BodyHandlers.discarding());
            assertThat(response.statusCode()).as(resource).isEqualTo(200);
        }
    }

    @Test
    void sandboxCatalogueUsesLatestStoredQuotesAndDistinguishesPropertySources() throws Exception {
        LocalDate date = LocalDate.now();
        var archivedBond = bonds.save(catalogBond("OLD", date.minusDays(1), 1000, 960));
        var quote = bonds.save(catalogBond("CURRENT", date, 500, 920));
        var archivedDeposit = depositRates.save(new DepositRateEntity(null, "Архивный банк", 20.0, null, date.minusDays(1)));
        var offer = depositRates.save(new DepositRateEntity(null, "Банк", 14.5, "В конце срока", date));
        var avitoListing = avito.save(Apartment.builder().avitoId("90001").title("Авито квартира").price(5_000_000L).build());
        var cianListing = cian.save(CianApartment.builder().cianId("90001").title("Циан квартира").price(6_000_000L)
                .currency("RUB").url("https://nn.cian.ru/sale/flat/90001/").build());
        var usdListing = cian.save(CianApartment.builder().cianId("90002").title("Циан USD").price(100_000L).currency("USD").build());

        try {
            var client = HttpClient.newHttpClient();
            var bond = catalogItems(client, "bond");
            assertThat(bond).extracting(row -> row.path("id").asText()).containsExactly("bond:CURRENT");
            assertThat(bond.get(0).path("asOf").asText()).isEqualTo(date.toString());
            assertThat(bond.get(0).path("price").decimalValue()).isEqualByComparingTo("460.00");
            assertThat(bond.get(0).path("annualRatePct").decimalValue()).isEqualByComparingTo("12.5");

            var deposits = catalogItems(client, "deposit");
            assertThat(deposits).extracting(row -> row.path("name").asText()).containsExactly("Банк");
            assertThat(deposits.get(0).path("price").isNull()).isTrue();
            assertThat(deposits.get(0).path("annualRatePct").decimalValue()).isEqualByComparingTo("14.5");

            var properties = catalogItems(client, "property");
            assertThat(properties).extracting(row -> row.path("id").asText()).containsExactly("avito:90001", "cian:90001");
            assertThat(properties.get(0).path("price").asLong()).isEqualTo(5_000_000L);
            assertThat(properties.get(1).path("annualRatePct").isNull()).isTrue();
            assertThat(properties.get(1).path("sourceUrl").asText()).isEqualTo("https://nn.cian.ru/sale/flat/90001/");
        } finally {
            bonds.deleteAllById(List.of(archivedBond.getId(), quote.getId()));
            depositRates.deleteAllById(List.of(archivedDeposit.getId(), offer.getId()));
            avito.deleteById(avitoListing.getId());
            cian.deleteAllById(List.of(cianListing.getId(), usdListing.getId()));
        }
    }

    private com.fasterxml.jackson.databind.JsonNode catalogItems(HttpClient client, String type) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/asset-sandbox/catalog?type=" + type)).build();
        var response = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private static BondDailyData catalogBond(String code, LocalDate date, int faceValue, double quote) {
        var bond = new BondDailyData();
        bond.setSecid(code);
        bond.setIsin("ISIN-" + code);
        bond.setShortname(code);
        bond.setDate(date);
        bond.setMaturityDate(date.plusYears(2).toString());
        bond.setFaceValue(faceValue);
        bond.setPrice(quote);
        bond.setYield(12.5);
        return bond;
    }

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
                savePromptTemplate(client, api, "listing", "{{apartment.url}}\n{{apartment.description}}"
                        + (source.equals("avito") ? "\n{{apartment.registryCheck}}" : ""));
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
        } finally {
            avito.deleteAll();
            cian.deleteAll();
            jdbc.update("delete from apartment_prompt_templates");
        }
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
        for (String page : new String[]{"apartments", "avito", "cian", "analysis", "cian/analysis"}) {
            var response = client.send(HttpRequest.newBuilder(URI.create(base + "/page/" + page)).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            if (page.equals("apartments")) assertThat(response.body()).contains("/page/avito", "/page/cian");
            if (page.equals("cian")) assertThat(response.body()).contains("/api/cian/apartments").doesNotContain("/api/apartments");
            if (page.endsWith("analysis")) {
                String api = page.equals("cian/analysis") ? "/api/cian/apartments" : "/api/apartments";
                assertThat(response.body()).contains("data-api=\"" + api + "\"", "id=\"template-text\"", "id=\"save-template\"");
            }
        }
        var first = new my.help.finance.avito.entity.Apartment();
        first.setAvitoId("same-id");
        first.setTitle("Avito only");
        first.setPrice(7000000L);
        avito.save(first);
        var second = new my.help.finance.cian.entity.CianApartment();
        second.setCianId("same-id");
        second.setTitle("Cian only");
        second.setPrice(8000000L);
        cian.save(second);
        try {
            var response = client.send(HttpRequest.newBuilder(URI.create(base + "/api/cian/apartments")).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(response.body()).contains("Cian only").doesNotContain("Avito only");
            savePromptTemplate(client, base + "/api/cian/apartments", "all", "{{apartmentsCount}}\n{{apartments}}");
            var prompt = client.send(HttpRequest.newBuilder(URI.create(base + "/api/cian/apartments/analysis/prompt")).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(prompt.statusCode()).isEqualTo(200);
            String[] market = JSON.readTree(prompt.body()).path("prompt").asText().split("\n", 2);
            assertThat(market[0]).isEqualTo("1");
            var apartments = JSON.readTree(market[1]);
            assertThat(apartments.size()).isOne();
            assertThat(apartments.get(0).path("price").asLong()).isEqualTo(8_000_000L);
            var delete = client.send(HttpRequest.newBuilder(URI.create(base + "/api/cian/apartments")).DELETE().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(delete.statusCode()).isEqualTo(204);
            assertThat(cian.count()).isZero();
            assertThat(avito.findByAvitoId("same-id")).isPresent();
        } finally {
            avito.deleteAll();
            cian.deleteAll();
            jdbc.update("delete from apartment_prompt_templates");
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"questions, apartment_questions", "criteria, apartment_purchase_criteria"})
    void apartmentListDescriptionsCanBeSavedEditedAndCleared(String list, String table) throws Exception {
        var client = HttpClient.newHttpClient();
        var body = HttpResponse.BodyHandlers.ofString();
        String api = apartmentApi("avito") + "/" + list;
        String description = "Уточнить на просмотре.\nСверить с документами.";
        try {
            var created = client.send(jsonRequest(api, "POST",
                    Map.of("text", "Состояние дома", "description", "  " + description + "\n")), body);
            assertThat(created.statusCode()).isEqualTo(201);
            var item = JSON.readTree(created.body());
            assertThat(item.path("description").asText()).isEqualTo(description);
            String itemUrl = api + "/" + item.path("id").asLong();

            var editedText = client.send(jsonRequest(itemUrl, "PUT", Map.of("text", "Год постройки")), body);
            assertThat(editedText.statusCode()).isEqualTo(200);
            assertThat(JSON.readTree(editedText.body()).path("description").asText()).isEqualTo(description);

            var editedDescription = client.send(jsonRequest(itemUrl, "PUT", Map.of("description", "Проверить техпаспорт")), body);
            assertThat(editedDescription.statusCode()).isEqualTo(200);
            assertThat(JSON.readTree(editedDescription.body()).path("text").asText()).isEqualTo("Год постройки");

            var invalid = client.send(jsonRequest(itemUrl, "PUT", Map.of("description", "x".repeat(10_001))), body);
            assertThat(invalid.statusCode()).isEqualTo(400);
            var load = HttpRequest.newBuilder(URI.create(api)).build();
            var saved = JSON.readTree(client.send(load, body).body()).get(0);
            assertThat(saved.path("description").asText()).isEqualTo("Проверить техпаспорт");

            var cleared = client.send(jsonRequest(itemUrl, "PUT", Map.of("description", "")), body);
            assertThat(cleared.statusCode()).isEqualTo(200);
            var reloaded = JSON.readTree(client.send(load, body).body()).get(0);
            assertThat(reloaded.path("description").isNull()).isTrue();
            assertThat(reloaded.path("text").asText()).isEqualTo("Год постройки");
        } finally {
            jdbc.update("delete from " + table);
        }
    }

    @Test
    void apartmentQuestionsPersistWithoutCompletionStatus() throws Exception {
        var client = HttpClient.newHttpClient();
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var responseBody = HttpResponse.BodyHandlers.ofString();
        var list = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/apartments/questions")).build();
        var initial = client.send(list, responseBody);
        assertThat(initial.statusCode()).isEqualTo(200);
        assertThat(json.readTree(initial.body()).size()).isZero();

        try {
            var created = client.send(HttpRequest.newBuilder(list.uri())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"text\":\"  Сколько собственников?  \"}"))
                    .build(), responseBody);
            assertThat(created.statusCode()).isEqualTo(201);
            var question = json.readTree(created.body());
            assertThat(question.path("text").asText()).isEqualTo("Сколько собственников?");
            assertThat(question.path("description").isNull()).isTrue();
            assertThat(question.has("completed")).isFalse();
            String questionUrl = list.uri() + "/" + question.get("id").asLong();

            var described = client.send(jsonRequest(questionUrl, "PUT", Map.of("description", "Проверить выписку")), responseBody);
            assertThat(described.statusCode()).isEqualTo(200);
            var updated = json.readTree(described.body());
            assertThat(updated.path("text").asText()).isEqualTo("Сколько собственников?");
            assertThat(updated.has("completed")).isFalse();

            var obsolete = client.send(jsonRequest(questionUrl, "PUT", Map.of("completed", true)), responseBody);
            assertThat(obsolete.statusCode()).isEqualTo(400);

            var edited = client.send(jsonRequest(questionUrl, "PUT", Map.of("text", "Кто собственники?")), responseBody);
            assertThat(edited.statusCode()).isEqualTo(200);
            var saved = json.readTree(client.send(list, responseBody).body());
            assertThat(saved.size()).isOne();
            assertThat(saved.get(0).path("text").asText()).isEqualTo("Кто собственники?");
            assertThat(saved.get(0).path("description").asText()).isEqualTo("Проверить выписку");
            assertThat(saved.get(0).has("completed")).isFalse();

            var deleted = client.send(HttpRequest.newBuilder(URI.create(questionUrl)).DELETE().build(), responseBody);
            assertThat(deleted.statusCode()).isEqualTo(204);
            assertThat(json.readTree(client.send(list, responseBody).body()).size()).isZero();
        } finally {
            jdbc.update("delete from apartment_questions");
        }
    }

    @Test
    void apartmentCriteriaPersistIndependentlyOfQuestions() throws Exception {
        var client = HttpClient.newHttpClient();
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var responseBody = HttpResponse.BodyHandlers.ofString();
        String base = "http://localhost:" + port + "/api/apartments";
        var list = HttpRequest.newBuilder(URI.create(base + "/criteria")).build();
        var questions = HttpRequest.newBuilder(URI.create(base + "/questions")).build();
        var initialQuestions = client.send(questions, responseBody);
        assertThat(initialQuestions.statusCode()).isEqualTo(200);
        var initial = client.send(list, responseBody);
        assertThat(initial.statusCode()).isEqualTo(200);
        assertThat(json.readTree(initial.body()).size()).isZero();

        try {
            var created = client.send(HttpRequest.newBuilder(list.uri())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"text\":\"  Площадь от 55 м²  \"}"))
                    .build(), responseBody);
            assertThat(created.statusCode()).isEqualTo(201);
            var criterion = json.readTree(created.body());
            assertThat(criterion.path("text").asText()).isEqualTo("Площадь от 55 м²");
            assertThat(criterion.path("description").isNull()).isTrue();
            var criterionUri = URI.create(list.uri() + "/" + criterion.get("id").asLong());

            var edited = client.send(HttpRequest.newBuilder(criterionUri)
                    .header("Content-Type", "application/json")
                    .PUT(HttpRequest.BodyPublishers.ofString("{\"text\":\"Площадь от 60 м²\"}"))
                    .build(), responseBody);
            assertThat(edited.statusCode()).isEqualTo(200);

            var invalid = client.send(HttpRequest.newBuilder(criterionUri)
                    .header("Content-Type", "application/json")
                    .PUT(HttpRequest.BodyPublishers.ofString("{\"text\":\"   \"}"))
                    .build(), responseBody);
            assertThat(invalid.statusCode()).isEqualTo(400);

            var saved = client.send(list, responseBody);
            assertThat(saved.statusCode()).isEqualTo(200);
            var criteria = json.readTree(saved.body());
            assertThat(criteria.size()).isOne();
            assertThat(criteria.get(0).path("id").asLong()).isEqualTo(criterion.path("id").asLong());
            assertThat(criteria.get(0).path("text").asText()).isEqualTo("Площадь от 60 м²");
            assertThat(json.readTree(client.send(questions, responseBody).body()))
                    .isEqualTo(json.readTree(initialQuestions.body()));

            var deleted = client.send(HttpRequest.newBuilder(criterionUri).DELETE().build(), responseBody);
            assertThat(deleted.statusCode()).isEqualTo(204);
            assertThat(json.readTree(client.send(list, responseBody).body()).size()).isZero();
        } finally {
            jdbc.update("delete from apartment_purchase_criteria");
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"questions, apartment_questions", "criteria, apartment_purchase_criteria"})
    void apartmentListOrderPersistsAndNewItemsAppend(String list, String table) throws Exception {
        var client = HttpClient.newHttpClient();
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var responseBody = HttpResponse.BodyHandlers.ofString();
        var api = URI.create("http://localhost:" + port + "/api/apartments/" + list);
        var orderApi = URI.create(api + "/order");
        var ids = new ArrayList<Long>();
        try {
            for (int number = 1; number <= 3; number++) {
                var created = client.send(HttpRequest.newBuilder(api)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"text\":\"Пункт " + number + "\"}"))
                        .build(), responseBody);
                assertThat(created.statusCode()).isEqualTo(201);
                ids.add(json.readTree(created.body()).path("id").asLong());
            }
            assertThat(apartmentItemOrder(client, api)).containsExactlyElementsOf(ids);

            var reordered = List.of(ids.get(2), ids.get(0), ids.get(1));
            var putOrder = HttpRequest.newBuilder(orderApi)
                    .header("Content-Type", "application/json")
                    .PUT(HttpRequest.BodyPublishers.ofString("{\"ids\":" + json.writeValueAsString(reordered) + "}"))
                    .build();
            assertThat(client.send(putOrder, responseBody).statusCode()).isEqualTo(204);
            assertThat(apartmentItemOrder(client, api)).containsExactlyElementsOf(reordered);

            var appended = client.send(HttpRequest.newBuilder(api)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"text\":\"Новый пункт\"}"))
                    .build(), responseBody);
            assertThat(appended.statusCode()).isEqualTo(201);
            long appendedId = json.readTree(appended.body()).path("id").asLong();
            assertThat(client.send(putOrder, responseBody).statusCode()).isEqualTo(409);

            for (String invalidIds : List.of("null", "[null]", "[1.5]", "[" + appendedId + "," + appendedId + "]")) {
                var invalidOrder = HttpRequest.newBuilder(orderApi)
                        .header("Content-Type", "application/json")
                        .PUT(HttpRequest.BodyPublishers.ofString("{\"ids\":" + invalidIds + "}"))
                        .build();
                assertThat(client.send(invalidOrder, responseBody).statusCode()).isEqualTo(400);
            }
            assertThat(apartmentItemOrder(client, api)).containsExactly(ids.get(2), ids.get(0), ids.get(1), appendedId);
        } finally {
            jdbc.update("delete from " + table);
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"questions, criteria, apartment_questions", "criteria, questions, apartment_purchase_criteria"})
    void apartmentListPromptsUseSavedTextAndCurrentListOrder(String list, String otherList, String table) throws Exception {
        var client = HttpClient.newHttpClient();
        var body = HttpResponse.BodyHandlers.ofString();
        String apartments = apartmentApi("avito");
        String api = apartments + "/" + list;
        String templateUrl = api + "/prompt-template";
        var build = HttpRequest.newBuilder(URI.create(api + "/prompt"))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();

        try {
            var initial = client.send(HttpRequest.newBuilder(URI.create(templateUrl)).build(), body);
            assertThat(initial.statusCode()).isEqualTo(200);
            assertThat(JSON.readTree(initial.body()).path("text").asText()).isEmpty();
            assertThat(client.send(build, body).statusCode()).isEqualTo(400);

            String prefix = "  Мой список\n";
            String template = prefix + "{{" + list + "}}";
            var saved = client.send(jsonRequest(templateUrl, "PUT", Map.of("text", template)), body);
            assertThat(saved.statusCode()).isEqualTo(200);
            assertThat(JSON.readTree(saved.body()).path("text").asText()).isEqualTo(template);
            var other = client.send(HttpRequest.newBuilder(URI.create(apartments + "/" + otherList + "/prompt-template")).build(), body);
            assertThat(other.statusCode()).isEqualTo(200);
            assertThat(JSON.readTree(other.body()).path("text").asText()).isEmpty();
            var rejected = client.send(jsonRequest(templateUrl, "PUT", Map.of("text", "{{" + otherList + "}}")), body);
            assertThat(rejected.statusCode()).isEqualTo(400);

            var empty = client.send(build, body);
            assertThat(empty.statusCode()).isEqualTo(200);
            assertThat(JSON.readTree(empty.body()).path("prompt").asText()).isEqualTo(prefix + "[]");

            String firstText = "Пункт с {{" + list + "}}, $1 и \\";
            String firstDescription = "Уточнить при просмотре.\nСохранить {{" + list + "}}, $2 и \\ буквально.";
            var first = client.send(jsonRequest(api, "POST", Map.of("text", firstText, "description", firstDescription)), body);
            var second = client.send(jsonRequest(api, "POST", Map.of("text", "Другой пункт")), body);
            assertThat(first.statusCode()).isEqualTo(201);
            assertThat(second.statusCode()).isEqualTo(201);
            long firstId = JSON.readTree(first.body()).path("id").asLong();
            long secondId = JSON.readTree(second.body()).path("id").asLong();
            var reorder = client.send(jsonRequest(api + "/order", "PUT", Map.of("ids", List.of(secondId, firstId))), body);
            assertThat(reorder.statusCode()).isEqualTo(204);
            var rendered = client.send(build, body);
            assertThat(rendered.statusCode()).isEqualTo(200);
            var response = JSON.readTree(rendered.body());
            String prompt = response.path("prompt").asText();
            assertThat(prompt).startsWith(prefix);
            assertThat(response.path("length").asInt()).isEqualTo(prompt.length());
            var items = JSON.readTree(prompt.substring(prefix.length()));
            assertThat(items).extracting(item -> item.path("text").asText()).containsExactly("Другой пункт", firstText);
            assertThat(items.get(0).has("description")).isFalse();
            assertThat(items.get(1).path("description").asText()).isEqualTo(firstDescription);
            assertThat(items).allSatisfy(item -> assertThat(item.has("completed")).isFalse());

            var cleared = client.send(jsonRequest(api + "/" + firstId, "PUT", Map.of("description", "")), body);
            assertThat(cleared.statusCode()).isEqualTo(200);
            var renderedAfterClear = client.send(build, body);
            assertThat(renderedAfterClear.statusCode()).isEqualTo(200);
            String promptAfterClear = JSON.readTree(renderedAfterClear.body()).path("prompt").asText();
            var itemsAfterClear = JSON.readTree(promptAfterClear.substring(prefix.length()));
            assertThat(itemsAfterClear.get(1).has("description")).isFalse();
            assertThat(jdbc.queryForObject("select template_text from apartment_prompt_templates", String.class)).isEqualTo(template);
        } finally {
            jdbc.update("delete from " + table);
            jdbc.update("delete from apartment_prompt_templates");
        }
    }

    private List<Long> apartmentItemOrder(HttpClient client, URI api) throws Exception {
        var response = client.send(HttpRequest.newBuilder(api).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        var ids = new ArrayList<Long>();
        new com.fasterxml.jackson.databind.ObjectMapper().readTree(response.body())
                .forEach(item -> ids.add(item.path("id").asLong()));
        return ids;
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
            String[] ids = {"wider-match", "closest-match", "wrong-rooms", "wrong-area", "missing-price"};
            for (int i = 0; i < ids.length; i++) {
                int rooms = i == 2 ? 3 : 2;
                double area = i == 3 ? 100.0 : i == 0 ? 55.0 : 49.0;
                Long price = i == 4 ? null : 8_000_000L;
                avito.save(my.help.finance.avito.entity.Apartment.builder()
                        .avitoId(ids[i]).rooms(rooms).totalArea(area).price(price).build());
                cian.save(my.help.finance.cian.entity.CianApartment.builder()
                        .cianId(ids[i]).rooms(rooms).totalArea(area).price(price).build());
            }
            var client = HttpClient.newHttpClient();
            String api = apartmentApi(source);
            savePromptTemplate(client, api, "listing", "{{apartment.title}}\nЦена: {{apartment.price}}\n{{comparables}}");
            String promptUrl = api + "/analysis/prompt";
            var response = client.send(HttpRequest.newBuilder(URI.create(promptUrl + "?listingId=purchase-target")).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            String[] sections = JSON.readTree(response.body()).path("prompt").asText().split("\n", 3);
            assertThat(sections[0]).isEqualTo(source.equals("cian") ? "Cian selected apartment" : "Avito selected apartment");
            assertThat(sections[1]).isEqualTo("Цена: ");
            assertThat(JSON.readTree(sections[2])).extracting(item -> item.path("id").asText())
                    .containsExactly("closest-match", "wider-match");
            var missing = client.send(HttpRequest.newBuilder(URI.create(promptUrl + "?listingId=does-not-exist")).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(missing.statusCode()).isEqualTo(404);
        } finally {
            avito.deleteAll();
            cian.deleteAll();
            jdbc.update("delete from apartment_prompt_templates");
        }
    }

    @Test
    void promptTemplatesStartEmptyAndSaveIndependentlyBySourceAndMode() throws Exception {
        var client = HttpClient.newHttpClient();
        var body = HttpResponse.BodyHandlers.ofString();
        String avitoApi = apartmentApi("avito");
        String cianApi = apartmentApi("cian");
        String templateUrl = avitoApi + "/analysis/templates/all";
        String promptUrl = avitoApi + "/analysis/prompt";
        try {
            var empty = client.send(HttpRequest.newBuilder(URI.create(templateUrl)).build(), body);
            assertThat(empty.statusCode()).isEqualTo(200);
            assertThat(JSON.readTree(empty.body()).path("text").asText()).isEmpty();
            assertThat(client.send(HttpRequest.newBuilder(URI.create(promptUrl)).build(), body).statusCode()).isEqualTo(400);

            String custom = "  Сравни предложения.\n{{source}}: {{apartmentsCount}}\n{{apartments}}\n";
            savePromptTemplate(client, avitoApi, "all", custom);
            assertThat(jdbc.queryForObject("select template_text from apartment_prompt_templates", String.class)).isEqualTo(custom);
            var reloaded = client.send(HttpRequest.newBuilder(URI.create(templateUrl)).build(), body);
            assertThat(JSON.readTree(reloaded.body()).path("text").asText()).isEqualTo(custom);
            var rendered = client.send(HttpRequest.newBuilder(URI.create(promptUrl)).build(), body);
            assertThat(rendered.statusCode()).isEqualTo(200);
            assertThat(JSON.readTree(rendered.body()).path("prompt").asText()).isEqualTo("  Сравни предложения.\nАвито: 0\n[]\n");

            for (String url : List.of(avitoApi + "/analysis/templates/conversation", cianApi + "/analysis/templates/all")) {
                var other = client.send(HttpRequest.newBuilder(URI.create(url)).build(), body);
                assertThat(other.statusCode()).isEqualTo(200);
                assertThat(JSON.readTree(other.body()).path("text").asText()).isEmpty();
            }
            for (String invalid : List.of(" ", "{{unknown}}", "{{history}}")) {
                assertThat(client.send(jsonRequest(templateUrl, "PUT", Map.of("text", invalid)), body).statusCode()).isEqualTo(400);
            }
            assertThat(client.send(HttpRequest.newBuilder(URI.create(avitoApi + "/analysis/templates/unknown")).build(), body).statusCode())
                    .isEqualTo(400);
            assertThat(jdbc.queryForObject("select template_text from apartment_prompt_templates", String.class)).isEqualTo(custom);

            String literal = "  Только мой текст\n";
            savePromptTemplate(client, avitoApi, "all", literal);
            var updated = client.send(jsonRequest(promptUrl, "POST", Map.of("mode", "all")), body);
            assertThat(updated.statusCode()).isEqualTo(200);
            assertThat(JSON.readTree(updated.body()).path("prompt").asText()).isEqualTo(literal);
            assertThat(jdbc.queryForObject("select template_text from apartment_prompt_templates", String.class)).isEqualTo(literal);
        } finally {
            jdbc.update("delete from apartment_prompt_templates");
        }
    }

    @Test
    void concurrentFirstSavesKeepOneTemplate() throws Exception {
        var client = HttpClient.newHttpClient();
        String url = apartmentApi("avito") + "/analysis/templates/all";
        List<String> drafts = List.of("Первый текст", "Второй текст", "Третий текст", "Четвёртый текст");
        List<CompletableFuture<HttpResponse<String>>> requests = new ArrayList<>();
        try {
            for (String draft : drafts) {
                requests.add(client.sendAsync(jsonRequest(url, "PUT", Map.of("text", draft)), HttpResponse.BodyHandlers.ofString()));
            }
            CompletableFuture.allOf(requests.toArray(CompletableFuture<?>[]::new)).join();
            for (var request : requests) {
                assertThat(request.join().statusCode()).isEqualTo(200);
            }
            assertThat(jdbc.queryForObject("select template_text from apartment_prompt_templates", String.class)).isIn(drafts);
        } finally {
            jdbc.update("delete from apartment_prompt_templates");
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"avito", "cian"})
    void conversationPromptUsesLatestListingDataAndInsertsValuesLiterally(String source) throws Exception {
        String description = "Описание\n{{source}} $1 \\ подъезд";
        var a = avito.save(my.help.finance.avito.entity.Apartment.builder()
                .avitoId("conversation").title("Авито").description(description).build());
        var c = cian.save(my.help.finance.cian.entity.CianApartment.builder()
                .cianId("conversation").title("Циан").description(description).build());
        try {
            var client = HttpClient.newHttpClient();
            String api = apartmentApi(source);
            String template = "Мой текст\n{{apartment.title}}\n{{apartment.description}}\n{{history}}\n{{apartment.title}}";
            savePromptTemplate(client, api, "conversation", template);
            String title = source.equals("cian") ? "Обновлено на Циан" : "Обновлено на Авито";
            if (source.equals("cian")) {
                c.setTitle(title);
                cian.save(c);
            } else {
                a.setTitle(title);
                avito.save(a);
            }

            String history = "Продавец: {{source}} $2 \\  ";
            var result = client.send(jsonRequest(api + "/analysis/prompt", "POST", Map.of(
                    "mode", "conversation", "listingId", "conversation", "history", history)), HttpResponse.BodyHandlers.ofString());
            assertThat(result.statusCode()).isEqualTo(200);
            var response = JSON.readTree(result.body());
            String expected = String.join("\n", "Мой текст", title, description, history, title);
            assertThat(response.path("prompt").asText()).isEqualTo(expected);
            assertThat(response.path("length").asInt()).isEqualTo(expected.length());
            assertThat(jdbc.queryForObject("select template_text from apartment_prompt_templates", String.class)).isEqualTo(template);
        } finally {
            avito.deleteById(a.getId());
            cian.deleteById(c.getId());
            jdbc.update("delete from apartment_prompt_templates");
        }
    }

    private String apartmentApi(String source) {
        return "http://localhost:" + port + "/api/" + (source.equals("cian") ? "cian/" : "") + "apartments";
    }

    private static void savePromptTemplate(HttpClient client, String api, String mode, String text) throws Exception {
        var saved = client.send(jsonRequest(api + "/analysis/templates/" + mode, "PUT", Map.of("text", text)),
                HttpResponse.BodyHandlers.ofString());
        assertThat(saved.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(saved.body()).path("text").asText()).isEqualTo(text);
    }

    private static HttpRequest jsonRequest(String url, String method, Map<String, ?> fields) throws Exception {
        return HttpRequest.newBuilder(URI.create(url)).header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(fields)))
                .build();
    }
}
