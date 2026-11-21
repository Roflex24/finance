package my.help.finance.avito.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import my.help.finance.avito.entity.Apartment;
import my.help.finance.avito.repository.ApartmentRepository;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.HashSet;

/**
 * Парсер страницы ПОИСКА Авито.
 * Собираем только {@code avitoId} и {@code url} — всё остальное
 * дополняет ручной импорт детальных страниц.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AvitoParserService {

    private static final String STOP_MARKER = "Вас может заинтересовать";

    private final ApartmentRepository repository;
    private final AvitoDetailPageParserService details;

    @Transactional(isolation = Isolation.SERIALIZABLE)
    public List<Apartment> parseAndSaveMultiple(List<String> htmlContents) {
        Map<String, Apartment> deduped = new LinkedHashMap<>();
        Set<String> activeFavorites = null;
        int totalParsed = 0;

        for (String html : htmlContents) {
            boolean favorites = html.contains("<favorite-items-list");
            List<Apartment> parsedFromFile = favorites ? AvitoFavoritesParser.parse(html) : parseHtml(html);
            if (favorites) activeFavorites = new HashSet<>();
            totalParsed += parsedFromFile.size();
            for (Apartment apt : parsedFromFile) {
                deduped.put(apt.getAvitoId(), apt);
                if (favorites) activeFavorites.add(apt.getAvitoId());
            }
        }

        List<Apartment> saved = new ArrayList<>();
        if (activeFavorites != null) {
            deduped.keySet().retainAll(activeFavorites);
            if (activeFavorites.isEmpty()) repository.deleteAllInBatch();
            else repository.deleteOutsideFavorites(activeFavorites);
        }
        for (Apartment apt : deduped.values()) {
            saved.add(upsert(apt));
        }

        log.info("Files: {}, raw items parsed: {}, unique after dedup: {}, saved/updated: {}.",
                htmlContents.size(), totalParsed, deduped.size(), saved.size());

        return saved;
    }

    @Transactional
    public void deleteAllApartments() {
        repository.deleteAllInBatch();
    }

    @Transactional
    public boolean deleteApartmentByAvitoId(String avitoId) {
        return repository.findByAvitoId(avitoId)
                .map(apt -> {
                    repository.delete(apt);
                    return true;
                })
                .orElse(false);
    }

    @Transactional
    public Apartment updateFromDetailHtml(String id, String html) {
        Apartment existing = repository.findByAvitoId(id).orElseThrow(() ->
                new my.help.finance.common.exception.ResourceNotFoundException("Квартира не найдена"));
        Apartment parsed = new Apartment();
        if (!details.enrichFromDetailHtml(parsed, html) || !id.equals(parsed.getAvitoId()))
            throw new IllegalArgumentException("HTML не содержит это объявление Авито. Проверьте ID и скопируйте исходный код нужной квартиры.");
        details.enrichFromDetailHtml(existing, html);
        return repository.save(existing);
    }

    // ------------------------------------------------------------------

    private List<Apartment> parseHtml(String html) {
        Apartment detail = new Apartment();
        if (details.enrichFromDetailHtml(detail, html) && detail.getAvitoId() != null) {
            Apartment existing = repository.findByAvitoId(detail.getAvitoId()).orElse(detail);
            details.enrichFromDetailHtml(existing, html);
            return List.of(existing);
        }
        int stopIdx = html.indexOf(STOP_MARKER);
        String cleanHtml = (stopIdx != -1) ? html.substring(0, stopIdx) : html;

        Document doc = Jsoup.parse(cleanHtml);
        doc.select("[data-marker=itemsCarousel]").remove();

        Elements items = doc.select("[data-marker=item]");

        List<Apartment> result = new ArrayList<>();
        for (Element el : items) {
            parseItem(el).ifPresent(result::add);
        }
        if (result.isEmpty()) throw new IllegalArgumentException("Объявления Авито не найдены. Вставьте HTML страницы поиска или квартиры, а не обычный текст.");
        return result;
    }

    private Optional<Apartment> parseItem(Element el) {
        String avitoId = el.attr("data-item-id");
        if (avitoId.isBlank()) return Optional.empty();

        String url = AvitoUrls.findOfferLink(el, avitoId);
        if (url == null) return Optional.empty();

        Apartment apt = new Apartment();
        apt.setAvitoId(avitoId);
        apt.setUrl(url);
        return Optional.of(apt);
    }

    private Apartment upsert(Apartment incoming) {
        if (Boolean.TRUE.equals(incoming.getDetailVisited())) return repository.save(incoming);
        return repository.findByAvitoId(incoming.getAvitoId())
                .map(existing -> {
                    existing.setUrl(incoming.getUrl());
                    if (existing.getTitle() == null) existing.setTitle(incoming.getTitle());
                    if (existing.getAddress() == null) existing.setAddress(incoming.getAddress());
                    if (existing.getPrice() == null && incoming.getPrice() != null) {
                        existing.setPrice(incoming.getPrice());
                        existing.setCurrency(incoming.getCurrency());
                    }
                    return repository.save(existing);
                })
                .orElseGet(() -> repository.save(incoming));
    }

}
