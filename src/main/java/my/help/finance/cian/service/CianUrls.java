package my.help.finance.cian.service;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

/** Only public HTTPS Cian pages may be opened by the desktop bots. */
public final class CianUrls {
    private static final Pattern OFFER = Pattern.compile("^/(?:sale|rent)/flat/(\\d+)/?$");
    private CianUrls() {}

    public static String validate(String value) {
        try {
            URI uri = URI.create(value);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443)
                    || !(host.equals("cian.ru") || host.endsWith(".cian.ru"))) {
                throw new IllegalArgumentException();
            }
            return uri.toString();
        } catch (Exception e) {
            throw new IllegalArgumentException("Укажите HTTPS-ссылку на поиск или объявление cian.ru");
        }
    }

    public static String offerUrl(String href) {
        try {
            URI uri = URI.create(validate(URI.create("https://www.cian.ru/").resolve(href).toString()));
            if (!OFFER.matcher(uri.getPath()).matches()) return null;
            return "https://" + uri.getHost() + uri.getPath();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public static String offerId(String url) {
        var matcher = OFFER.matcher(URI.create(url).getPath());
        return matcher.matches() ? matcher.group(1) : null;
    }
}
