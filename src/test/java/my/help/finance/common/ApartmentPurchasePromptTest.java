package my.help.finance.common;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.stream.IntStream;
import static org.assertj.core.api.Assertions.assertThat;

class ApartmentPurchasePromptTest {
    private ApartmentPurchasePrompt.Listing listing(String id, int rooms, double area, String description) {
        return new ApartmentPurchasePrompt.Listing(id, description, "https://avito.ru/" + id,
                8_000_000L, 160_000L, "RUB", rooms, area, 3, 9, description,
                description, 10, description, description, 2000, true, null, "Seller description");
    }

    @Test
    void includesOnlyMatchingCandidatesAndDoesNotRepeatSelectedApartment() {
        var selected = listing("target", 2, 50, "Selected title");
        String prompt = ApartmentPurchasePrompt.build("Авито", selected, List.of(selected,
                listing("match", 2, 55, "Matching title"),
                listing("wrong-rooms", 3, 50, "Other rooms"),
                listing("wrong-area", 2, 90, "Other area")));
        assertThat(prompt).contains("Seller description", "ID: match", "Selected title", "не подтверждённые аналоги")
                .doesNotContain("ID: wrong-rooms", "ID: wrong-area");
        assertThat(prompt.split("ID: target", -1)).hasSize(2);
    }

    @Test
    void limitsLongContextWithoutLosingPurchaseInstructionsOrSelectedListing() {
        var selected = listing("target", 2, 50, "Selected title");
        var candidates = IntStream.range(0, 30).mapToObj(i -> listing("other-" + i, 2, 50, "x".repeat(3000))).toList();
        String prompt = ApartmentPurchasePrompt.build("Авито", selected, candidates);
        assertThat(prompt.length()).isLessThanOrEqualTo(60_000);
        assertThat(prompt).contains("Selected title", "Вопросы продавцу", "Торг:", "ограничения длины промпта");
    }
}
