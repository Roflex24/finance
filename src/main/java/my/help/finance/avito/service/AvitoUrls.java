package my.help.finance.avito.service;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;
import org.jsoup.nodes.Element;

public final class AvitoUrls {
    private static final Pattern ID = Pattern.compile("_(\\d+)/?$");
    private static final Pattern SEO_URL = Pattern.compile(
            "\"seo\"\\s*:\\s*\\{\\s*\"canonicalUrl\"\\s*:\\s*\"([^\"]+)\"");
    private AvitoUrls() {}

    public static String offerUrl(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            URI uri = URI.create("https://www.avito.ru/").resolve(value.trim());
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443)
                    || !(host.equals("avito.ru") || host.endsWith(".avito.ru"))
                    || !ID.matcher(uri.getPath()).find()) return null;
            return "https://" + host + uri.getRawPath();
        } catch (IllegalArgumentException ex) { return null; }
    }

    static String findSeoUrl(Element root) {
        for (Element script : root.select("script")) {
            String data = script.data();
            if (!data.contains("canonicalUrl")) continue;
            var match = SEO_URL.matcher(data.replace("\\\"", "\""));
            while (match.find()) {
                String url = offerUrl(match.group(1).replace("\\/", "/"));
                if (url != null) return url;
            }
        }
        return null;
    }

    static String findOfferLink(Element root, String id) {
        if (id == null) return null;
        for (Element link : root.select("a[href]")) {
            String candidate = offerUrl(link.attr("href"));
            if (candidate != null && id.equals(offerId(candidate))) return candidate;
        }
        return null;
    }

    public static String offerId(String url) {
        var match = ID.matcher(URI.create(url).getPath());
        return match.find() ? match.group(1) : null;
    }
}
