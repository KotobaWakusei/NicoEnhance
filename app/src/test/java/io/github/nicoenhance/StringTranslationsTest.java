package io.github.nicoenhance;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.StringReader;

public class StringTranslationsTest {

    private static StringTranslations load(String content) throws Exception {
        return StringTranslations.load(new StringReader(content));
    }

    @Test
    public void load_readsKeysAndValues() throws Exception {
        StringTranslations t = load("app_name=niconico 动画\nplain=纯文本\n");

        assertEquals("niconico 动画", t.get("app_name"));
        assertEquals("纯文本", t.get("plain"));
        assertNull(t.get("missing"));
    }

    @Test
    public void resolve_followsStringReferences() throws Exception {
        StringTranslations t = load("a=@string/b\nb=@string/c\nc=最终译文\n");

        assertEquals("最终译文", t.resolve("a"));
    }

    @Test
    public void resolve_returnsNullForMissingOrEmpty() throws Exception {
        StringTranslations t = load("empty=\nloop=@string/loop\n");

        assertNull(t.resolve("missing"));
        assertNull(t.resolve("empty"));
        assertNull(t.resolve("loop"));
    }

    @Test
    public void getNormalized_matchesMultilineWhitespaceDifferences() throws Exception {
        StringTranslations t = load("第一行\\n世界=译文\n");

        assertEquals("译文", t.getNormalized("第一行\n      世界"));
        assertEquals("译文", t.getNormalized("  第一行   世界  "));
    }

    @Test
    public void resolveNormalized_resolvesReferencesAfterNormalisation() throws Exception {
        StringTranslations t = load("key\\nline=@string/target\ntarget=译文\n");

        assertEquals("译文", t.resolveNormalized("key line"));
    }

    @Test
    public void getNormalized_leavesOrdinaryKeysAlone() throws Exception {
        StringTranslations t = load("普通=译文\n");

        assertEquals("译文", t.getNormalized("普通"));
        assertNull(t.getNormalized("不存在"));
    }

    @Test
    public void format_appliesArgumentsAndFallsBackOnBadTemplate() throws Exception {
        StringTranslations t = load("message=连接到 %1$s\n");

        assertEquals("连接到 电视", t.format(t.get("message"), new Object[]{"电视"}));
        assertEquals(t.get("message"), t.format(t.get("message"), new Object[]{}));
        assertEquals("%1$s 坏了 %2$s", t.format("%1$s 坏了 %2$s", new Object[]{"只有一个"}));
    }

    @Test
    public void maxKeyLength_tracksLongestKey() throws Exception {
        StringTranslations t = load("a=1\nlongest_key_here=2\n");

        assertEquals("longest_key_here".length(), t.maxKeyLength());
        assertTrue(t.maxKeyLength() >= "a".length());
    }
}
