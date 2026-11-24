package my.help.finance.cian.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import my.help.finance.apartments.prompt.ApartmentAnalysisService;
import my.help.finance.apartments.prompt.ApartmentPromptPayload.BuildRequest;
import my.help.finance.apartments.prompt.ApartmentPromptPayload.BuildResponse;
import my.help.finance.apartments.prompt.ApartmentPromptPayload.Template;
import my.help.finance.apartments.prompt.ApartmentPromptService;
import my.help.finance.apartments.prompt.PromptMode;
import my.help.finance.apartments.prompt.PromptSource;
import my.help.finance.cian.dto.CianParseRs;
import my.help.finance.cian.entity.CianApartment;
import my.help.finance.cian.repository.CianApartmentRepository;
import my.help.finance.cian.service.CianParserService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api/cian/apartments")
@RequiredArgsConstructor
@Tag(name = "Cian API", description = "Парсинг и работа с циан")
public class CianApartmentController {

    private final CianParserService parserService;
    private final CianApartmentRepository repository;
    private final ApartmentAnalysisService analysisService;
    private final ApartmentPromptService promptService;

    @PostMapping(value = "/parse", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<CianParseRs> parseHtmlFiles(
            @RequestParam("files") List<MultipartFile> files
    ) {
        if (files == null || files.isEmpty() || files.stream().allMatch(MultipartFile::isEmpty)) {
            return ResponseEntity.badRequest()
                    .body(new CianParseRs(0, List.of(), "Файлы не выбраны"));
        }

        List<String> htmlContents = new ArrayList<>();
        List<String> skippedFiles = new ArrayList<>();

        for (MultipartFile file : files) {
            if (file.isEmpty()) continue;

            String filename = file.getOriginalFilename();
            if (filename == null || !filename.toLowerCase(java.util.Locale.ROOT).matches(".*\\.html?")) {
                skippedFiles.add(filename);
                continue;
            }

            try {
                byte[] bytes = file.getBytes();
                String html;
                try {
                    html = new String(bytes, StandardCharsets.UTF_8);
                } catch (Exception e) {
                    html = new String(bytes, Charset.forName("windows-1251"));
                }
                htmlContents.add(html);
            } catch (IOException e) {
                return ResponseEntity.internalServerError()
                        .body(new CianParseRs(0, List.of(),
                                "Ошибка чтения файла " + filename + ": " + e.getMessage()));
            }
        }

        if (htmlContents.isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(new CianParseRs(0, List.of(),
                            "Среди загруженных файлов нет подходящих .html/.htm"));
        }

        try {
            List<CianApartment> saved = parserService.parseAndSaveMultiple(htmlContents);

            String warning = skippedFiles.isEmpty() ? null
                    : "Пропущены файлы (не .html/.htm): " + skippedFiles;

            return ResponseEntity.ok(new CianParseRs(saved.size(), saved, warning));

        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(new CianParseRs(0, List.of(), e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.internalServerError()
                    .body(new CianParseRs(0, List.of(), "Ошибка парсинга: " + e.getMessage()));
        }
    }

    @GetMapping
    public List<CianApartment> getAllApartments() {
        return repository.findAll();
    }

    @GetMapping("/{cianId}")
    public ResponseEntity<CianApartment> getByCianId(@PathVariable String cianId) {
        return repository.findByCianId(cianId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAllApartments() {
        parserService.deleteAllApartments();
    }

    @DeleteMapping("/{cianId}")
    public ResponseEntity<Void> deleteApartment(@PathVariable String cianId) {
        boolean deleted = parserService.deleteApartmentByCianId(cianId);
        return deleted ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    public record HtmlImportRq(String html) {}

    @PostMapping("/parse-html")
    public List<CianApartment> parseClipboard(@RequestBody HtmlImportRq body) {
        validateHtml(body);
        return parserService.parseAndSaveMultiple(List.of(body.html()));
    }

    @PostMapping("/{cianId}/parse-html")
    public CianApartment updateFromClipboard(@PathVariable String cianId, @RequestBody HtmlImportRq body) {
        validateHtml(body);
        return parserService.updateFromDetailHtml(cianId, body.html());
    }

    private void validateHtml(HtmlImportRq body) {
        if (body == null || body.html() == null || body.html().isBlank())
            throw new IllegalArgumentException("Вставьте HTML страницы поиска или объявления");
        if (body.html().length() > 10_000_000)
            throw new IllegalArgumentException("HTML превышает 10 МБ. Загрузите данные отдельными страницами.");
    }

    @GetMapping("/analysis/templates/{mode}")
    public Template getTemplate(@PathVariable String mode) {
        return new Template(promptService.getTemplate(PromptSource.CIAN, PromptMode.fromValue(mode)));
    }

    @PutMapping("/analysis/templates/{mode}")
    public Template saveTemplate(@PathVariable String mode, @RequestBody Template template) {
        return new Template(promptService.saveTemplate(PromptSource.CIAN, PromptMode.fromValue(mode), template.text()));
    }

    @GetMapping("/analysis/prompt")
    public BuildResponse getAnalysisPrompt(@RequestParam(required = false) String listingId) {
        PromptMode mode = listingId == null ? PromptMode.ALL : PromptMode.LISTING;
        return new BuildResponse(analysisService.buildPrompt(PromptSource.CIAN, mode, listingId, null));
    }

    @PostMapping("/analysis/prompt")
    public BuildResponse buildAnalysisPrompt(@RequestBody BuildRequest request) {
        return new BuildResponse(analysisService.buildPrompt(PromptSource.CIAN, PromptMode.fromValue(request.mode()),
                request.listingId(), request.history()));
    }
}
