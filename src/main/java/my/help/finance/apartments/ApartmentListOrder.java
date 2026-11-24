package my.help.finance.apartments;

import my.help.finance.common.exception.BusinessValidationException;
import my.help.finance.common.exception.ConflictException;
import tools.jackson.databind.JsonNode;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.ObjIntConsumer;

public record ApartmentListOrder(List<JsonNode> ids) {
    <T> void applyTo(List<T> items, Function<T, Long> getId, ObjIntConsumer<T> setSortOrder) {
        Set<Long> orderedIds = validateIds();
        Map<Long, T> itemsById = new HashMap<>();
        for (T item : items) {
            itemsById.put(getId.apply(item), item);
        }
        if (!itemsById.keySet().equals(orderedIds)) {
            throw new ConflictException("Список изменился. Обновите его и попробуйте снова");
        }

        int position = 0;
        for (Long id : orderedIds) {
            setSortOrder.accept(itemsById.get(id), position++);
        }
    }

    private Set<Long> validateIds() {
        if (ids == null) {
            throw new BusinessValidationException("Укажите порядок элементов списка");
        }

        Set<Long> orderedIds = new LinkedHashSet<>();
        for (JsonNode id : ids) {
            if (id == null || !id.isIntegralNumber() || !id.canConvertToLong()
                    || id.longValue() <= 0 || !orderedIds.add(id.longValue())) {
                throw new BusinessValidationException("Порядок должен содержать уникальные идентификаторы элементов");
            }
        }
        return orderedIds;
    }
}
