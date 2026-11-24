package my.help.finance.apartments;

import my.help.finance.common.exception.BusinessValidationException;

final class ApartmentListDescription {
    private static final int MAX_LENGTH = 10_000;

    private ApartmentListDescription() {}

    static String normalize(String description) {
        if (description == null) {
            return null;
        }
        if (description.length() > MAX_LENGTH) {
            throw new BusinessValidationException("Описание должно содержать не более " + MAX_LENGTH + " символов");
        }
        if (description.indexOf('\0') >= 0) {
            throw new BusinessValidationException("Описание содержит недопустимый символ");
        }
        String text = description.strip();
        return text.isEmpty() ? null : text;
    }
}
