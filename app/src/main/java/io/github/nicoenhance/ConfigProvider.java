package io.github.nicoenhance;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;

public final class ConfigProvider extends ContentProvider {
    public static final String AUTHORITY = ModuleConstants.CONFIG_AUTHORITY;
    public static final Uri CONTENT_URI = ModuleConstants.CONFIG_URI;

    @Override public boolean onCreate() { return true; }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        // Resolve the caller's packages once per call; previously isAllowedCaller() and
        // isTargetCaller() each asked PackageManagerService, so every heartbeat paid two
        // Binder round-trips to the system server.
        int callingUid = Binder.getCallingUid();
        boolean selfCaller = callingUid == Process.myUid();
        String[] callerPackages = selfCaller ? null : callerPackages(callingUid);
        boolean targetCaller = containsTargetPackage(callerPackages);
        if (!selfCaller && !targetCaller) {
            throw new SecurityException("Caller is not authorized for NicoEnhance config");
        }
        Context context = getContext();
        if (context == null) return null;
        SharedPreferences prefs = context.getSharedPreferences(ModuleConstants.PREFS_NAME, Context.MODE_PRIVATE);
        Bundle result = new Bundle();
        if (ModuleConstants.METHOD_GET_CONFIG.equals(method)) {
            for (int i = 0; i < ModuleConstants.CONFIG_KEYS.length; i++) result.putBoolean(ModuleConstants.CONFIG_KEYS[i], prefs.getBoolean(ModuleConstants.CONFIG_KEYS[i], ModuleConstants.CONFIG_DEFAULTS[i]));
            result.putBoolean(ModuleConstants.KEY_CONFIG_INITIALIZED, prefs.getBoolean(ModuleConstants.KEY_CONFIG_INITIALIZED, false));
            return result;
        }
        if (ModuleConstants.METHOD_SAVE_CONFIG.equals(method)) {
            if (extras == null) return result;
            SharedPreferences.Editor editor = prefs.edit();
            for (int i = 0; i < ModuleConstants.CONFIG_KEYS.length; i++) {
                editor.putBoolean(ModuleConstants.CONFIG_KEYS[i], extras.getBoolean(ModuleConstants.CONFIG_KEYS[i], prefs.getBoolean(ModuleConstants.CONFIG_KEYS[i], ModuleConstants.CONFIG_DEFAULTS[i])));
            }
            editor.putBoolean(ModuleConstants.KEY_CONFIG_INITIALIZED, true);
            editor.apply();
            result.putBoolean(ModuleConstants.KEY_OK, true);
            return result;
        }
        if (ModuleConstants.METHOD_MARK_ACTIVE.equals(method)) {
            // Legacy one-shot marker kept for modules that predate the heartbeat protocol.
            // It only refreshes the timestamp: writing capabilities here would wipe the real
            // capability report a running target process has already sent.
            if (!targetCaller) {
                throw new SecurityException("Only niconico may report target hook activity");
            }
            recordHeartbeat(prefs, -1, -1);
            result.putBoolean(ModuleConstants.KEY_OK, true);
            return result;
        }
        if (ModuleConstants.METHOD_REPORT_HEARTBEAT.equals(method)) {
            // Only the target process may refresh the heartbeat — the module UI process shares
            // this UID and therefore must not be able to fake a running module.
            if (!targetCaller) {
                throw new SecurityException("Only niconico may report target hook activity");
            }
            int capabilities = extras != null ? extras.getInt(ModuleConstants.KEY_CAPABILITIES, 0) : 0;
            int reportedGroups = extras != null ? extras.getInt(ModuleConstants.KEY_REPORTED_HOOK_GROUPS, 0) : 0;
            recordHeartbeat(prefs, capabilities, reportedGroups);
            result.putBoolean(ModuleConstants.KEY_OK, true);
            return result;
        }
        if (ModuleConstants.METHOD_GET_STATE.equals(method)) {
            // Read-only snapshot for the UI. No write, no capability of its own.
            long last = prefs.getLong(ModuleConstants.KEY_LAST_HEARTBEAT_TS, 0L);
            if (last <= 0L) {
                // Seed from the legacy marker so an upgrade does not report "unknown" for a
                // module that was demonstrably running before.
                last = prefs.getLong(ModuleConstants.KEY_LAST_TARGET_HOOK_TS, 0L);
            }
            result.putLong(ModuleConstants.KEY_LAST_HEARTBEAT_TS, last);
            result.putLong(ModuleConstants.KEY_FIRST_HEARTBEAT_TS,
                    prefs.getLong(ModuleConstants.KEY_FIRST_HEARTBEAT_TS, 0L));
            result.putInt(ModuleConstants.KEY_CAPABILITIES,
                    prefs.getInt(ModuleConstants.KEY_CAPABILITIES, 0));
            result.putInt(ModuleConstants.KEY_REPORTED_HOOK_GROUPS,
                    prefs.getInt(ModuleConstants.KEY_REPORTED_HOOK_GROUPS, 0));
            return result;
        }
        return result;
    }

    /**
     * Persist a heartbeat from the target process.
     *
     * <p>The first heartbeat also seeds {@code firstSeenTs} so the UI can tell "never ran" from
     * "ran before, stopped now". Capabilities are stored as-is: the target process owns the
     * truth about which hook families are alive.</p>
     *
     * <p>A negative {@code capabilities} or {@code reportedGroups} means "no new information" —
     * the existing stored values are kept. The legacy one-shot marker uses this so it can
     * refresh the timestamp without erasing a real capability report.</p>
     */
    private void recordHeartbeat(SharedPreferences prefs, int capabilities, int reportedGroups) {
        long now = System.currentTimeMillis();
        SharedPreferences.Editor editor = prefs.edit();
        editor.putLong(ModuleConstants.KEY_LAST_HEARTBEAT_TS, now);
        if (prefs.getLong(ModuleConstants.KEY_FIRST_HEARTBEAT_TS, 0L) <= 0L) {
            editor.putLong(ModuleConstants.KEY_FIRST_HEARTBEAT_TS, now);
        }
        if (capabilities >= 0) {
            editor.putInt(ModuleConstants.KEY_CAPABILITIES, capabilities);
        }
        if (reportedGroups >= 0) {
            editor.putInt(ModuleConstants.KEY_REPORTED_HOOK_GROUPS, reportedGroups);
        }
        // Keep the legacy key in sync so a downgraded module still sees a sane marker.
        editor.putLong(ModuleConstants.KEY_LAST_TARGET_HOOK_TS, now);
        editor.apply();
    }

    private String[] callerPackages(int uid) {
        Context context = getContext();
        if (context == null) return null;
        try {
            return context.getPackageManager().getPackagesForUid(uid);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean containsTargetPackage(String[] packages) {
        if (packages == null) return false;
        for (String packageName : packages) {
            if (ModuleConstants.TARGET_PACKAGE.equals(packageName)) return true;
        }
        return false;
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        throw new UnsupportedOperationException("Use call()");
    }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException("Use call()"); }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { throw new UnsupportedOperationException("Use call()"); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { throw new UnsupportedOperationException("Use call()"); }
}
