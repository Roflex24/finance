package my.help.finance.cian.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import my.help.finance.cian.entity.CianApartment;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Service;

import java.util.regex.Pattern;

/** Parses semantic HTML and JSON-LD without depending on generated CSS class names. */
@Service
public class CianDetailPageParserService {
    private static final ObjectMapper JSON = new ObjectMapper();

    public boolean enrichFromDetailHtml(CianApartment apartment, String html) {
        var doc = Jsoup.parse(html);
        String url = my.help.finance.common.ListingUrlParser.parse(doc, CianUrls::offerUrl);
        // Do not mark a CAPTCHA, search page or another listing as visited.
        if (url == null || !CianUrls.offerId(url).equals(apartment.getCianId())) return false;
        var parsed = new CianApartment();
        readFields(doc, parsed);
        if (parsed.getTitle() == null || parsed.getPrice() == null) return false;
        parsed.setDescription(my.help.finance.common.ListingDescriptionParser.parse(doc,
                "[data-name=Description] [itemprop=description]", "[data-name=Description]",
                "[data-testid=description]", "[itemprop=description]"));
        copyFields(parsed, apartment);
        apartment.setUrl(url);
        return true;
    }

    public void readFields(Element root, CianApartment apt) {
        String title = text(root, "[data-name=OfferTitle], [data-mark=OfferTitle], h1, [itemprop=name]");
        if (title.isBlank()) title = value(root, "meta[property=og:title]", "content");
        if (!title.isBlank()) apt.setTitle(title);
        String price = value(root, "meta[itemprop=price]", "content");
        if (price.isBlank()) price = text(root, "[data-mark=MainPrice], [data-mark=Price], [data-testid=price-amount]");
        Long amount = number(price);
        if (amount != null) { apt.setPrice(amount); apt.setCurrency("RUB"); }
        String address = text(root, "[data-name=Geo], [data-name=Address], [itemprop=streetAddress]");
        if (!address.isBlank()) apt.setAddress(address);
        String image = value(root, "meta[property=og:image]", "content");
        if (image.isBlank()) image = value(root, "img[src]", "src");
        if (image.startsWith("https://")) apt.setImageUrl(image);
        String metro = text(root, "[data-name=Underground], [data-name=UndergroundItem]");
        if (!metro.isBlank()) {
            var minutes = Pattern.compile("(\\d+)\\s*мин").matcher(metro);
            if (minutes.find()) apt.setMetroMinutes(Integer.valueOf(minutes.group(1)));
            apt.setMetroName(metro.replaceAll("\\d+\\s*мин.*$", "").trim());
        }
        for (Element script : root.select("script[type=application/ld+json]")) {
            try { readJson(JSON.readTree(script.data()), apt); }
            catch (Exception ignored) { /* HTML fallbacks still work for malformed JSON-LD. */ }
        }
        String description = ((apt.getTitle() == null ? "" : apt.getTitle()) + " " + root.text()).replace('\u00a0', ' ');
        var rooms = Pattern.compile("(?iu)(\\d+)\\s*[-–]?\\s*комн").matcher(description);
        if (rooms.find()) apt.setRooms(Integer.valueOf(rooms.group(1)));
        else if (description.toLowerCase().contains("студия")) apt.setRooms(0);
        var area = Pattern.compile("(?iu)(\\d+(?:[.,]\\d+)?)\\s*м[²2]").matcher(description);
        if (apt.getTotalArea() == null && area.find()) apt.setTotalArea(Double.valueOf(area.group(1).replace(',', '.')));
        var floor = Pattern.compile("(?iu)(\\d+)\\s*/\\s*(\\d+)\\s*эт").matcher(description);
        if (floor.find()) { apt.setFloor(Integer.valueOf(floor.group(1))); apt.setTotalFloors(Integer.valueOf(floor.group(2))); }
        for (Element item : root.select("[data-name=ObjectFactoidsItem], [data-name=OfferSummaryInfoItem], [data-name=AdditionalFeaturesItem]")) {
            String fact = item.text();
            if (fact.contains("Год постройки")) { Long year = number(fact); if (year != null && year < 3000) apt.setYearBuilt(year.intValue()); }
            if (fact.contains("Тип дома")) apt.setBuildingType(fact.replace("Тип дома", "").trim());
            if (fact.contains("Ремонт")) apt.setRenovation(fact.replace("Ремонт", "").trim());
        }
        if (apt.getPrice() != null && apt.getTotalArea() != null && apt.getTotalArea() > 0)
            apt.setPricePerMeter(Math.round(apt.getPrice() / apt.getTotalArea()));
    }

    private void readJson(JsonNode node, CianApartment apt) {
        if (node == null) return;
        if (node.isArray()) { node.forEach(child -> readJson(child, apt)); return; }
        if (!node.isObject()) return;
        if (node.has("@graph")) readJson(node.get("@graph"), apt);
        String type = node.path("@type").asText();
        if (!(type.equals("Apartment") || type.equals("Product") || type.equals("Residence") || type.equals("RealEstateListing"))) return;
        if (apt.getTitle() == null && node.hasNonNull("name")) apt.setTitle(node.get("name").asText());
        JsonNode offers = node.path("offers");
        if (offers.isArray()) offers = offers.path(0);
        Long price = number(offers.path("price").asText());
        if (price != null) { apt.setPrice(price); apt.setCurrency(offers.path("priceCurrency").asText("RUB")); }
        JsonNode address = node.path("address");
        if (address.isTextual()) apt.setAddress(address.asText());
        else if (address.has("streetAddress")) apt.setAddress((address.path("addressLocality").asText("") + ", " + address.path("streetAddress").asText()).replaceAll("^, ", ""));
        JsonNode geo = node.path("geo");
        if (geo.hasNonNull("latitude") && geo.hasNonNull("longitude")) {
            try { apt.setLatitude(Double.valueOf(geo.get("latitude").asText())); apt.setLongitude(Double.valueOf(geo.get("longitude").asText())); }
            catch (NumberFormatException ignored) { }
        }
        JsonNode area = node.path("floorSize").path("value");
        if (!area.isMissingNode()) { try { apt.setTotalArea(Double.valueOf(area.asText().replace(',', '.'))); } catch (NumberFormatException ignored) { } }
        if (node.has("numberOfRooms")) apt.setRooms(node.get("numberOfRooms").asInt());
    }

    static void copyFields(CianApartment from, CianApartment to) {
        if (from.getTitle() != null) to.setTitle(from.getTitle());
        if (from.getDescription() != null && !from.getDescription().isBlank()) to.setDescription(from.getDescription());
        if (from.getPrice() != null) { to.setPrice(from.getPrice()); to.setCurrency(from.getCurrency()); }
        if (from.getTotalArea() != null) to.setTotalArea(from.getTotalArea());
        if (from.getPricePerMeter() != null) to.setPricePerMeter(from.getPricePerMeter());
        if (from.getRooms() != null) to.setRooms(from.getRooms());
        if (from.getFloor() != null) to.setFloor(from.getFloor());
        if (from.getTotalFloors() != null) to.setTotalFloors(from.getTotalFloors());
        if (from.getAddress() != null) to.setAddress(from.getAddress());
        if (from.getMetroName() != null) to.setMetroName(from.getMetroName());
        if (from.getMetroMinutes() != null) to.setMetroMinutes(from.getMetroMinutes());
        if (from.getLatitude() != null) to.setLatitude(from.getLatitude());
        if (from.getLongitude() != null) to.setLongitude(from.getLongitude());
        if (from.getImageUrl() != null) to.setImageUrl(from.getImageUrl());
        if (from.getYearBuilt() != null) to.setYearBuilt(from.getYearBuilt());
        if (from.getBuildingType() != null) to.setBuildingType(from.getBuildingType());
        if (from.getRenovation() != null) to.setRenovation(from.getRenovation());
        if (to.getPrice() != null && to.getTotalArea() != null && to.getTotalArea() > 0)
            to.setPricePerMeter(Math.round(to.getPrice() / to.getTotalArea()));
    }

    private static Long number(String text) {
        var match = Pattern.compile("\\d[\\d\\s\\u00a0\\u202f]*(?:[.,]\\d+)?").matcher(text);
        if (!match.find()) return null;
        try { return new java.math.BigDecimal(match.group().replaceAll("[\\s\\u00a0\\u202f]", "").replace(',', '.')).longValueExact(); }
        catch (ArithmeticException | NumberFormatException e) { return null; }
    }
    private static String text(Element root, String selector) { Element el = root.selectFirst(selector); return el == null ? "" : el.text(); }
    private static String value(Element root, String selector, String attr) { Element el = root.selectFirst(selector); return el == null ? "" : el.attr(attr); }
}
