package my.help.finance.general.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

public record CashbackBatchRq(
        @NotEmpty(message = "Добавьте хотя бы одно изменение")
        List<@NotNull @Valid Update> updates
) {
    public record Update(
            @NotNull(message = "ID кешбека обязателен")
            @Positive(message = "ID кешбека должен быть положительным")
            Long id,

            @NotBlank(message = "Категория обязательна")
            @Size(max = 255, message = "Название категории должно быть не длиннее 255 символов")
            String category,

            @NotNull(message = "Процент кешбека обязателен")
            @DecimalMin(value = "0.01", message = "Процент кешбека должен быть не меньше 0,01")
            BigDecimal percentage
    ) {}
}
