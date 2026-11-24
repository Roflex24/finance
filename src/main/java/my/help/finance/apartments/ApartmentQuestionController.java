package my.help.finance.apartments;

import lombok.RequiredArgsConstructor;
import my.help.finance.common.exception.BusinessValidationException;
import my.help.finance.common.exception.ResourceNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/apartments/questions")
@RequiredArgsConstructor
public class ApartmentQuestionController {
    private final ApartmentQuestionRepository repository;

    public record CreateQuestionRequest(String text, String description) {}

    public record UpdateQuestionRequest(String text, Boolean completed, String description) {}

    @GetMapping
    public List<ApartmentQuestion> list() {
        return repository.findAllInDisplayOrder();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApartmentQuestion create(@RequestBody CreateQuestionRequest request) {
        ApartmentQuestion question = new ApartmentQuestion();
        question.setText(validateText(request.text()));
        question.setDescription(ApartmentListDescription.normalize(request.description()));
        return repository.save(question);
    }

    @PutMapping("/order")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void reorder(@RequestBody ApartmentListOrder order) {
        order.applyTo(repository.findAllForUpdate(), ApartmentQuestion::getId, ApartmentQuestion::setSortOrder);
    }

    @PutMapping("/{id}")
    @Transactional
    public ApartmentQuestion update(@PathVariable Long id, @RequestBody UpdateQuestionRequest request) {
        if (request.text() == null && request.completed() == null && request.description() == null) {
            throw new BusinessValidationException("Укажите текст вопроса, его описание или статус");
        }

        ApartmentQuestion question = findForUpdate(id);
        if (request.text() != null) {
            question.setText(validateText(request.text()));
        }
        if (request.completed() != null) {
            question.setCompleted(request.completed());
        }
        if (request.description() != null) {
            question.setDescription(ApartmentListDescription.normalize(request.description()));
        }
        return question;
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(@PathVariable Long id) {
        repository.delete(findForUpdate(id));
    }

    private ApartmentQuestion findForUpdate(Long id) {
        return repository.findForUpdateById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Вопрос не найден"));
    }

    private String validateText(String text) {
        String question = text == null ? "" : text.strip();
        if (question.isEmpty() || question.length() > ApartmentQuestion.MAX_TEXT_LENGTH) {
            throw new BusinessValidationException("Текст вопроса должен содержать от 1 до "
                    + ApartmentQuestion.MAX_TEXT_LENGTH + " символов");
        }
        if (question.indexOf('\0') >= 0) {
            throw new BusinessValidationException("Текст вопроса содержит недопустимый символ");
        }
        return question;
    }
}
