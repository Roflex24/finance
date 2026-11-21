package my.help.finance.avito.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import my.help.finance.avito.entity.Apartment;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

final class AvitoFavoritesParser {
    private static final ObjectMapper JSON = new ObjectMapper();

    private AvitoFavoritesParser() {}

    static List<Apartment> parse(String html) {
        var apartments = new ArrayList<Apartment>();
        for (Element script : Jsoup.parse(html).select("favorite-items-list script[data-mfe-state]")) {
            JsonNode state;
            try {
                state = JSON.readTree(script.data()).path("state");
            } catch (JsonProcessingException e) {
                throw new IllegalArgumentException("Не удалось прочитать список избранного Авито.", e);
            }
            JsonNode favorites = state.path("favoriteItems");
            if (favorites.isMissingNode()) continue;
            JsonNode items = favorites.path("items");
            if (!items.isArray() || favorites.path("isFetching").asBoolean()
                    || !favorites.path("isListResponseSuccessful").asBoolean(true)) {
                throw incomplete();
            }
            var apartmentIds = new HashSet<String>();
            for (JsonNode entry : items) {
                JsonNode item = entry.path("item");
                if (!item.isMissingNode() && !item.hasNonNull("categoryId")) throw incomplete();
                if (item.path("categoryId").asInt() != 24) continue; // Квартиры
                String id = item.path("id").asText();
                if (id.isBlank() || !item.path("isActive").isBoolean()) throw incomplete();
                apartmentIds.add(id);
                if (!item.path("isActive").booleanValue()) continue;
                String url = AvitoUrls.offerUrl(item.path("uri").asText());
                if (url == null || !id.equals(AvitoUrls.offerId(url))) throw incomplete();
                Apartment apartment = new Apartment();
                apartment.setAvitoId(id);
                apartment.setUrl(url);
                apartment.setTitle(item.path("title").asText(null));
                apartment.setAddress(item.path("address").asText(null));
                String price = item.at("/price/formattedValue").asText().replaceAll("[\\s\\p{Z}]", "");
                if (price.matches("[0-9]{1,18}₽")) {
                    apartment.setPrice(Long.parseLong(price.substring(0, price.length() - 1)));
                    apartment.setCurrency("RUB");
                }
                apartments.add(apartment);
            }
            JsonNode options = state.at("/favoritesWidgets/categories/options");
            int expected = options.at("/24/count").asInt(-1);
            if (expected >= 0 && expected != apartmentIds.size()) throw incomplete();
            if (apartmentIds.isEmpty() && expected < 0 && !favorites.path("isListResponseSuccessful").asBoolean()
                    && options.at("/0/count").asInt(-1) != 0) throw incomplete();
            return apartments;
        }
        throw incomplete();
    }

    private static IllegalArgumentException incomplete() {
        return new IllegalArgumentException("Не удалось прочитать полный список избранного Авито. Загрузите страницу целиком.");
    }
}
