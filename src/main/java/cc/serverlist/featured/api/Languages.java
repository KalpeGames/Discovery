package cc.serverlist.featured.api;

import net.minecraft.client.Minecraft;

import java.util.List;
import java.util.Map;

/**
 * The languages servers are played in: the codes serverlist.cc sends ({@code nl}, {@code pt},
 * {@code zh_cn}...), their names, and which one the player's game is set to.
 *
 * <p>The featured document says each server's language (the owner's word, Lunar's mappings,
 * the country domain, or the MOTD's words, in that order). A server that came from the plain
 * list for a search has none, so {@link #of} falls back to its country domain alone.
 */
public final class Languages {
    private Languages() {
    }

    /** The filter's choices after Any and Mine: the languages with the most servers first. */
    public static final List<String> FILTER = List.of("en", "de", "nl", "pl", "pt", "es", "fr", "it", "ru", "cs",
            "tr", "hu", "ro", "sv", "no", "da", "fi", "lt", "zh_cn", "ja", "ko", "vi", "id");

    private static final Map<String, String> NAMES = Map.ofEntries(
            Map.entry("en", "English"), Map.entry("es", "Spanish"), Map.entry("fr", "French"), Map.entry("de", "German"),
            Map.entry("pt", "Portuguese"), Map.entry("it", "Italian"), Map.entry("nl", "Dutch"), Map.entry("ca", "Catalan"),
            Map.entry("sv", "Swedish"), Map.entry("no", "Norwegian"), Map.entry("da", "Danish"), Map.entry("fi", "Finnish"),
            Map.entry("is", "Icelandic"), Map.entry("lt", "Lithuanian"), Map.entry("lv", "Latvian"), Map.entry("et", "Estonian"),
            Map.entry("pl", "Polish"), Map.entry("cs", "Czech"), Map.entry("sk", "Slovak"), Map.entry("hu", "Hungarian"),
            Map.entry("ro", "Romanian"), Map.entry("bg", "Bulgarian"), Map.entry("hr", "Croatian"), Map.entry("sr", "Serbian"),
            Map.entry("uk", "Ukrainian"), Map.entry("ru", "Russian"), Map.entry("el", "Greek"), Map.entry("tr", "Turkish"),
            Map.entry("zh_cn", "Chinese"), Map.entry("zh_tw", "Chinese (Traditional)"), Map.entry("ja", "Japanese"),
            Map.entry("ko", "Korean"), Map.entry("th", "Thai"), Map.entry("vi", "Vietnamese"), Map.entry("id", "Indonesian"),
            Map.entry("ms", "Malay"), Map.entry("tl", "Filipino"), Map.entry("hi", "Hindi"), Map.entry("bn", "Bengali"),
            Map.entry("ar", "Arabic"), Map.entry("he", "Hebrew"), Map.entry("fa", "Persian"), Map.entry("sw", "Swahili"),
            Map.entry("af", "Afrikaans"));

    /** Country domains that settle it, the same table the API uses; .be, .ch, .gg and the like say nothing. */
    private static final Map<String, String> TLD = Map.ofEntries(
            Map.entry("nl", "nl"), Map.entry("de", "de"), Map.entry("at", "de"), Map.entry("pl", "pl"), Map.entry("cz", "cs"),
            Map.entry("sk", "sk"), Map.entry("fr", "fr"), Map.entry("es", "es"), Map.entry("it", "it"), Map.entry("pt", "pt"),
            Map.entry("br", "pt"), Map.entry("ru", "ru"), Map.entry("su", "ru"), Map.entry("by", "ru"), Map.entry("ua", "uk"),
            Map.entry("tr", "tr"), Map.entry("hu", "hu"), Map.entry("ro", "ro"), Map.entry("md", "ro"), Map.entry("dk", "da"),
            Map.entry("se", "sv"), Map.entry("no", "no"), Map.entry("fi", "fi"), Map.entry("is", "is"), Map.entry("lt", "lt"),
            Map.entry("lv", "lv"), Map.entry("ee", "et"), Map.entry("gr", "el"), Map.entry("bg", "bg"), Map.entry("hr", "hr"),
            Map.entry("rs", "sr"), Map.entry("jp", "ja"), Map.entry("kr", "ko"), Map.entry("cn", "zh_cn"), Map.entry("tw", "zh_tw"),
            Map.entry("hk", "zh_tw"), Map.entry("vn", "vi"), Map.entry("th", "th"), Map.entry("id", "id"), Map.entry("my", "ms"),
            Map.entry("ph", "tl"), Map.entry("il", "he"), Map.entry("ir", "fa"), Map.entry("mx", "es"), Map.entry("ar", "es"),
            Map.entry("cl", "es"), Map.entry("pe", "es"), Map.entry("uy", "es"), Map.entry("cat", "ca"));

    public static String name(String code) {
        return code == null ? "Unknown" : NAMES.getOrDefault(code, code);
    }

    /** Whether the mod has a flag for it. */
    public static boolean known(String code) {
        return code != null && NAMES.containsKey(code);
    }

    /** The server's main language, or null when nothing says. */
    public static String of(TrackedServer s) {
        if (!s.langs().isEmpty()) {
            return s.langs().get(0);
        }
        return byDomain(s.host());
    }

    /**
     * Whether the server is mainly played in {@code code}. Only its main language counts: some
     * networks tick every language Lunar offers (Hoplite lists 14), and a German network that
     * also lists Dutch is still a German server to a Dutch player. English is the exception, as
     * an international server that lists it is one you can play in English. Unknown counts as
     * English, as most of the list is.
     */
    public static boolean speaks(TrackedServer s, String code) {
        if (!s.langs().isEmpty()) {
            return s.langs().get(0).equals(code) || ("en".equals(code) && s.langs().contains("en"));
        }
        String guess = byDomain(s.host());
        return guess == null ? "en".equals(code) : guess.equals(code);
    }

    public static String byDomain(String host) {
        if (host == null) {
            return null;
        }
        String h = host.toLowerCase(java.util.Locale.ROOT);
        int dot = h.lastIndexOf('.');
        return dot < 0 ? null : TLD.get(h.substring(dot + 1));
    }

    /** The language the game is set to, as one of our codes ("nl_nl" → "nl", "pt_br" → "pt"). */
    public static String mine() {
        String code = Minecraft.getInstance().options.languageCode;
        if (code == null || code.isEmpty()) {
            return "en";
        }
        code = code.toLowerCase(java.util.Locale.ROOT);
        if (code.equals("zh_cn")) {
            return "zh_cn";
        }
        if (code.startsWith("zh_")) {
            return "zh_tw";
        }
        int us = code.indexOf('_');
        String base = us < 0 ? code : code.substring(0, us);
        return switch (base) {
            case "nb", "nn" -> "no";
            case "fil" -> "tl";
            default -> base;
        };
    }
}
