package my.help.finance.apartments.prompt;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import my.help.finance.apartments.ApartmentPurchaseCriterionRepository;
import my.help.finance.apartments.ApartmentQuestionRepository;
import my.help.finance.apartments.prompt.ApartmentPromptPayload.BuildResponse;
import my.help.finance.apartments.prompt.ApartmentPromptPayload.Template;
import my.help.finance.common.exception.ResourceNotFoundException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/apartments/{list:questions|criteria}")
@RequiredArgsConstructor
public class ApartmentListPromptController {
    private final ApartmentPromptService prompts;
    private final ApartmentQuestionRepository questions;
    private final ApartmentPurchaseCriterionRepository criteria;
    private final ObjectMapper json;

    @GetMapping("/prompt-template")
    public Template getTemplate(@PathVariable String list) {
        return new Template(prompts.getTemplate(templateKey(list)));
    }

    @PutMapping("/prompt-template")
    public Template saveTemplate(@PathVariable String list, @RequestBody Template template) {
        return new Template(prompts.saveTemplate(templateKey(list), list::equals, template.text()));
    }

    @PostMapping("/prompt")
    public BuildResponse buildPrompt(@PathVariable String list) {
        return new BuildResponse(prompts.render(templateKey(list), list::equals,
                variables -> variables.isEmpty() ? Map.of() : Map.of(list, listData(list))));
    }

    private String listData(String list) {
        List<?> entries = switch (list) {
            case "questions" -> questions.findAllInDisplayOrder().stream()
                    .map(question -> new QuestionEntry(question.getText(), question.isCompleted(), question.getDescription()))
                    .toList();
            case "criteria" -> criteria.findAllInDisplayOrder().stream()
                    .map(criterion -> new CriterionEntry(criterion.getText(), criterion.getDescription()))
                    .toList();
            default -> throw new ResourceNotFoundException("Список не найден");
        };
        return json.valueToTree(entries).toString();
    }

    private static String templateKey(String list) {
        return "LIST_" + list;
    }

    private record QuestionEntry(String text, boolean completed,
                                 @JsonInclude(JsonInclude.Include.NON_EMPTY) String description) {}

    private record CriterionEntry(String text, @JsonInclude(JsonInclude.Include.NON_EMPTY) String description) {}
}
