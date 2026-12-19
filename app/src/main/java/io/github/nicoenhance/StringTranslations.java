package io.github.nicoenhance;

import java.io.IOException;
import java.io.Reader;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Whole-string dictionary: resource-name → translation (for {@code strings.properties}) or
 * source text → translation (for {@code exact.properties}).
 *
 * <p>Lookups are exact, with a whitespace-normalised retry for multi-line resources. There is
 * deliberately no substring/phrase substitution: replacing individual words rewrote arbitrary
 * text (user comments, video titles, descriptions) into mixed Japanese/Chinese output. Anything
 * without an exact full-string entry is left untouched.</p>
 */
public class StringTranslations {

    private static final Locale LOCALE = Locale.SIMPLIFIED_CHINESE;

    /**
     * Immutable snapshot of the dictionary. {@link Properties} extends the synchronised
     * {@link java.util.Hashtable}, so every {@code getProperty} takes a monitor; on Compose
     * hot paths that is pure contention. A plain map read is lock-free.
     */
    private final Map<String, String> entries;

    /** Length of the longest raw dictionary key; no exact match is possible above it. */
    private final int maxKeyLength;

    /**
     * Dictionary keys with runs of ASCII whitespace collapsed to a single space. Built lazily on
     * first {@link #getNormalized} call.
     *
     * <p>Needed because Android resources and the extracted dictionary disagree on multi-line
     * whitespace: aapt stores {@code "…。\n時間…"} while the dictionary was captured with the
     * source indentation ({@code "…。\n      時間…"}). An exact lookup misses; the normalised
     * lookup matches.
     */
    private volatile Map<String, String> normalizedEntries;

    public StringTranslations(Properties props) {
        // One pass over the entry set instead of stringPropertyNames() + getProperty():
        // the latter allocates an intermediate Set and locks the Hashtable twice per key.
        Map<String, String> copy = new HashMap<>(Math.max(16, (int) (props.size() / 0.75f) + 1));
        int longest = 0;
        for (Map.Entry<Object, Object> e : props.entrySet()) {
            if (e.getKey() instanceof String && e.getValue() instanceof String) {
                String key = (String) e.getKey();
                copy.put(key, (String) e.getValue());
                if (key.length() > longest) longest = key.length();
            }
        }
        this.entries = Collections.unmodifiableMap(copy);
        this.maxKeyLength = longest;
    }

    public static StringTranslations empty() {
        return new StringTranslations(new Properties());
    }

    public static StringTranslations load(Reader reader) throws IOException {
        Properties p = new Properties();
        p.load(reader);
        return new StringTranslations(p);
    }

    public int size() {
        return entries.size();
    }

    /** Length of the longest dictionary key; longer texts cannot match any entry. */
    public int maxKeyLength() {
        return maxKeyLength;
    }

    public String get(String key) {
        return entries.get(key);
    }

    /**
     * Whitespace-insensitive lookup: matches {@code key} against dictionary entries after
     * collapsing runs of ASCII whitespace. Recovers multi-line resources whose indentation
     * differs between the app and the dictionary. Returns {@code null} when nothing matches.
     */
    public String getNormalized(String key) {
        if (key == null) return null;
        Map<String, String> map = normalizedEntries;
        if (map == null) {
            synchronized (this) {
                if (normalizedEntries == null) {
                    Map<String, String> built = new HashMap<>(
                            Math.max(16, (int) (entries.size() / 0.75f) + 1));
                    for (Map.Entry<String, String> e : entries.entrySet()) {
                        built.put(collapseWhitespace(e.getKey()), e.getValue());
                    }
                    normalizedEntries = Collections.unmodifiableMap(built);
                }
                map = normalizedEntries;
            }
        }
        return map.get(collapseWhitespace(key));
    }

    static boolean isCollapsibleWhitespace(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\f';
    }

    private static String collapseWhitespace(String s) {
        final int n = s.length();
        // Fast path: the vast majority of UI strings are already normalised. Scanning first
        // and returning the same instance avoids allocating a StringBuilder + String on every
        // dictionary miss (findExactText calls this on its hot path).
        boolean normalised = true;
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (!isCollapsibleWhitespace(c)) continue;
            if (c != ' ' || i == 0 || i == n - 1
                    || isCollapsibleWhitespace(s.charAt(i - 1))
                    || isCollapsibleWhitespace(s.charAt(i + 1))) {
                normalised = false;
                break;
            }
        }
        if (normalised) return s;

        StringBuilder sb = new StringBuilder(n);
        boolean pendingSpace = false;
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (isCollapsibleWhitespace(c)) {
                pendingSpace = true;
                continue;
            }
            if (pendingSpace && sb.length() > 0) sb.append(' ');
            pendingSpace = false;
            sb.append(c);
        }
        return sb.toString();
    }

    /**
     * Resolve a dictionary value, following {@code @string/name} references recursively
     * (a pattern copied verbatim from the extracted resource that must be expanded to the
     * referenced entry's own translation). Returns {@code null} when the key or any
     * reference target is missing, so callers fall back to the original text.
     */
    public String resolve(String key) {
        return resolve(key, 8);
    }

    /**
     * Whitespace-normalised variant of {@link #resolve(String)}: used as a fallback for
     * multi-line resources whose indentation differs between the app and the dictionary.
     */
    public String resolveNormalized(String key) {
        if (key == null) return null;
        return resolveValue(getNormalized(key), 8);
    }

    private String resolve(String key, int depth) {
        if (key == null || depth <= 0) return null;
        return resolveValue(entries.get(key), depth);
    }

    private String resolveValue(String value, int depth) {
        if (value == null || value.isEmpty() || depth <= 0) return null;
        if (value.startsWith("@string/")) return resolve(value.substring(8), depth - 1);
        return value;
    }

    public String format(String template, Object[] args) {
        if (args == null || args.length == 0) return template;
        try {
            return String.format(LOCALE, template, args);
        } catch (IllegalArgumentException e) {
            return template;
        }
    }

}
