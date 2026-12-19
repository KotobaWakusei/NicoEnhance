package io.github.nicoenhance;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/**
 * Validates the bundled translation dictionaries on the JVM (no device needed).
 */
public class TranslationAssetsTest {

    private static final String[] ASSETS = {"strings.properties", "exact.properties"};

    @Test
    public void assets_loadAndAreNonEmpty() throws Exception {
        for (String asset : ASSETS) {
            Properties p = load(asset);
            assertFalse(asset + " should not be empty", p.isEmpty());
        }
    }

    @Test
    public void exactValuesDoNotContainKana() throws Exception {
        Properties p = load("exact.properties");
        for (String key : p.stringPropertyNames()) {
            String value = p.getProperty(key);
            assertFalse("exact value contains kana for key: " + key, containsKana(value));
        }
    }

    @Test
    public void stringValuesDoNotReferenceDanglingKeys() throws Exception {
        Properties strings = load("strings.properties");
        for (String key : strings.stringPropertyNames()) {
            String value = strings.getProperty(key);
            String target = referencedKey(value);
            if (target == null) continue;
            assertTrue("dangling @string reference " + target + " in key " + key,
                    strings.containsKey(target) || load("exact.properties").containsKey(target));
        }
    }

    @Test
    public void stringValuesDoNotResolveToSelfOrEmpty() throws Exception {
        Properties strings = load("strings.properties");
        for (String key : strings.stringPropertyNames()) {
            String value = strings.getProperty(key);
            if (value == null || value.isEmpty()) continue;
            String resolved = resolve(strings, value, 0);
            assertFalse("reference chain too deep or dangling for key: " + key, resolved != null && resolved.isEmpty());
            assertEquals("key " + key + " resolves to itself", false, key.equals(resolved));
        }
    }

    private static String referencedKey(String value) {
        if (value == null || !value.startsWith("@string/")) return null;
        return value.substring(8);
    }

    private static String resolve(Properties strings, String value, int depth) {
        if (value == null || depth > 8) return "";
        if (!value.startsWith("@string/")) return value;
        String next = strings.getProperty(value.substring(8));
        if (next == null) return "";
        return resolve(strings, next, depth + 1);
    }

    private static Properties load(String asset) throws Exception {
        Properties p = new Properties();
        Path path = assetPath(asset);
        try (InputStreamReader reader = new InputStreamReader(
                Files.newInputStream(path), StandardCharsets.UTF_8)) {
            p.load(reader);
        }
        return p;
    }

    private static Path assetPath(String asset) {
        Path moduleRelative = Paths.get("src/main/assets/translations/zh-CN", asset);
        if (Files.exists(moduleRelative)) return moduleRelative;
        return Paths.get("app/src/main/assets/translations/zh-CN", asset);
    }

    private static boolean containsKana(String value) {
        if (value == null) return false;
        for (int i = 0; i < value.length(); ) {
            int cp = value.codePointAt(i);
            if ((cp >= 0x3040 && cp <= 0x309f)
                    || (cp >= 0x30a0 && cp <= 0x30ff && cp != 0x30fb && cp != 0x30fc)
                    || (cp >= 0x31f0 && cp <= 0x31ff)) {
                return true;
            }
            i += Character.charCount(cp);
        }
        return false;
    }
}
