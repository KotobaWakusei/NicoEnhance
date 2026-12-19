package io.github.nicoenhance;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.util.Log;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedModule;
import io.github.nicoenhance.hooks.AdRemovalHooks;
import io.github.nicoenhance.hooks.ComposeTextHooks;
import io.github.nicoenhance.hooks.HookContext;
import io.github.nicoenhance.hooks.InHostSettingsUi;
import io.github.nicoenhance.hooks.PremiumUnlockHooks;
import io.github.nicoenhance.hooks.PreferenceHooks;
import io.github.nicoenhance.hooks.SettingsEntryHooks;
import io.github.nicoenhance.hooks.TranslationHooks;
import io.github.nicoenhance.hooks.ViewHooks;
import io.github.nicoenhance.hooks.WebViewHooks;

/**
 * Module entry point.
 *
 * <p>Everything except the module lifecycle lives in the {@code io.github.nicoenhance.hooks}
 * package: one class per hook family, all of them sharing state through an explicitly injected
 * {@link HookContext}. This class owns that context and orchestrates the installation order.</p>
 */
public class NicoEnhance extends XposedModule implements HookContext {

    private static final String TAG = HookContext.TAG;
    private static final String TARGET = ModuleConstants.TARGET_PACKAGE;

    /**
     * Number of independent app-hook steps; used as a fast "all installed" check.
     *
     * <p>Hard-coupled to the five app-hook group names below — the module UI reverse-maps the
     * capability bits back to those names.</p>
     */
    private static final int APP_HOOK_COUNT = 5;

    private final AtomicBoolean sentinelWarnLogged = new AtomicBoolean();
    private final AtomicBoolean markActiveReported = new AtomicBoolean();
    private final AtomicBoolean markActiveWarnLogged = new AtomicBoolean();

    /**
     * Guards the periodic heartbeat loop so it is started exactly once per target process.
     */
    private final AtomicBoolean heartbeatLoopStarted = new AtomicBoolean();

    /**
     * Main-looper handler that drives the heartbeat loop inside the target process.
     */
    private final android.os.Handler heartbeatHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());

    /**
     * One-shot retry guard for app hooks. {@code installAppHooks} only runs during
     * {@code onPackageLoaded}, when the target's classpath may not yet be fully visible to
     * {@code Class.forName}. The first {@code Activity.onResume} guarantees the process is
     * fully started, so a single retry there recovers any stable-name hook that failed on
     * timing — without re-running (and re-scanning via DexKit) on every resume.
     */
    private final AtomicBoolean appHooksRetried = new AtomicBoolean();

    private TranslationRepository repo;
    private final ModuleConfig config = new ModuleConfig();
    private final Set<String> installedResourceHooks = ConcurrentHashMap.newKeySet();
    private final Set<String> installedAppHooks = ConcurrentHashMap.newKeySet();
    private volatile WeakReference<Activity> currentActivity = new WeakReference<>(null);

    // ── hook families ──────────────────────────────────────────────────────

    private final TranslationHooks translationHooks = new TranslationHooks(this);
    private final ComposeTextHooks composeTextHooks = new ComposeTextHooks(this);
    private final ViewHooks viewHooks = new ViewHooks(this);
    private final WebViewHooks webViewHooks = new WebViewHooks(this);
    private final AdRemovalHooks adRemovalHooks = new AdRemovalHooks(this);
    private final PremiumUnlockHooks premiumUnlockHooks = new PremiumUnlockHooks(this);
    private final PreferenceHooks preferenceHooks = new PreferenceHooks(this, viewHooks);
    private final InHostSettingsUi settingsUi = new InHostSettingsUi(this);
    private final SettingsEntryHooks settingsEntryHooks = new SettingsEntryHooks(this, settingsUi);

    // ── module lifecycle ───────────────────────────────────────────────────

    @Override
    public void onPackageLoaded(PackageLoadedParam param) {
        String pkg = param.getPackageName();
        if (TARGET.equals(pkg)) {
            log(Log.INFO, TAG, "NicoEnhance: package loaded for " + TARGET);
            if (repo == null) repo = TranslationRepository.fromModuleApk(getModuleApplicationInfo().sourceDir);
            installResourceHooks();
            // libxposed API 102 exposes the host class loader as getDefaultClassLoader().
            // The old reflective getClassLoader() lookup never matched this interface, so app
            // hooks silently waited for the first Activity.onResume retry (running DexKit on the
            // UI thread during app start-up). Call the typed accessor directly instead.
            try {
                ClassLoader classLoader = param.getDefaultClassLoader();
                if (classLoader != null) installAppHooks(classLoader);
            } catch (Throwable t) {
                log(Log.WARN, TAG, "Failed to get the host class loader, will retry on first resume", t);
            }
        }
    }

    private void installResourceHooks() {
        installHookSafely(installedResourceHooks, "string", translationHooks::hookStringMethods);
        installHookSafely(installedResourceHooks, "text", translationHooks::hookTextMethods);
        installHookSafely(installedResourceHooks, "quantity", translationHooks::hookQuantityMethods);
        installHookSafely(installedResourceHooks, "array", translationHooks::hookArrayMethods);
        installHookSafely(installedResourceHooks, "typedArray", translationHooks::hookTypedArrayMethods);
        installHookSafely(installedResourceHooks, "textView", translationHooks::hookTextViewMethods);
        installHookSafely(installedResourceHooks, "view", viewHooks::hookViewMethods);
        installHookSafely(installedResourceHooks, "activity", viewHooks::hookActivityMethods);
        installHookSafely(installedResourceHooks, "toast", viewHooks::hookToastMethods);
        installHookSafely(installedResourceHooks, "webView", webViewHooks::hookWebViewMethods);
        log(Log.INFO, TAG, "Resource hooks installed: " + installedResourceHooks);
    }

    private void installAppHooks(ClassLoader classLoader) {
        if (installedAppHooks.size() >= APP_HOOK_COUNT) {
            return;
        }
        try (ClassNameProvider provider = ClassNameProvider.open(classLoader)) {
            installAppHookSafely(installedAppHooks, "settingsEntry",
                    () -> settingsEntryHooks.hookNicoSettingsEntry(classLoader));
            installAppHookSafely(installedAppHooks, "adRemoval",
                    () -> adRemovalHooks.hookAdRemoval(provider));
            installAppHookSafely(installedAppHooks, "composeText",
                    () -> composeTextHooks.hookComposeTextMethods(classLoader));
            installAppHookSafely(installedAppHooks, "preference",
                    () -> preferenceHooks.hookPreferenceMethods(classLoader));
            installAppHookSafely(installedAppHooks, "premiumUnlock",
                    () -> premiumUnlockHooks.hookPremiumUnlock(provider));
        }
        if (installedAppHooks.size() < APP_HOOK_COUNT) {
            log(Log.WARN, TAG, "App hook groups installed: " + installedAppHooks.size()
                    + "/" + APP_HOOK_COUNT + " " + installedAppHooks);
        }
    }

    /**
     * Run one hook-installation step. Each step is tracked in {@code installed} so a failure
     * (e.g. a class not yet loadable during {@code onPackageLoaded}) is retried on the next
     * call, while a success is never re-run. Previously a single throw aborted the whole batch
     * and the remaining hooks were silently skipped forever.
     */
    private void installHookSafely(Set<String> installed, String name, HookContext.HookTask installer) {
        if (!installed.add(name)) return;
        try {
            installer.install();
        } catch (Throwable t) {
            installed.remove(name);
            log(Log.ERROR, TAG, "Failed to install hook " + name, t);
        }
    }

    /**
     * Track an app-hook group only when it found compatible methods to hook. Some installers
     * intentionally catch reflection errors, so a void-returning wrapper could otherwise mark
     * an unavailable group as installed and suppress later retries.
     */
    private void installAppHookSafely(Set<String> installed, String name, HookContext.AppHookTask installer) {
        if (!installed.add(name)) return;
        try {
            if (!installer.install()) {
                installed.remove(name);
                log(Log.WARN, TAG, "No compatible hooks installed for " + name + "; keeping it retryable");
            }
        } catch (Throwable t) {
            installed.remove(name);
            log(Log.ERROR, TAG, "Failed to install hook " + name + "; keeping it retryable", t);
        }
    }

    // ── heartbeat ──────────────────────────────────────────────────────────

    /**
     * Tell the module UI that the target process injected, using a live target-process
     * {@link Context}. {@code ActivityThread.currentApplication()} is null during
     * {@code onPackageLoaded} (the Application is not attached yet), so this must be called
     * from a later lifecycle point such as {@code Activity.onResume}, where an Activity
     * (itself a Context) is available. The target calls {@code ConfigProvider#call(...,
     * "markActive", ...)}, which only accepts callers whose UID resolves to
     * {@code jp.nicovideo.android}; the module UI's own process cannot fake it.
     * Idempotent: once the provider confirms the timestamp, later calls are skipped, while
     * failures are retried on the next opportunity.
     */
    private void reportTargetInjection(Context ctx) {
        if (markActiveReported.get()) return;
        try {
            Bundle result = ctx.getContentResolver().call(
                    ModuleConstants.CONFIG_URI,
                    "markActive", null, null);
            if (result != null && result.getBoolean("ok", false)) {
                markActiveReported.set(true);
                log(Log.INFO, TAG, "Target-process injection timestamp recorded");
            } else if (markActiveWarnLogged.compareAndSet(false, true)) {
                log(Log.WARN, TAG, "ConfigProvider did not confirm target-process injection timestamp");
            }
        } catch (Throwable t) {
            if (sentinelWarnLogged.compareAndSet(false, true)) {
                log(Log.WARN, TAG, "Failed to record target-process injection timestamp", t);
            }
        }
    }

    /**
     * Send a heartbeat to the module UI.
     *
     * <p>Replaces the old one-shot "injected at least once within 24 hours" marker. The target
     * process refreshes the heartbeat on a timer while it is alive, so the UI can tell a live
     * module from one whose host process died. The heartbeat also carries the capability
     * bitmask — which hook families actually installed — so the UI reports real feature state
     * instead of a single green dot.</p>
     */
    private void sendHeartbeat(Context ctx) {
        if (ctx == null) return;
        try {
            Bundle extras = new Bundle();
            int capabilities = currentCapabilities();
            extras.putInt(ModuleConstants.KEY_CAPABILITIES, capabilities);
            extras.putInt(ModuleConstants.KEY_REPORTED_HOOK_GROUPS, installedAppHooks.size());
            Bundle result = ctx.getContentResolver().call(
                    ModuleConstants.CONFIG_URI,
                    ModuleConstants.METHOD_REPORT_HEARTBEAT, null, extras);
            if (result == null || !result.getBoolean("ok", false)) {
                log(Log.WARN, TAG, "ConfigProvider did not confirm the heartbeat");
            }
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Failed to send heartbeat to the module UI", t);
        }
    }

    /**
     * Map the installed hook-group names onto the capability bitmask the UI understands.
     * Unknown or pending groups simply do not contribute a bit.
     */
    private int currentCapabilities() {
        int capabilities = 0;
        for (String group : installedAppHooks) {
            switch (group) {
                case "settingsEntry": capabilities |= ModuleState.CAP_SETTINGS_ENTRY; break;
                case "adRemoval": capabilities |= ModuleState.CAP_AD_REMOVAL; break;
                case "composeText": capabilities |= ModuleState.CAP_COMPOSE_TEXT; break;
                case "preference": capabilities |= ModuleState.CAP_PREFERENCE; break;
                case "premiumUnlock": capabilities |= ModuleState.CAP_PREMIUM_UNLOCK; break;
                default: break;
            }
        }
        return capabilities;
    }

    /**
     * Start the periodic heartbeat loop.
     *
     * <p>The loop lives on the main looper of the target process and keeps ticking while the
     * process is alive (including while niconico sits in the background). When the process is
     * killed the loop dies with it and the UI's heartbeat goes stale — which is exactly the
     * signal the UI needs.</p>
     */
    private void startHeartbeatLoop(Context ctx) {
        if (!heartbeatLoopStarted.compareAndSet(false, true)) return;
        Context appContext = ctx.getApplicationContext();
        final Context target = appContext != null ? appContext : ctx;
        heartbeatHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                sendHeartbeat(target);
                heartbeatHandler.postDelayed(this, ModuleState.HEARTBEAT_INTERVAL_MS);
            }
        }, ModuleState.HEARTBEAT_INTERVAL_MS);
        log(Log.INFO, TAG, "Heartbeat loop started (interval "
                + ModuleState.HEARTBEAT_INTERVAL_MS + "ms)");
    }

    // ── HookContext implementation ─────────────────────────────────────────
    // hook(Executable) and both log(...) overloads are inherited as public final
    // methods from libxposed's XposedInterfaceWrapper and already satisfy the
    // HookContext contract. Do not redeclare them here — they are final upstream.

    @Override
    public void refreshConfig(Context context) {
        config.refresh(context);
    }

    @Override
    public void refreshConfigThrottled(Context context) {
        config.refreshThrottled(context);
    }

    @Override
    public void ensureConfigLoaded() {
        if (config.isLoaded()) return;
        try {
            Class<?> activityThread = Class.forName("android.app.ActivityThread");
            Method currentApplication = activityThread.getMethod("currentApplication");
            Object app = currentApplication.invoke(null);
            if (app instanceof Context) config.refresh((Context) app);
        } catch (Throwable t) {
            // Avoid debugLog here: it calls ensureConfigLoaded() and would recurse
            // indefinitely if configuration loading keeps failing.
            log(Log.WARN, TAG, "ensureConfigLoaded failed", t);
        }
    }

    @Override
    public void debugLog(String message, Throwable throwable) {
        ensureConfigLoaded();
        if (config.isDebugLogEnabled()) {
            log(Log.DEBUG, TAG, message, throwable);
        }
    }

    @Override
    public boolean isTranslationEnabled() {
        return config.isTranslationEnabled();
    }

    @Override
    public boolean isRuntimeTextTranslationEnabled() {
        return config.isRuntimeTextTranslationEnabled();
    }

    @Override
    public boolean isRuntimeTextTranslationSwitchEnabled() {
        return config.isRuntimeTextTranslationSwitchEnabled();
    }

    @Override
    public boolean isWebViewTranslationEnabled() {
        return config.isWebViewTranslationEnabled();
    }

    @Override
    public boolean isWebViewTranslationSwitchEnabled() {
        return config.isWebViewTranslationSwitchEnabled();
    }

    @Override
    public boolean isAdRemovalEnabled() {
        return config.isAdRemovalEnabled();
    }

    @Override
    public boolean isPremiumUnlockEnabled() {
        return config.isPremiumUnlockEnabled();
    }

    @Override
    public boolean isDebugLogEnabled() {
        return config.isDebugLogEnabled();
    }

    @Override
    public void saveConfig(Context context,
                           boolean translationEnabled,
                           boolean runtimeTextTranslationEnabled,
                           boolean webViewTranslationEnabled,
                           boolean adRemovalEnabled,
                           boolean debugLogEnabled,
                           boolean premiumUnlockEnabled) {
        config.save(context,
                translationEnabled,
                runtimeTextTranslationEnabled,
                webViewTranslationEnabled,
                adRemovalEnabled,
                debugLogEnabled,
                premiumUnlockEnabled);
    }

    @Override
    public TranslationRepository repository() {
        return repo;
    }

    @Override
    public Activity currentActivity() {
        return currentActivity.get();
    }

    /**
     * The bookkeeping that used to live inline in the {@code Activity.onResume} interceptor:
     * track the current Activity, refresh the configuration, report the injection, start the
     * heartbeat, and retry the app hooks once the classpath is complete.
     */
    @Override
    public void onActivityResumed(Activity activity) {
        currentActivity = new WeakReference<>(activity);
        config.refresh(activity);
        reportTargetInjection(activity);
        startHeartbeatLoop(activity);
        if (installedAppHooks.size() < APP_HOOK_COUNT && appHooksRetried.compareAndSet(false, true)) {
            installAppHooks(activity.getClassLoader());
        }
    }
}
