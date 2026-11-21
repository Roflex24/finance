package my.help.finance.common;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jsoup.nodes.Element;
import java.util.function.Function;

public final class ListingUrlParser {
    private static final ObjectMapper JSON = new ObjectMapper();
    private ListingUrlParser() {}

    public static String parse(Element root, Function<String, String> normalize) {
        for (String selector : new String[]{"link[rel=canonical]", "meta[property=og:url]", "meta[itemprop=url]",
                "head link[itemprop=url]"}) {
            for (Element element : root.select(selector)) {
                String url = normalize.apply(element.attr(element.tagName().equals("link") ? "href" : "content"));
                if (url != null) return url;
            }
        }
        for (Element script : root.select("script[type=application/ld+json]")) {
            try {
                String url = fromJson(JSON.readTree(script.data()), normalize);
                if (url != null) return url;
            } catch (Exception ignored) { }
        }
        return null;
    }

    private static String fromJson(JsonNode node, Function<String, String> normalize) {
        if (node == null) return null;
        if (node.isArray()) {
            for (JsonNode child : node) {
                String url = fromJson(child, normalize);
                if (url != null) return url;
            }
        } else if (node.isObject()) {
            String type = node.path("@type").toString();
            if (type.matches(".*\"(?:Apartment|Product|Residence|RealEstateListing|WebPage)\".*")) {
                for (String key : new String[]{"url", "@id", "mainEntityOfPage"}) {
                    JsonNode value = node.path(key);
                    String url = normalize.apply(value.isObject() ? value.path("@id").asText() : value.asText());
                    if (url != null) return url;
                }
            }
            String url = fromJson(node.get("@graph"), normalize);
            if (url != null) return url;
            return fromJson(node.get("mainEntity"), normalize);
        }
        return null;
    }
}
