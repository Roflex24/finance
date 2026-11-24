package my.help.finance.avito.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import my.help.finance.apartments.prompt.ApartmentAnalysisService;
import my.help.finance.apartments.prompt.ApartmentPromptPayload.BuildRequest;
import my.help.finance.apartments.prompt.ApartmentPromptPayload.BuildResponse;
import my.help.finance.apartments.prompt.ApartmentPromptPayload.Template;
import my.help.finance.apartments.prompt.ApartmentPromptService;
import my.help.finance.apartments.prompt.PromptMode;
import my.help.finance.apartments.prompt.PromptSource;
import my.help.finance.avito.dto.ParseRs;
import my.help.finance.avito.entity.Apartment;
import my.help.finance.avito.repository.ApartmentRepository;
import my.help.finance.avito.service.AvitoParserService;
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
@RequestMapping("/api/apartments")
@RequiredArgsConstructor
@Tag(name = "Avito API", description = "Парсинг и работа с авито")
public class ApartmentController {

    private final AvitoParserService parserService;
    private final ApartmentRepository repository;
    private final ApartmentAnalysisService analysisService;
    private final ApartmentPromptService promptService;

    @PostMapping(value = "/parse", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ParseRs> parseHtmlFiles(
            @RequestParam("files") List<MultipartFile> files
    ) {
        if (files == null || files.isEmpty() || files.stream().allMatch(MultipartFile::isEmpty)) {
            return ResponseEntity.badRequest()
                    .body(new ParseRs(0, List.of(), "Файлы не выбраны"));
        }

        List<String> htmlContents = new ArrayList<>();
        List<String> skippedFiles = new ArrayList<>();

        for (MultipartFile file : files) {
            if (file.isEmpty()) continue;

            String filename = file.getOriginalFilename();
            if (filename == null || !filename.matches("(?i).*\\.(html?|txt)")) {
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
                        .body(new ParseRs(0, List.of(),
                                "Ошибка чтения файла " + filename + ": " + e.getMessage()));
            }
        }

        if (htmlContents.isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(new ParseRs(0, List.of(),
                            "Загрузите файл с HTML в формате .html, .htm или .txt"));
        }

        try {
            List<Apartment> saved = parserService.parseAndSaveMultiple(htmlContents);

            String warning = skippedFiles.isEmpty() ? null
                    : "Пропущены файлы неподдерживаемого формата: " + skippedFiles;

            return ResponseEntity.ok(new ParseRs(saved.size(), saved, warning));

        } catch (Exception e) {
            return ResponseEntity.internalServerError()
                    .body(new ParseRs(0, List.of(), "Ошибка парсинга: " + e.getMessage()));
        }
    }

    @GetMapping
    public List<Apartment> getAllApartments() {
        return repository.findAll();
    }

    @GetMapping("/{avitoId}")
    public ResponseEntity<Apartment> getByAvitoId(@PathVariable String avitoId) {
        return repository.findByAvitoId(avitoId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAllApartments() {
        parserService.deleteAllApartments();
    }

    @DeleteMapping("/{avitoId}")
    public ResponseEntity<Void> deleteApartment(@PathVariable String avitoId) {
        boolean deleted = parserService.deleteApartmentByAvitoId(avitoId);
        return deleted ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    public record HtmlImportRq(String html) {}

    @PostMapping("/parse-html")
    public List<Apartment> parseClipboard(@RequestBody HtmlImportRq body) {
        validateHtml(body);
        return parserService.parseAndSaveMultiple(List.of(body.html()));
    }

    @PostMapping("/{avitoId}/parse-html")
    public Apartment updateFromClipboard(@PathVariable String avitoId, @RequestBody HtmlImportRq body) {
        validateHtml(body);
        return parserService.updateFromDetailHtml(avitoId, body.html());
    }

    private void validateHtml(HtmlImportRq body) {
        if (body == null || body.html() == null || body.html().isBlank())
            throw new IllegalArgumentException("Вставьте HTML страницы поиска или объявления");
        if (body.html().length() > 10_000_000)
            throw new IllegalArgumentException("HTML превышает 10 МБ. Загрузите данные отдельными страницами.");
    }

    @GetMapping("/analysis/templates/{mode}")
    public Template getTemplate(@PathVariable String mode) {
        return new Template(promptService.getTemplate(PromptSource.AVITO, PromptMode.fromValue(mode)));
    }

    @PutMapping("/analysis/templates/{mode}")
    public Template saveTemplate(@PathVariable String mode, @RequestBody Template template) {
        return new Template(promptService.saveTemplate(PromptSource.AVITO, PromptMode.fromValue(mode), template.text()));
    }

    @GetMapping("/analysis/prompt")
    public BuildResponse getAnalysisPrompt(@RequestParam(required = false) String listingId) {
        PromptMode mode = listingId == null ? PromptMode.ALL : PromptMode.LISTING;
        return new BuildResponse(analysisService.buildPrompt(PromptSource.AVITO, mode, listingId, null));
    }

    @PostMapping("/analysis/prompt")
    public BuildResponse buildAnalysisPrompt(@RequestBody BuildRequest request) {
        return new BuildResponse(analysisService.buildPrompt(PromptSource.AVITO, PromptMode.fromValue(request.mode()),
                request.listingId(), request.history()));
    }
}
