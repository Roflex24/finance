package my.help.finance.apartments.prompt;

public final class ApartmentPromptPayload {
    private ApartmentPromptPayload() {}

    public record Template(String text) {}

    public record BuildRequest(String mode, String listingId, String history) {}

    public record BuildResponse(String prompt, int length) {
        public BuildResponse(String prompt) {
            this(prompt, prompt.length());
        }
    }
}
