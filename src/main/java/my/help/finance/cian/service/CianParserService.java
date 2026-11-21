package my.help.finance.cian.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import my.help.finance.cian.entity.CianApartment;
import my.help.finance.cian.repository.CianApartmentRepository;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Парсер страницы ПОИСКА Циан.
 * Собираем только {@code cianId} и {@code url} — всё остальное
 * дополняет ручной импорт детальных страниц.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CianParserService {


    private final CianApartmentRepository repository;
    private final CianDetailPageParserService details;

    @Transactional
    public List<CianApartment> parseAndSaveMultiple(List<String> htmlContents) {
        Map<String, CianApartment> deduped = new LinkedHashMap<>();
        int totalParsed = 0;

        for (String html : htmlContents) {
            List<CianApartment> parsedFromFile = parseHtml(html);
            totalParsed += parsedFromFile.size();
            for (CianApartment apt : parsedFromFile) {
                deduped.put(apt.getCianId(), apt);
            }
        }

        List<CianApartment> saved = new ArrayList<>();
        for (CianApartment apt : deduped.values()) {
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
    public boolean deleteApartmentByCianId(String cianId) {
        return repository.findByCianId(cianId)
                .map(apt -> {
                    repository.delete(apt);
                    return true;
                })
                .orElse(false);
    }

    @Transactional
    public CianApartment updateFromDetailHtml(String id, String html) {
        CianApartment existing = repository.findByCianId(id).orElseThrow(() ->
                new my.help.finance.common.exception.ResourceNotFoundException("Квартира не найдена"));
        if (!details.enrichFromDetailHtml(existing, html))
            throw new IllegalArgumentException("HTML не содержит это объявление Циан. Проверьте ID и скопируйте исходный код нужной квартиры.");
        existing.setDetailVisited(true);
        existing.setDetailVisitedAt(java.time.LocalDateTime.now());
        return repository.save(existing);
    }

    // ------------------------------------------------------------------

    List<CianApartment> parseHtml(String html) {
        Document doc = Jsoup.parse(html);
        Map<String, CianApartment> result = new LinkedHashMap<>();
        for (Element link : doc.select("a[href]")) {
            String url = CianUrls.offerUrl(link.attr("href"));
            if (url == null) continue;
            String id = CianUrls.offerId(url);
            if (result.containsKey(id)) continue;
            CianApartment apt = new CianApartment();
            apt.setCianId(id);
            apt.setUrl(url);
            Element card = link.closest("[data-name=CardComponent], [data-name=OfferCard], article");
            if (card != null) details.readFields(card, apt);
            result.put(id, apt);
        }
        // Manual import also accepts saved detail pages.
        String detailUrl = my.help.finance.common.ListingUrlParser.parse(doc, CianUrls::offerUrl);
        if (detailUrl != null) {
            CianApartment apt = new CianApartment();
            apt.setCianId(CianUrls.offerId(detailUrl));
            apt.setUrl(detailUrl);
            if (details.enrichFromDetailHtml(apt, html)) {
                apt.setDetailVisited(true);
                apt.setDetailVisitedAt(java.time.LocalDateTime.now());
                return List.of(apt);
            }
        }
        if (result.isEmpty()) {
            throw new IllegalArgumentException("Объявления Циан не найдены. Проверьте, что сохранена страница с результатами поиска, а не проверка доступа или пустая выдача.");
        }
        return new ArrayList<>(result.values());
    }

    private CianApartment upsert(CianApartment incoming) {
        return repository.findByCianId(incoming.getCianId())
                .map(existing -> {
                    existing.setUrl(incoming.getUrl());
                    CianDetailPageParserService.copyFields(incoming, existing);
                    if (Boolean.TRUE.equals(incoming.getDetailVisited())) {
                        existing.setDetailVisited(true);
                        existing.setDetailVisitedAt(incoming.getDetailVisitedAt());
                    }
                    return repository.save(existing);
                })
                .orElseGet(() -> repository.save(incoming));
    }

}
