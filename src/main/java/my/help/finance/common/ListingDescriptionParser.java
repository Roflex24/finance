package my.help.finance.common;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import java.util.Set;

public final class ListingDescriptionParser {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> TYPES = Set.of("Apartment", "Product", "Residence", "RealEstateListing");
    private ListingDescriptionParser() {}

    public static String parse(Element root, String... selectors) {
        for (String selector : selectors) {
            for (Element element : root.select(selector)) {
                String text = plainText(element.hasAttr("content") ? element.attr("content") : element.html());
                if (text != null) return text;
            }
        }
        for (Element script : root.select("script[type=application/ld+json]")) {
            try {
                String text = fromJson(JSON.readTree(script.data()));
                if (text != null) return text;
            } catch (Exception ignored) { /* An invalid metadata block must not prevent HTML import. */ }
        }
        return null;
    }

    private static String fromJson(JsonNode node) {
        if (node == null) return null;
        if (node.isArray()) {
            for (JsonNode child : node) {
                String text = fromJson(child);
                if (text != null) return text;
            }
        } else if (node.isObject()) {
            JsonNode type = node.path("@type");
            boolean listing = TYPES.contains(type.asText());
            if (type.isArray()) for (JsonNode item : type) listing |= TYPES.contains(item.asText());
            if (listing && node.path("description").isTextual()) {
                String text = plainText(node.get("description").asText());
                if (text != null) return text;
            }
            return fromJson(node.get("@graph"));
        }
        return null;
    }

    private static String plainText(String html) {
        var body = Jsoup.parseBodyFragment(html).body();
        body.select("script, style, button").remove();
        body.select("br").before("\n");
        body.select("p, div, li").before("\n").after("\n");
        String text = body.wholeText().replace('\u00a0', ' ')
                .replaceAll("[\\t\\x0B\\f\\r ]+", " ")
                .replaceAll(" *\\n *", "\n").replaceAll("\\n{3,}", "\n\n").strip();
        return text.isBlank() ? null : text;
    }
}
