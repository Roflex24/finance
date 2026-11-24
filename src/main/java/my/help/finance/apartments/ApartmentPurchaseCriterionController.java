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
@RequestMapping("/api/apartments/criteria")
@RequiredArgsConstructor
public class ApartmentPurchaseCriterionController {
    private final ApartmentPurchaseCriterionRepository repository;

    public record CriterionRequest(String text, String description) {}

    @GetMapping
    public List<ApartmentPurchaseCriterion> list() {
        return repository.findAllInDisplayOrder();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApartmentPurchaseCriterion create(@RequestBody CriterionRequest request) {
        ApartmentPurchaseCriterion criterion = new ApartmentPurchaseCriterion();
        criterion.setText(validateText(request.text()));
        criterion.setDescription(ApartmentListDescription.normalize(request.description()));
        return repository.save(criterion);
    }

    @PutMapping("/order")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void reorder(@RequestBody ApartmentListOrder order) {
        order.applyTo(repository.findAllForUpdate(), ApartmentPurchaseCriterion::getId,
                ApartmentPurchaseCriterion::setSortOrder);
    }

    @PutMapping("/{id}")
    @Transactional
    public ApartmentPurchaseCriterion update(@PathVariable Long id, @RequestBody CriterionRequest request) {
        if (request.text() == null && request.description() == null) {
            throw new BusinessValidationException("Укажите текст или описание критерия");
        }
        String text = request.text() == null ? null : validateText(request.text());
        ApartmentPurchaseCriterion criterion = findForUpdate(id);
        if (text != null) {
            criterion.setText(text);
        }
        if (request.description() != null) {
            criterion.setDescription(ApartmentListDescription.normalize(request.description()));
        }
        return criterion;
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(@PathVariable Long id) {
        repository.delete(findForUpdate(id));
    }

    private ApartmentPurchaseCriterion findForUpdate(Long id) {
        return repository.findForUpdateById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Критерий не найден"));
    }

    private String validateText(String text) {
        String criterionText = text == null ? "" : text.strip();
        if (criterionText.isEmpty() || criterionText.length() > ApartmentPurchaseCriterion.MAX_TEXT_LENGTH) {
            throw new BusinessValidationException("Текст критерия должен содержать от 1 до "
                    + ApartmentPurchaseCriterion.MAX_TEXT_LENGTH + " символов");
        }
        if (criterionText.indexOf('\0') >= 0) {
            throw new BusinessValidationException("Текст критерия содержит недопустимый символ");
        }
        return criterionText;
    }
}
