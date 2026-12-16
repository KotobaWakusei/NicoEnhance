package io.github.nicoenhance;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.SystemClock;

import static io.github.nicoenhance.ModuleConstants.CONFIG_URI;
import static io.github.nicoenhance.ModuleConstants.KEY_OK;
import static io.github.nicoenhance.ModuleConstants.METHOD_GET_CONFIG;
import static io.github.nicoenhance.ModuleConstants.METHOD_SAVE_CONFIG;

/**
 * Snapshot of the module's feature toggles as seen by the injected niconico process.
 *
 * <p>The authoritative store is {@link ConfigProvider} (read through
 * {@code ContentResolver.call}); SharedPreferences is only the local fallback plus the carrier
 * for the one-shot legacy migration path. Fields are {@code volatile} because the UI dialog
 * writes them while resource/ad hooks read them from other threads.</p>
 */
final class ModuleConfig {

    /** Minimum interval between provider reads on hot paths (ad hooks, view tree). */
    private static final long REFRESH_THROTTLE_MS = 500L;

    private volatile boolean loaded;
    private volatile long lastRefreshElapsed;
    private volatile boolean translationEnabled = ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_TRANSLATION_ENABLED];
    private volatile boolean runtimeTextTranslationEnabled = ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_RUNTIME_TEXT_TRANSLATION_ENABLED];
    private volatile boolean webViewTranslationEnabled = ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_WEBVIEW_TRANSLATION_ENABLED];
    private volatile boolean adRemovalEnabled = ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_AD_REMOVAL_ENABLED];
    private volatile boolean debugLogEnabled = ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_DEBUG_LOG_ENABLED];
    private volatile boolean premiumUnlockEnabled = ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_PREMIUM_UNLOCK_ENABLED];

    void refresh(Context context) {
        Bundle remote = callProvider(context, METHOD_GET_CONFIG, null);
        SharedPreferences prefs = getPreferences(context);
        if (remote != null
                && !remote.getBoolean(ModuleConstants.KEY_CONFIG_INITIALIZED, false)
                && hasLegacyConfig(prefs)) {
            Bundle legacy = new Bundle();
            legacy.putBoolean(ModuleConstants.KEY_TRANSLATION_ENABLED,
                    prefs.getBoolean(ModuleConstants.KEY_TRANSLATION_ENABLED, ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_TRANSLATION_ENABLED]));
            legacy.putBoolean(ModuleConstants.KEY_RUNTIME_TEXT_TRANSLATION_ENABLED,
                    prefs.getBoolean(ModuleConstants.KEY_RUNTIME_TEXT_TRANSLATION_ENABLED, ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_RUNTIME_TEXT_TRANSLATION_ENABLED]));
            legacy.putBoolean(ModuleConstants.KEY_WEBVIEW_TRANSLATION_ENABLED,
                    prefs.getBoolean(ModuleConstants.KEY_WEBVIEW_TRANSLATION_ENABLED, ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_WEBVIEW_TRANSLATION_ENABLED]));
            legacy.putBoolean(ModuleConstants.KEY_AD_REMOVAL_ENABLED,
                    prefs.getBoolean(ModuleConstants.KEY_AD_REMOVAL_ENABLED, ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_AD_REMOVAL_ENABLED]));
            legacy.putBoolean(ModuleConstants.KEY_DEBUG_LOG_ENABLED,
                    prefs.getBoolean(ModuleConstants.KEY_DEBUG_LOG_ENABLED, ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_DEBUG_LOG_ENABLED]));
            legacy.putBoolean(ModuleConstants.KEY_PREMIUM_UNLOCK_ENABLED,
                    prefs.getBoolean(ModuleConstants.KEY_PREMIUM_UNLOCK_ENABLED, ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_PREMIUM_UNLOCK_ENABLED]));
            Bundle migrated = callProvider(context, METHOD_SAVE_CONFIG, legacy);
            if (migrated != null && migrated.getBoolean(KEY_OK, false)) {
                remote = callProvider(context, METHOD_GET_CONFIG, null);
            }
        }
        if (remote != null) {
            applyFromBundle(remote);
            markRefreshed();
            return;
        }
        if (prefs == null) return;
        translationEnabled = prefs.getBoolean(ModuleConstants.KEY_TRANSLATION_ENABLED, ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_TRANSLATION_ENABLED]);
        runtimeTextTranslationEnabled = prefs.getBoolean(ModuleConstants.KEY_RUNTIME_TEXT_TRANSLATION_ENABLED, ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_RUNTIME_TEXT_TRANSLATION_ENABLED]);
        webViewTranslationEnabled = prefs.getBoolean(ModuleConstants.KEY_WEBVIEW_TRANSLATION_ENABLED, ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_WEBVIEW_TRANSLATION_ENABLED]);
        adRemovalEnabled = prefs.getBoolean(ModuleConstants.KEY_AD_REMOVAL_ENABLED, ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_AD_REMOVAL_ENABLED]);
        debugLogEnabled = prefs.getBoolean(ModuleConstants.KEY_DEBUG_LOG_ENABLED, ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_DEBUG_LOG_ENABLED]);
        premiumUnlockEnabled = prefs.getBoolean(ModuleConstants.KEY_PREMIUM_UNLOCK_ENABLED, ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_PREMIUM_UNLOCK_ENABLED]);
        markRefreshed();
    }

    private void applyFromBundle(Bundle remote) {
        translationEnabled = remote.getBoolean(ModuleConstants.KEY_TRANSLATION_ENABLED, ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_TRANSLATION_ENABLED]);
        runtimeTextTranslationEnabled = remote.getBoolean(ModuleConstants.KEY_RUNTIME_TEXT_TRANSLATION_ENABLED, ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_RUNTIME_TEXT_TRANSLATION_ENABLED]);
        webViewTranslationEnabled = remote.getBoolean(ModuleConstants.KEY_WEBVIEW_TRANSLATION_ENABLED, ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_WEBVIEW_TRANSLATION_ENABLED]);
        adRemovalEnabled = remote.getBoolean(ModuleConstants.KEY_AD_REMOVAL_ENABLED, ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_AD_REMOVAL_ENABLED]);
        debugLogEnabled = remote.getBoolean(ModuleConstants.KEY_DEBUG_LOG_ENABLED, ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_DEBUG_LOG_ENABLED]);
        premiumUnlockEnabled = remote.getBoolean(ModuleConstants.KEY_PREMIUM_UNLOCK_ENABLED, ModuleConstants.CONFIG_DEFAULTS[ModuleConstants.IDX_PREMIUM_UNLOCK_ENABLED]);
    }

    private void markRefreshed() {
        lastRefreshElapsed = SystemClock.elapsedRealtime();
        loaded = true;
    }

    private boolean hasLegacyConfig(SharedPreferences prefs) {
        if (prefs == null) return false;
        for (String key : ModuleConstants.CONFIG_KEYS) {
            if (prefs.contains(key)) return true;
        }
        return false;
    }

    private Bundle callProvider(Context context, String method, Bundle extras) {
        if (context == null) return null;
        try {
            ContentResolver resolver = context.getContentResolver();
            return resolver.call(CONFIG_URI, method, null, extras);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Throttled variant of {@link #refresh(Context)} for hot paths that would otherwise hit the
     * provider on every call (e.g. ad-view hooks fire many times per second). A user toggling an
     * option still takes effect within {@link #REFRESH_THROTTLE_MS}.
     */
    void refreshThrottled(Context context) {
        if (loaded && SystemClock.elapsedRealtime() - lastRefreshElapsed < REFRESH_THROTTLE_MS) {
            return;
        }
        refresh(context);
    }

    void save(
            Context context,
            boolean translationEnabled,
            boolean runtimeTextTranslationEnabled,
            boolean webViewTranslationEnabled,
            boolean adRemovalEnabled,
            boolean debugLogEnabled,
            boolean premiumUnlockEnabled
    ) {
        Bundle values = new Bundle();
        values.putBoolean(ModuleConstants.KEY_TRANSLATION_ENABLED, translationEnabled);
        values.putBoolean(ModuleConstants.KEY_RUNTIME_TEXT_TRANSLATION_ENABLED, runtimeTextTranslationEnabled);
        values.putBoolean(ModuleConstants.KEY_WEBVIEW_TRANSLATION_ENABLED, webViewTranslationEnabled);
        values.putBoolean(ModuleConstants.KEY_AD_REMOVAL_ENABLED, adRemovalEnabled);
        values.putBoolean(ModuleConstants.KEY_DEBUG_LOG_ENABLED, debugLogEnabled);
        values.putBoolean(ModuleConstants.KEY_PREMIUM_UNLOCK_ENABLED, premiumUnlockEnabled);
        Bundle result = callProvider(context, METHOD_SAVE_CONFIG, values);
        if (result == null || !result.getBoolean(KEY_OK, false)) {
            SharedPreferences prefs = getPreferences(context);
            if (prefs != null) {
                prefs.edit()
                        .putBoolean(ModuleConstants.KEY_TRANSLATION_ENABLED, translationEnabled)
                        .putBoolean(ModuleConstants.KEY_RUNTIME_TEXT_TRANSLATION_ENABLED, runtimeTextTranslationEnabled)
                        .putBoolean(ModuleConstants.KEY_WEBVIEW_TRANSLATION_ENABLED, webViewTranslationEnabled)
                        .putBoolean(ModuleConstants.KEY_AD_REMOVAL_ENABLED, adRemovalEnabled)
                        .putBoolean(ModuleConstants.KEY_DEBUG_LOG_ENABLED, debugLogEnabled)
                        .putBoolean(ModuleConstants.KEY_PREMIUM_UNLOCK_ENABLED, premiumUnlockEnabled)
                        .apply();
            }
        }
        this.translationEnabled = translationEnabled;
        this.runtimeTextTranslationEnabled = runtimeTextTranslationEnabled;
        this.webViewTranslationEnabled = webViewTranslationEnabled;
        this.adRemovalEnabled = adRemovalEnabled;
        this.debugLogEnabled = debugLogEnabled;
        this.premiumUnlockEnabled = premiumUnlockEnabled;
        lastRefreshElapsed = SystemClock.elapsedRealtime();
        loaded = true;
    }

    boolean isTranslationEnabled() { return translationEnabled; }
    boolean isRuntimeTextTranslationEnabled() { return translationEnabled && runtimeTextTranslationEnabled; }
    boolean isRuntimeTextTranslationSwitchEnabled() { return runtimeTextTranslationEnabled; }
    boolean isWebViewTranslationEnabled() { return translationEnabled && webViewTranslationEnabled; }
    boolean isWebViewTranslationSwitchEnabled() { return webViewTranslationEnabled; }
    boolean isAdRemovalEnabled() { return adRemovalEnabled; }
    boolean isDebugLogEnabled() { return debugLogEnabled; }
    boolean isPremiumUnlockEnabled() { return premiumUnlockEnabled; }
    boolean isLoaded() { return loaded; }

    private SharedPreferences getPreferences(Context context) {
        if (context == null) return null;
        Context appContext = context.getApplicationContext();
        Context owner = appContext != null ? appContext : context;
        return owner.getSharedPreferences(ModuleConstants.PREFS_NAME, Context.MODE_PRIVATE);
    }
}
