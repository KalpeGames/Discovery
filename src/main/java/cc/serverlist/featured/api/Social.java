package cc.serverlist.featured.api;

import cc.serverlist.featured.FeaturedClient;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Heart and comment counts per server, for the cards and the server page's banner. The comments
 * themselves, and hearting, are {@link SocialApi}'s.
 *
 * <p>Only what the API sends is real. A development client run with
 * {@code SERVERLIST_FAKE_SOCIAL=1} makes up plausible counts, so the card layout can be seen with
 * them in place. A release build never shows made-up numbers.
 */
public final class Social {
    /** One server's counts. */
    public record Counts(int hearts, int comments) {
    }

    private static final Map<String, Counts> REAL = new ConcurrentHashMap<>();
    private static final Map<String, Double> RATINGS = new ConcurrentHashMap<>();

    private Social() {
    }

    /**
     * Called by the featured parse for a server record that carries {@code hearts} or
     * {@code comments}, and with the fresh counts whenever the server page reads or changes them.
     */
    public static void put(String slug, int hearts, int comments) {
        if (hearts >= 0 || comments >= 0) {
            REAL.put(slug, new Counts(Math.max(0, hearts), Math.max(0, comments)));
        }
    }

    /** Called by the featured parse for a server record that carries {@code rating}, 0 to 5. */
    static void putRating(String slug, double rating) {
        if (rating >= 0) {
            RATINGS.put(slug, rating);
        }
    }

    /** Whether any server has a rating yet: until then the Rating sort isn't offered. */
    public static boolean hasRatings() {
        return !RATINGS.isEmpty() || faking();
    }

    /** The server's rating out of 5, or -1 when it has none. */
    public static double rating(TrackedServer s) {
        Double real = RATINGS.get(s.slug());
        if (real != null || !faking()) {
            return real == null ? -1 : real;
        }
        int h = Math.abs(s.slug().hashCode());
        return 3.0 + ((h >> 8) % 21) / 10.0;
    }

    /** Placeholder counts for layout work: only with SERVERLIST_FAKE_SOCIAL=1 in a dev run, never in a built jar. */
    public static boolean faking() {
        return "1".equals(FeaturedClient.devEnv("SERVERLIST_FAKE_SOCIAL"));
    }

    /** The counts for this server, or null when there are none to show (no hearts and no comments). */
    public static Counts of(TrackedServer s) {
        Counts real = REAL.get(s.slug());
        if (real != null || !faking()) {
            return real == null || real.hearts() == 0 && real.comments() == 0 ? null : real;
        }
        // Dev only: steady per server, roughly in proportion to its size.
        int h = Math.abs(s.slug().hashCode());
        int base = Math.max(s.players(), s.peakPlayers() / 20);
        int hearts = 12 + base * (8 + h % 9) / 100;
        int comments = 3 + hearts * (9 + (h >> 4) % 8) / 100;
        return new Counts(hearts, comments);
    }
}
