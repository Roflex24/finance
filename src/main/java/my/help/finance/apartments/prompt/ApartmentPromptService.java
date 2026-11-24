package my.help.finance.apartments.prompt;

import lombok.RequiredArgsConstructor;
import my.help.finance.common.exception.BusinessValidationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class ApartmentPromptService {
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{([^{}]*)}}");

    private final ApartmentPromptTemplateRepository repository;

    @Transactional(readOnly = true)
    public String getTemplate(PromptSource source, PromptMode mode) {
        return getTemplate(templateKey(source, mode));
    }

    @Transactional
    public String saveTemplate(PromptSource source, PromptMode mode, String text) {
        return saveTemplate(templateKey(source, mode), mode::supports, text);
    }

    @Transactional(readOnly = true)
    public String render(PromptSource source, PromptMode mode, Function<Set<String>, Map<String, String>> values) {
        return render(templateKey(source, mode), mode::supports, values);
    }

    @Transactional(readOnly = true)
    String getTemplate(String key) {
        return repository.findText(key);
    }

    @Transactional
    String saveTemplate(String key, Predicate<String> supportsVariable, String text) {
        if (text == null || text.isBlank()) {
            throw new BusinessValidationException("Введите текст промпта");
        }
        if (text.indexOf('\0') >= 0) {
            throw new BusinessValidationException("Текст промпта содержит недопустимый символ");
        }
        variables(text, supportsVariable);
        repository.upsert(key, text);
        return text;
    }

    @Transactional(readOnly = true)
    String render(String key, Predicate<String> supportsVariable, Function<Set<String>, Map<String, String>> values) {
        String text = getTemplate(key);
        if (text.isBlank()) {
            throw new BusinessValidationException("Сначала сохраните текст промпта для выбранного режима");
        }

        Set<String> requested = variables(text, supportsVariable);
        Map<String, String> replacements = values.apply(requested);
        return PLACEHOLDER.matcher(text).replaceAll(match ->
                Matcher.quoteReplacement(Objects.toString(replacements.get(match.group(1).strip()), "")));
    }

    private static String templateKey(PromptSource source, PromptMode mode) {
        return source.name() + "_" + mode.name();
    }

    private static Set<String> variables(String text, Predicate<String> supportsVariable) {
        Set<String> variables = new HashSet<>();
        Matcher matcher = PLACEHOLDER.matcher(text);
        while (matcher.find()) {
            String name = matcher.group(1).strip();
            if (!supportsVariable.test(name)) {
                String placeholder = matcher.group();
                if (placeholder.length() > 100) {
                    placeholder = placeholder.substring(0, 100) + "…";
                }
                throw new BusinessValidationException("Недоступная переменная в этом режиме: " + placeholder);
            }
            variables.add(name);
        }
        return Set.copyOf(variables);
    }
}
