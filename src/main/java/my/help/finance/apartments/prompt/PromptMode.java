package my.help.finance.apartments.prompt;

import my.help.finance.common.exception.BusinessValidationException;

import java.util.Set;

public enum PromptMode {
    ALL,
    LISTING,
    CONVERSATION;

    private static final Set<String> APARTMENT_VARIABLES = Set.of(
            "apartment", "apartment.id", "apartment.title", "apartment.url", "apartment.price",
            "apartment.pricePerMeter", "apartment.currency", "apartment.rooms", "apartment.totalArea",
            "apartment.floor", "apartment.totalFloors", "apartment.address", "apartment.metroName",
            "apartment.metroMinutes", "apartment.renovation", "apartment.buildingType", "apartment.yearBuilt",
            "apartment.detailVisited", "apartment.updatedAt", "apartment.description", "apartment.registryCheck"
    );

    public static PromptMode fromValue(String value) {
        if (value == null) {
            throw new BusinessValidationException("Выберите режим промпта");
        }
        return switch (value) {
            case "all" -> ALL;
            case "listing" -> LISTING;
            case "conversation" -> CONVERSATION;
            default -> throw new BusinessValidationException("Неизвестный режим промпта");
        };
    }

    boolean supports(String variable) {
        if (variable.equals("source")) {
            return true;
        }
        return switch (this) {
            case ALL -> variable.equals("apartments") || variable.equals("apartmentsCount");
            case LISTING -> variable.equals("comparables") || APARTMENT_VARIABLES.contains(variable);
            case CONVERSATION -> variable.equals("history") || APARTMENT_VARIABLES.contains(variable);
        };
    }
}
