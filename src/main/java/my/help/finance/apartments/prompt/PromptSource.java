package my.help.finance.apartments.prompt;

public enum PromptSource {
    AVITO("Авито"),
    CIAN("Циан");

    private final String label;

    PromptSource(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
