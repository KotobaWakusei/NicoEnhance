package io.github.nicoenhance;

import android.content.res.Resources;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class TranslationRepository {
    private static final String TAG = "NicoEnhance";
    private static final String TARGET_PACKAGE = ModuleConstants.TARGET_PACKAGE;
    private static final String STRING_TYPE = "string";
    private static final String PLURALS_TYPE = "plurals";
    private static final String ARRAY_TYPE = "array";
    private static final String STRING_ARRAY_TYPE = "string-array";

    private static final String STRINGS_PATH = "assets/translations/zh-CN/strings.properties";
    private static final String EXACT_PATH = "assets/translations/zh-CN/exact.properties";

    private final StringTranslations strings;
    private final StringTranslations exact;

    private static final Map<Integer, String> stringCache = new ConcurrentHashMap<>();
    private static final Map<Integer, String> pluralCache = new ConcurrentHashMap<>();
    private static final Map<Integer, String> arrayPrefixCache = new ConcurrentHashMap<>();
    private static final Map<String, String> exactCache = new ConcurrentHashMap<>();

    private static final int EXACT_CACHE_LIMIT = 2048;

    /**
     * Strings longer than this are translated but never memoised: WebView documents passed to
     * {@code translateText} can be hundreds of KB and would evict the whole cache on every load.
     */
    private static final int CACHEABLE_TEXT_MAX = 256;

    /**
     * Insert into the exact-text cache; when it passes {@link #EXACT_CACHE_LIMIT} entries the
     * whole cache is cleared so long-lived UIs (comment streams, dynamic lists) cannot grow
     * memory without bound.
     */
    private static void putBounded(Map<String, String> cache, String key, String value) {
        if (cache.size() >= EXACT_CACHE_LIMIT) cache.clear();
        cache.put(key, value);
    }

    public TranslationRepository(StringTranslations strings, StringTranslations exact) {
        this.strings = strings;
        this.exact = exact;
    }

    public static TranslationRepository fromModuleApk(String apkPath) {
        Log.i(TAG, "Loading translations from: " + apkPath);
        try (ZipFile zip = new ZipFile(apkPath)) {
            StringTranslations s = loadAsset(zip, STRINGS_PATH);
            StringTranslations e = loadAsset(zip, EXACT_PATH);
            Log.i(TAG, "Loaded: " + s.size() + " strings, " + e.size() + " exact");
            return new TranslationRepository(s, e);
        } catch (IOException ex) {
            Log.e(TAG, "Failed to load translations", ex);
            return new TranslationRepository(
                StringTranslations.empty(), StringTranslations.empty());
        }
    }

    private static StringTranslations loadAsset(ZipFile zip, String path) throws IOException {
        ZipEntry entry = zip.getEntry(path);
        if (entry == null) {
            Log.w(TAG, "Asset not found: " + path);
            return StringTranslations.empty();
        }
        try (InputStream in = zip.getInputStream(entry);
             InputStreamReader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            return StringTranslations.load(r);
        }
    }

    public String findString(Resources res, int id) {
        // Values are never null (a miss is stored as ""), so a null get() means "not cached".
        // The old get()+containsKey() pair paid two map lookups on every uncached id.
        String cached = stringCache.get(id);
        if (cached != null) return cached.isEmpty() ? null : cached;
        String result = lookupString(res, id);
        stringCache.put(id, result == null ? "" : result);
        return result;
    }

    private String lookupString(Resources res, int id) {
        try {
            if (!TARGET_PACKAGE.equals(res.getResourcePackageName(id))) return null;
            String type = res.getResourceTypeName(id);
            if (!STRING_TYPE.equals(type)) return null;
            return strings.resolve(res.getResourceEntryName(id));
        } catch (Throwable t) {
            Log.w(TAG, "findString error", t);
            return null;
        }
    }

    public String findQuantityString(Resources res, int id) {
        String cached = pluralCache.get(id);
        if (cached != null) return cached.isEmpty() ? null : cached;
        String result;
        try {
            if (!TARGET_PACKAGE.equals(res.getResourcePackageName(id))) result = null;
            else {
                String type = res.getResourceTypeName(id);
                result = PLURALS_TYPE.equals(type)
                        ? strings.resolve("plurals." + res.getResourceEntryName(id))
                        : null;
            }
        } catch (Throwable t) {
            Log.w(TAG, "findQuantityString error", t);
            result = null;
        }
        pluralCache.put(id, result == null ? "" : result);
        return result;
    }

    public String findArrayItem(Resources res, int id, int index) {
        // Arrays are translated item by item, so resolve the id -> "array.<name>." prefix once
        // instead of asking Resources for package/type/entry name on every element.
        String prefix = arrayPrefixCache.get(id);
        if (prefix == null) {
            prefix = lookupArrayPrefix(res, id);
            arrayPrefixCache.put(id, prefix);
        }
        return prefix.isEmpty() ? null : strings.resolve(prefix + index);
    }

    private String lookupArrayPrefix(Resources res, int id) {
        try {
            if (!TARGET_PACKAGE.equals(res.getResourcePackageName(id))) return "";
            String type = res.getResourceTypeName(id);
            if (!ARRAY_TYPE.equals(type) && !STRING_ARRAY_TYPE.equals(type)) return "";
            return "array." + res.getResourceEntryName(id) + ".";
        } catch (Throwable t) {
            Log.w(TAG, "findArrayItem error", t);
            return "";
        }
    }

    public String findExactText(CharSequence source) {
        if (source == null) return null;
        String text = source.toString();
        boolean cacheable = text.length() <= CACHEABLE_TEXT_MAX;
        // Cache first: both hits and misses are memoised (misses as ""), so repeated UI text
        // skips the dictionary and whitespace-normalised lookups entirely.
        if (cacheable) {
            String cached = exactCache.get(text);
            if (cached != null) return cached.isEmpty() ? null : cached;
        }
        // Whole-string translations only. Word/phrase substitution was removed because it
        // rewrote arbitrary text (user comments, titles, descriptions) into mixed
        // Japanese/Chinese soup; anything without an exact full-string entry is left as-is.
        String hit = null;
        // Fast reject for large payloads (WebView HTML, long descriptions): if even collapsing
        // every whitespace char cannot shrink the text down to the longest dictionary key,
        // skip hashing/allocating through the dictionary maps entirely.
        if (text.length() <= exact.maxKeyLength()
                || canShrinkTo(text, exact.maxKeyLength())) {
            hit = exact.resolve(text);
            // Multi-line resources differ only in whitespace between app and dictionary; retry
            // with a whitespace-collapsed lookup. Empty values resolve to null so a miss never
            // blanks the view.
            if (hit == null) hit = exact.resolveNormalized(text);
        }
        if (cacheable) putBounded(exactCache, text, hit == null ? "" : hit);
        return hit;
    }

    /**
     * True when collapsing whitespace could shrink {@code text} to at most {@code maxLength}
     * chars. Collapsing removes at most one char per whitespace character, so this only scans
     * until enough whitespace has been seen; it never allocates.
     */
    private static boolean canShrinkTo(String text, int maxLength) {
        int needed = text.length() - maxLength;
        if (needed <= 0) return true;
        int whitespace = 0;
        for (int i = 0, n = text.length(); i < n && whitespace < needed; i++) {
            if (StringTranslations.isCollapsibleWhitespace(text.charAt(i))) whitespace++;
        }
        return whitespace >= needed;
    }

    public String translateText(String source) {
        // Identical semantics to findExactText, but reusing it also gives the many short strings
        // from Compose / preferences / arrays the same bounded memoisation.
        return findExactText(source);
    }

    public String format(String template, Object[] args) {
        return strings.format(template, args);
    }
}
