package io.github.nicoenhance.hooks;

import android.app.Activity;
import android.content.Context;
import android.content.res.Resources;
import android.text.SpannableString;
import android.text.Spanned;

import java.lang.reflect.Executable;

import io.github.libxposed.api.XposedInterface;
import io.github.nicoenhance.TranslationRepository;

/**
 * The shared context handed to every hook family.
 *
 * <p>Why an interface instead of a static holder: an Xposed module is loaded into the host
 * process, and cross-class {@code static} mutable state there is a classic source of
 * initialisation-order bugs — a hook family may be constructed before the framework has
 * finished wiring the module. Injecting the context explicitly keeps ownership of the shared
 * state obvious: {@code NicoEnhance} owns it, the hook families only borrow it.</p>
 *
 * <p>{@link #hook(Executable)} and the two {@code log} overloads are satisfied by the
 * {@code public final} methods inherited from libxposed's {@code XposedInterfaceWrapper}, so
 * the entry point does not have to forward them — the wrapper stays the single implementation
 * of the hook wrapper, exactly as before the split.</p>
 *
 * <p>The configuration facade exists because {@code ModuleConfig} is package-private to
 * {@code io.github.nicoenhance} and therefore not reachable from this sub-package. The entry
 * point implements the facade and owns the single {@code ModuleConfig} instance.</p>
 *
 * <p>The translation helpers are {@code default} methods on purpose: they are thin,
 * side-effect-free wrappers over {@link #repository()} plus the runtime-text switch, and every
 * hook family needs the exact same semantics. Keeping them here guarantees that the
 * "is the translation enabled" decision can never drift between families.</p>
 */
public interface HookContext {

    /** Log tag shared by the module entry point and every hook family. */
    String TAG = "NicoEnhance";

    /** A single hook-installation step that may fail independently of the others. */
    interface HookTask {
        void install() throws Throwable;
    }

    /**
     * App hook groups report whether at least one compatible hook was actually installed, so
     * an unavailable group stays retryable instead of being recorded as done.
     */
    interface AppHookTask {
        boolean install() throws Throwable;
    }

    // ── hooking / logging ───────────────────────────────────────────────────

    XposedInterface.HookBuilder hook(Executable executable);

    void log(int level, String tag, String message);

    void log(int level, String tag, String message, Throwable throwable);

    // ── configuration facade ────────────────────────────────────────────────

    void refreshConfig(Context context);

    void refreshConfigThrottled(Context context);

    void ensureConfigLoaded();

    void debugLog(String message, Throwable throwable);

    boolean isTranslationEnabled();

    boolean isRuntimeTextTranslationEnabled();

    boolean isRuntimeTextTranslationSwitchEnabled();

    boolean isWebViewTranslationEnabled();

    boolean isWebViewTranslationSwitchEnabled();

    boolean isAdRemovalEnabled();

    boolean isPremiumUnlockEnabled();

    boolean isDebugLogEnabled();

    void saveConfig(Context context,
                    boolean translationEnabled,
                    boolean runtimeTextTranslationEnabled,
                    boolean webViewTranslationEnabled,
                    boolean adRemovalEnabled,
                    boolean debugLogEnabled,
                    boolean premiumUnlockEnabled);

    // ── translation data source ─────────────────────────────────────────────

    TranslationRepository repository();

    // ── host state ──────────────────────────────────────────────────────────

    Activity currentActivity();

    /**
     * Called from the {@code Activity.onResume} hook right after the original method ran.
     *
     * <p>Owns the entry-level bookkeeping that used to live inline in the Activity hook:
     * tracking the current Activity, refreshing the configuration, reporting the injection to
     * the module UI, starting the heartbeat loop, and retrying the app hooks once the
     * classpath is complete.</p>
     */
    void onActivityResumed(Activity activity);

    // ── translation helpers ─────────────────────────────────────────────────

    /**
     * The runtime-text switch decides whether text is translated at all. Both the master
     * translation switch and the runtime-text switch have to be on.
     */
    default boolean shouldTranslateRuntimeText() {
        ensureConfigLoaded();
        return isRuntimeTextTranslationEnabled();
    }

    /**
     * The WebView switch. Unlike the runtime-text switch this is a pure master+feature check
     * with no "is it loaded yet" precondition beyond the config snapshot itself.
     */
    default boolean shouldTranslateWebContent() {
        ensureConfigLoaded();
        return isWebViewTranslationEnabled();
    }

    default String findString(Resources res, int id) {
        if (!shouldTranslateRuntimeText()) return null;
        return repository().findString(res, id);
    }

    default String findQuantityString(Resources res, int id) {
        if (!shouldTranslateRuntimeText()) return null;
        return repository().findQuantityString(res, id);
    }

    default String findArrayItem(Resources res, int id, int index) {
        if (!shouldTranslateRuntimeText()) return null;
        return repository().findArrayItem(res, id, index);
    }

    default String findExactText(CharSequence source) {
        if (!shouldTranslateRuntimeText()) return null;
        return repository().findExactText(source);
    }

    /**
     * Translate a {@link CharSequence} while preserving any spans (links, colours, styles) it
     * carries. A plain {@code String} replacement would silently strip them, so when the source
     * is {@link Spanned} the translated text is wrapped in a {@link SpannableString} and the
     * original spans are re-applied (clamped to the translated length).
     *
     * @return the translated CharSequence, or {@code null} when there is nothing to translate
     */
    default CharSequence translateSpanSafe(CharSequence source) {
        String translated = findExactText(source);
        if (translated == null) return null;
        if (!(source instanceof Spanned)) return translated;
        Spanned spanned = (Spanned) source;
        Object[] spans = spanned.getSpans(0, source.length(), Object.class);
        if (spans.length == 0) return translated;
        SpannableString out = new SpannableString(translated);
        for (Object span : spans) {
            int start = spanned.getSpanStart(span);
            int end = spanned.getSpanEnd(span);
            if (start < 0 || start > out.length()) continue;
            out.setSpan(span, start, Math.min(end, out.length()), spanned.getSpanFlags(span));
        }
        return out;
    }

    default String translateText(CharSequence source) {
        if (source == null || !shouldTranslateRuntimeText()) return null;
        return repository().translateText(source.toString());
    }

    default String translateText(String source) {
        if (source == null || !shouldTranslateRuntimeText()) return null;
        return repository().translateText(source);
    }

    default String[] translateStringArray(Resources res, int id, String[] orig) {
        if (orig == null || !shouldTranslateRuntimeText()) return orig;
        TranslationRepository repo = repository();
        String[] r = null;
        for (int i = 0; i < orig.length; i++) {
            String source = orig[i];
            String item = repo.findArrayItem(res, id, i);
            if (item == null && source != null) item = repo.findExactText(source);
            if (item != null) {
                if (r == null) r = orig.clone();
                r[i] = item;
            }
        }
        return r == null ? orig : r;
    }

    default CharSequence[] translateCharArray(Resources res, int id, CharSequence[] orig) {
        if (orig == null || !shouldTranslateRuntimeText()) return orig;
        TranslationRepository repo = repository();
        CharSequence[] r = null;
        for (int i = 0; i < orig.length; i++) {
            CharSequence source = orig[i];
            if (source == null) continue;
            String item = repo.findArrayItem(res, id, i);
            if (item == null) item = repo.findExactText(source);
            if (item != null) {
                if (r == null) r = orig.clone();
                r[i] = item;
            }
        }
        return r == null ? orig : r;
    }

    default CharSequence[] translateTextArray(CharSequence[] original) {
        if (original == null || !shouldTranslateRuntimeText()) return original;
        TranslationRepository repo = repository();
        CharSequence[] translated = null;
        for (int i = 0; i < original.length; i++) {
            CharSequence source = original[i];
            if (source == null) continue;
            String item = repo.findExactText(source);
            if (item != null) {
                if (translated == null) translated = original.clone();
                translated[i] = item;
            }
        }
        return translated == null ? original : translated;
    }

    default String translateResult(String result) {
        String t = translateText(result);
        return t != null ? t : result;
    }
}
