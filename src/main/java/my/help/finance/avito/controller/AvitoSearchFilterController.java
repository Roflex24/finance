package my.help.finance.avito.controller;

import lombok.RequiredArgsConstructor;
import my.help.finance.avito.entity.AvitoSearchFilter;
import my.help.finance.avito.repository.AvitoSearchFilterRepository;
import my.help.finance.common.exception.ResourceNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.Locale;

@RestController
@RequestMapping("/api/avito/search-filters")
@RequiredArgsConstructor
public class AvitoSearchFilterController {
    private final AvitoSearchFilterRepository repository;

    public record FilterRequest(String name, String url) {}

    @GetMapping
    public List<AvitoSearchFilter> list() {
        return repository.findAllByOrderByIdAsc();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AvitoSearchFilter create(@RequestBody FilterRequest request) {
        return save(new AvitoSearchFilter(), request);
    }

    @PutMapping("/{id}")
    @Transactional
    public AvitoSearchFilter update(@PathVariable Long id, @RequestBody FilterRequest request) {
        return save(find(id), request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(@PathVariable Long id) {
        repository.delete(find(id));
    }

    private AvitoSearchFilter find(Long id) {
        return repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Фильтр не найден"));
    }

    private AvitoSearchFilter save(AvitoSearchFilter filter, FilterRequest request) {
        if (request == null || request.name() == null || request.name().isBlank() || request.name().trim().length() > 100)
            throw new IllegalArgumentException("Название должно содержать от 1 до 100 символов");
        String url = request.url() == null ? "" : request.url().trim();
        if (url.isEmpty() || url.length() > 8192)
            throw new IllegalArgumentException("Укажите ссылку на Авито длиной до 8192 символов");
        URI uri;
        try { uri = URI.create(url); }
        catch (IllegalArgumentException ex) { throw new IllegalArgumentException("Некорректная ссылка на Авито"); }
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                || !(host.equals("avito.ru") || host.endsWith(".avito.ru")) || uri.getUserInfo() != null)
            throw new IllegalArgumentException("Используйте ссылку http:// или https:// на avito.ru");
        filter.setName(request.name().trim());
        filter.setUrl(url);
        return repository.save(filter);
    }
}
