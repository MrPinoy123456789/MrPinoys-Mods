package chatguard.api;

/**
 * A stand-in for ChatGuard's API (ChatGuard 292d90e9, chatguard.api.ChatGuardApi) in Foundry's game tests only, so the
 * bottle's reflection lookup finds a filter: anything with "rude" in it is not allowed. Never in the Foundry jar.
 */
public final class ChatGuardApi {
    private ChatGuardApi() {}

    public static boolean allowed(String text) {
        return text != null && !text.toLowerCase(java.util.Locale.ROOT).contains("rude");
    }

    public static String masked(String text) {
        return text == null ? "" : text.replaceAll("(?i)rude", "****");
    }
}
