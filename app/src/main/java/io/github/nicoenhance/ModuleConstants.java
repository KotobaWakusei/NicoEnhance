package io.github.nicoenhance;

import android.net.Uri;

/**
 * Single source of truth for module-wide string constants shared between the injected Xposed
 * module, the module UI (MainActivity), and the config ContentProvider. Consolidating them here
 * stops the authority / prefs name / config keys / package names from drifting apart across
 * files — previously a rename had to be repeated in three or four places and missing one would
 * silently break the module<->UI config bridge.
 *
 * <p>All fields are package-private: these are an implementation detail of this module, not a
 * public API surface.</p>
 */
final class ModuleConstants {

    private ModuleConstants() {
        // utility class, not meant to be instantiated
    }

    /** niconico package that this module injects into. */
    static final String TARGET_PACKAGE = "jp.nicovideo.android";

    /** ContentProvider authority pair wire-mounting the injected module to the module UI. */
    static final String CONFIG_AUTHORITY = "io.github.kotobawakusei.nicoenhance.config";
    static final Uri CONFIG_URI = Uri.parse("content://" + CONFIG_AUTHORITY);

    /** SharedPreferences file backing the module config. */
    static final String PREFS_NAME = "nicoenhance_config";

    /** Marker the provider sets once the config file has been created from a save. */
    static final String KEY_CONFIG_INITIALIZED = "config_initialized";

    /**
     * Epoch millis recorded by the target process via {@code markActive} after it injects.
     *
     * @deprecated superseded by {@link #KEY_LAST_HEARTBEAT_TS}; kept only so an upgraded module
     * can still read the legacy marker and seed the first heartbeat from it.
     */
    @Deprecated
    static final String KEY_LAST_TARGET_HOOK_TS = "last_target_hook_ts";

    /** Epoch millis of the most recent heartbeat sent by the target process. */
    static final String KEY_LAST_HEARTBEAT_TS = "last_heartbeat_ts";

    /** Epoch millis of the very first heartbeat sent by the target process. */
    static final String KEY_FIRST_HEARTBEAT_TS = "first_heartbeat_ts";

    /** Bitmask of hook families the target process reported as installed. */
    static final String KEY_CAPABILITIES = "capabilities";

    /** Number of hook families the target process reported on. */
    static final String KEY_REPORTED_HOOK_GROUPS = "reported_hook_groups";

    /** Provider method names used across the module<->UI bridge. */
    static final String METHOD_GET_CONFIG = "getConfig";
    static final String METHOD_SAVE_CONFIG = "saveConfig";
    static final String METHOD_MARK_ACTIVE = "markActive";
    static final String METHOD_REPORT_HEARTBEAT = "reportHeartbeat";
    static final String METHOD_GET_STATE = "getState";

    /**
     * Boolean bundle key the provider answers a mutating call with. The module side reads it
     * back to decide whether the write reached the provider store.
     */
    static final String KEY_OK = "ok";

    static final String KEY_TRANSLATION_ENABLED = "translation_enabled";
    static final String KEY_RUNTIME_TEXT_TRANSLATION_ENABLED = "runtime_text_translation_enabled";
    static final String KEY_WEBVIEW_TRANSLATION_ENABLED = "webview_translation_enabled";
    static final String KEY_AD_REMOVAL_ENABLED = "ad_removal_enabled";
    static final String KEY_DEBUG_LOG_ENABLED = "debug_log_enabled";
    static final String KEY_PREMIUM_UNLOCK_ENABLED = "premium_unlock_enabled";

    /** Feature keys in the same order as {@link #CONFIG_DEFAULTS}; parallel-by-design. */
    static final String[] CONFIG_KEYS = {
            KEY_TRANSLATION_ENABLED,
            KEY_RUNTIME_TEXT_TRANSLATION_ENABLED,
            KEY_WEBVIEW_TRANSLATION_ENABLED,
            KEY_AD_REMOVAL_ENABLED,
            KEY_DEBUG_LOG_ENABLED,
            KEY_PREMIUM_UNLOCK_ENABLED,
    };

    /** Defaults matching {@link #CONFIG_KEYS} index-for-index. */
    static final boolean[] CONFIG_DEFAULTS = {true, true, true, true, false, true};

    /**
     * Named indices into the parallel {@link #CONFIG_KEYS} / {@link #CONFIG_DEFAULTS} arrays.
     * The two arrays are read with the same index in ~20 places; bare {@code 0..5} literals
     * there made a mis-pairing silently read the wrong toggle.
     */
    static final int IDX_TRANSLATION_ENABLED = 0;
    static final int IDX_RUNTIME_TEXT_TRANSLATION_ENABLED = 1;
    static final int IDX_WEBVIEW_TRANSLATION_ENABLED = 2;
    static final int IDX_AD_REMOVAL_ENABLED = 3;
    static final int IDX_DEBUG_LOG_ENABLED = 4;
    static final int IDX_PREMIUM_UNLOCK_ENABLED = 5;
}