package io.github.nicoenhance;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

public class NicoEnhance extends XposedModule {

    private static final String TAG = "NicoEnhance";
    private static final String TARGET = ModuleConstants.TARGET_PACKAGE;
    private static final String MODULE = ModuleConstants.MODULE_PACKAGE;
    private static final String COPYRIGHT_ASSET_URL = "file:///android_asset/copyright/copyright.html";
    private static final String COPYRIGHT_BASE_URL = "file:///android_asset/copyright/";
    private static final String SUPPORTER_RENDERER_ASSET_URL = "file:///android_asset/supporter_renderer/index.html";
    private static final String SUPPORTER_RENDERER_BASE_URL = "file:///android_asset/supporter_renderer/";
    private static final String SUPPORTER_RENDERER_SCRIPT_ASSET = "supporter_renderer/index.js";
    private static final String SETTINGS_FRAGMENT_CLASS = "jp.nicovideo.android.ui.setting.SettingFragment";
    private static final String SETTINGS_BUTTON_TAG = "nicoenhance_settings_button";
    private static final String SETTINGS_ENTRY_TITLE = "NicoEnhance";
    private static final String CONFIG_DIALOG_TITLE = "NicoEnhance";
    private static final String CONFIG_GROUP_TRANSLATION = "翻 译";
    private static final String CONFIG_GROUP_AD = "广 告";
    private static final String CONFIG_GROUP_PREMIUM = "会 员";
    private static final String CONFIG_GROUP_DEBUG = "调 试";
    private static final String CONFIG_TRANSLATION_ENABLED = "启用翻译与增强";
    private static final String CONFIG_RUNTIME_TRANSLATION_TITLE = "翻译应用文本";
    private static final String CONFIG_RUNTIME_TRANSLATION_SUMMARY =
            "将接口、设置页中的日文翻译为简体中文。";
    private static final String CONFIG_WEBVIEW_TRANSLATION_TITLE = "翻译 WebView 内容";
    private static final String CONFIG_WEBVIEW_TRANSLATION_SUMMARY =
            "翻译版权页与赞助者渲染器内容。";
    private static final String CONFIG_AD_REMOVAL_TITLE = "去除广告";
    private static final String CONFIG_AD_REMOVAL_SUMMARY =
            "隐藏应用内广告与视频前贴片广告。";
    private static final String CONFIG_DEBUG_LOG_TITLE = "调试日志";
    private static final String CONFIG_DEBUG_LOG_SUMMARY =
            "输出详细的调试信息，正常使用时关闭。";
    private static final String CONFIG_PREMIUM_UNLOCK_TITLE = "解锁会员特权";
    private static final String CONFIG_PREMIUM_UNLOCK_SUMMARY =
            "超越会员能力检查，启用后界面上会员独享项也可用。";
    private static final String CONFIG_SAVE = "保存";
    private static final String CONFIG_CANCEL = "取消";
    private static final String CONFIG_SAVED = "已保存，部分页面需重新进入或重启 niconico";

    /** Number of independent app-hook steps; used as a fast "all installed" check. */
    private static final int APP_HOOK_COUNT = 5;
    private static final int MAX_VIEW_DEPTH = 32;

    /**
     * Package-name prefixes for third-party ad SDKs that niconico bundles. Any
     * {@link android.content.Intent} resolved against a class inside these packages is a
     * pure-play ad landing and is suppressed before niconico even starts the target Activity.
     * Ad SDKs that bundle their own Activity hosts are matched by {@code startsWith}; SDKs
     * delivered as plain UIs in a different package can be added here at runtime by appending
     * a list edit in {@link #installAdActivityBlockHook()}.
     */
    private static final String[] AD_SDK_PACKAGE_PREFIXES = new String[]{
            "com.bytedance.sdk.openadsdk.", "com.pangle.", "com.bykv.",
            "jp.fluct.fluctsdk.", "jp.fluct.", "com.fluct.",
            "com.socdm.d.adgeneration.", "com.google.android.gms.ads.",
            "com.google.android.ads.", "com.pubmatic.", "com.pob.", "com.openwrap.",
            "com.inmobi.", "com.millennialmedia.", "com.ironsource.", "com.supersonic.",
            "com.applovin.", "com.applvn.", "com.unity3d.ads.", "com.taboola.", "com.outbrain.",
            "com.vungle.", "com.amazon.ads.", "com.startapp.", "com.tapjoy.", "com.smaato.",
            "com.yahoo.mobileads.", "com.yandex.ads.", "com.baidu.mobads.",
            "com.tencent.gdt.", "com.kwad."
    };

    private static volatile boolean adActivityBlockHookInstalled;

    private final AtomicBoolean sentinelWarnLogged = new AtomicBoolean();
    private final AtomicBoolean markActiveReported = new AtomicBoolean();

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

    /**
     * Views already visited by the {@link #translateAttachedTree} attach pass. Prevents the
     * O(n·depth) re-traversal that happens when every view reports onAttachedToWindow and each
     * one re-walks its descendants. Entries are weakly held so recycled/GC'd views can be
     * translated again if they are ever re-created. Only touched on the main thread.
     */
    private final Set<View> translatedSubtrees =
            Collections.newSetFromMap(new WeakHashMap<View, Boolean>());

    /**
     * Roots that already have the settings-entry attach/detach listener. The weak keys avoid
     * retaining destroyed Fragment views, while the set prevents duplicate listeners when
     * Fragment.onResume repeatedly retries settings-entry attachment for the same root.
     * Accessed only from the main thread.
     */
    private final Set<View> settingsEntryRoots =
            Collections.newSetFromMap(new WeakHashMap<View, Boolean>());

    @Override
    public void onPackageLoaded(PackageLoadedParam param) {
        String pkg = param.getPackageName();
        if (TARGET.equals(pkg)) {
            log(Log.INFO, TAG, "NicoEnhance: package loaded for " + TARGET);
            if (repo == null) repo = TranslationRepository.fromModuleApk(getModuleApplicationInfo().sourceDir);
            installResourceHooks();
            try {
                Method m = param.getClass().getMethod("getClassLoader");
                installAppHooks((ClassLoader) m.invoke(param));
            } catch (Exception e) {
                log(Log.WARN, TAG, "Failed to get ClassLoader from PackageLoadedParam, will retry onPackageReady", e);
            }
        }
    }

    /** A single hook-installation step that may fail independently of the others. */
    private interface HookInstaller {
        void install() throws Throwable;
    }

    /**
     * Run one hook-installation step. Each step is tracked in {@code installed} so a failure
     * (e.g. a class not yet loadable during {@code onPackageLoaded}) is retried on the next
     * call, while a success is never re-run. Previously a single throw aborted the whole batch
     * and the remaining hooks were silently skipped forever.
     */
    private void installHookSafely(Set<String> installed, String name, HookInstaller installer) {
        if (!installed.add(name)) return;
        try {
            installer.install();
        } catch (Throwable t) {
            installed.remove(name);
            log(Log.ERROR, TAG, "Failed to install hook " + name, t);
        }
    }

    /** App hook groups report whether at least one compatible hook was actually installed. */
    private interface AppHookInstaller {
        boolean install() throws Throwable;
    }

    /**
     * Track an app-hook group only when it found compatible methods to hook. Some installers
     * intentionally catch reflection errors, so a void-returning wrapper could otherwise mark
     * an unavailable group as installed and suppress later retries.
     */
    private void installAppHookSafely(Set<String> installed, String name, AppHookInstaller installer) {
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

    private void installResourceHooks() {
        installHookSafely(installedResourceHooks, "string", this::hookStringMethods);
        installHookSafely(installedResourceHooks, "text", this::hookTextMethods);
        installHookSafely(installedResourceHooks, "quantity", this::hookQuantityMethods);
        installHookSafely(installedResourceHooks, "array", this::hookArrayMethods);
        installHookSafely(installedResourceHooks, "typedArray", this::hookTypedArrayMethods);
        installHookSafely(installedResourceHooks, "textView", this::hookTextViewMethods);
        installHookSafely(installedResourceHooks, "view", this::hookViewMethods);
        installHookSafely(installedResourceHooks, "activity", this::hookActivityMethods);
        installHookSafely(installedResourceHooks, "toast", this::hookToastMethods);
        installHookSafely(installedResourceHooks, "webView", this::hookWebViewMethods);
        log(Log.INFO, TAG, "Resource hooks installed: " + installedResourceHooks);
    }

    private void installAppHooks(ClassLoader classLoader) {
        if (installedAppHooks.size() >= APP_HOOK_COUNT) {
            return;
        }
        try (ClassNameProvider provider = ClassNameProvider.open(classLoader)) {
            installAppHookSafely(installedAppHooks, "settingsEntry",
                    () -> hookNicoSettingsEntry(classLoader, provider));
            installAppHookSafely(installedAppHooks, "adRemoval",
                    () -> hookAdRemoval(provider));
            installAppHookSafely(installedAppHooks, "composeText",
                    () -> hookComposeTextMethods(classLoader));
            installAppHookSafely(installedAppHooks, "preference",
                    () -> hookPreferenceMethods(classLoader));
            installAppHookSafely(installedAppHooks, "premiumUnlock",
                    () -> hookPremiumUnlock(provider));
        }
        if (installedAppHooks.size() < APP_HOOK_COUNT) {
            log(Log.WARN, TAG, "App hook groups installed: " + installedAppHooks.size()
                    + "/" + APP_HOOK_COUNT + " " + installedAppHooks);
        }
    }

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
            } else {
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

    private void hookStringMethods() throws NoSuchMethodException {
        hook(Resources.class.getMethod("getString", int.class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                String t = findString((Resources) chain.getThisObject(), (int) chain.getArg(0));
                return t != null ? t : chain.proceed();
            });

        hook(Resources.class.getMethod("getString", int.class, Object[].class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                Resources res = (Resources) chain.getThisObject();
                int id = (int) chain.getArg(0);
                String t = findString(res, id);
                if (t == null) return chain.proceed();
                Object[] args = (Object[]) chain.getArg(1);
                return (args != null && args.length > 0) ? repo.format(t, args) : t;
            });
    }

    private void hookTextMethods() throws NoSuchMethodException {
        hook(Resources.class.getMethod("getText", int.class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                String t = findString((Resources) chain.getThisObject(), (int) chain.getArg(0));
                return t != null ? t : chain.proceed();
            });
    }

    private void hookQuantityMethods() throws NoSuchMethodException {
        for (Method m : Arrays.asList(
            Resources.class.getMethod("getQuantityText", int.class, int.class),
            Resources.class.getMethod("getQuantityString", int.class, int.class)
        )) {
            hook(m).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    String t = findQuantityString((Resources) chain.getThisObject(), (int) chain.getArg(0));
                    if (t != null) return t;
                    Object original = chain.proceed();
                    return translateQuantityFallback(original);
                });
        }

        hook(Resources.class.getMethod("getQuantityString", int.class, int.class, Object[].class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                Resources res = (Resources) chain.getThisObject();
                int id = (int) chain.getArg(0);
                String t = findQuantityString(res, id);
                if (t != null) return repo.format(t, (Object[]) chain.getArg(2));
                Object original = chain.proceed();
                return translateQuantityFallback(original);
            });
    }

    /**
     * The {@code plurals.} dictionary section is currently empty, so exact-quantity lookups
     * always miss. Degrade gracefully: if the whole result has an exact translation, use it;
     * otherwise leave the original untouched (no word substitution).
     */
    private Object translateQuantityFallback(Object original) {
        if (!(original instanceof CharSequence)) return original;
        String text = ((CharSequence) original).toString();
        String translated = translateText(text);
        return translated != null ? translated : original;
    }

    private void hookArrayMethods() throws NoSuchMethodException {
        hook(Resources.class.getMethod("getStringArray", int.class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                Object r = chain.proceed();
                return r instanceof String[]
                    ? translateStringArray((Resources) chain.getThisObject(), (int) chain.getArg(0), (String[]) r)
                    : r;
            });

        hook(Resources.class.getMethod("getTextArray", int.class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                Object r = chain.proceed();
                return r instanceof CharSequence[]
                    ? translateCharArray((Resources) chain.getThisObject(), (int) chain.getArg(0), (CharSequence[]) r)
                    : r;
            });
    }

    private void hookTypedArrayMethods() throws NoSuchMethodException {
        for (Method m : Arrays.asList(
            TypedArray.class.getMethod("getText", int.class),
            TypedArray.class.getMethod("getString", int.class)
        )) {
            hook(m).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    TypedArray arr = (TypedArray) chain.getThisObject();
                    int resid = arr.getResourceId((int) chain.getArg(0), 0);
                    String t = resid != 0 ? findString(arr.getResources(), resid) : null;
                    return t != null ? t : chain.proceed();
                });
        }

        hook(TypedArray.class.getMethod("getTextArray", int.class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                Object r = chain.proceed();
                if (!(r instanceof CharSequence[])) return r;
                TypedArray arr = (TypedArray) chain.getThisObject();
                int resid = arr.getResourceId((int) chain.getArg(0), 0);
                return resid != 0 ? translateCharArray(arr.getResources(), resid, (CharSequence[]) r) : r;
            });
    }

    private void hookTextViewMethods() throws NoSuchMethodException {
        hook(TextView.class.getMethod("setText", CharSequence.class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                CharSequence t = translateSpanSafe((CharSequence) chain.getArg(0));
                return t != null ? chain.proceed(new Object[]{t}) : chain.proceed();
            });

        hook(TextView.class.getMethod("setText", CharSequence.class, TextView.BufferType.class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                CharSequence t = translateSpanSafe((CharSequence) chain.getArg(0));
                return t != null
                    ? chain.proceed(new Object[]{t, chain.getArg(1)})
                    : chain.proceed();
            });

        hook(TextView.class.getMethod("setHint", CharSequence.class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                CharSequence t = translateSpanSafe((CharSequence) chain.getArg(0));
                return t != null ? chain.proceed(new Object[]{t}) : chain.proceed();
            });

        Method setTextId = TextView.class.getMethod("setText", int.class);
        hook(setTextId).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                TextView tv = (TextView) chain.getThisObject();
                String t = findString(tv.getResources(), (int) chain.getArg(0));
                if (t == null) return chain.proceed();
                tv.setText(t);
                return null;
            });

        Method setTextIdBuf = TextView.class.getMethod("setText", int.class, TextView.BufferType.class);
        hook(setTextIdBuf).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                TextView tv = (TextView) chain.getThisObject();
                String t = findString(tv.getResources(), (int) chain.getArg(0));
                if (t == null) return chain.proceed();
                tv.setText(t, (TextView.BufferType) chain.getArg(1));
                return null;
            });

        Method setHintId = TextView.class.getMethod("setHint", int.class);
        hook(setHintId).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                TextView tv = (TextView) chain.getThisObject();
                String t = findString(tv.getResources(), (int) chain.getArg(0));
                if (t == null) return chain.proceed();
                tv.setHint(t);
                return null;
            });
    }

    private void hookViewMethods() throws NoSuchMethodException {
        hook(View.class.getMethod("setContentDescription", CharSequence.class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                String t = findExactText((CharSequence) chain.getArg(0));
                return t != null ? chain.proceed(new Object[]{t}) : chain.proceed();
            });

        Method oa = View.class.getDeclaredMethod("onAttachedToWindow");
        oa.setAccessible(true);
        hook(oa).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                Object r = chain.proceed();
                translateAttachedTree((View) chain.getThisObject());
                return r;
            });
    }

    private void hookActivityMethods() throws NoSuchMethodException {
        Method or = Activity.class.getDeclaredMethod("onResume");
        or.setAccessible(true);
        hook(or).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                Object r = chain.proceed();
                Activity a = (Activity) chain.getThisObject();
                currentActivity = new WeakReference<>(a);
                config.refresh(a);
                reportTargetInjection(a);
                startHeartbeatLoop(a);
                if (installedAppHooks.size() < APP_HOOK_COUNT && appHooksRetried.compareAndSet(false, true)) {
                    installAppHooks(a.getClassLoader());
                }
                android.view.Window w = a.getWindow();
                if (w != null) translateViewTree(w.getDecorView());
                return r;
            });
        installAdActivityBlockHook();
    }

    /**
     * Block {@link Activity#startActivity} calls that target a bundled ad-SDK Activity.
     * Catches the long tail of ad-network entry points not covered by the per-view
     * removal hooks. Best-effort: reflection-induced launches may still slip through,
     * but the visible ads from ByteDance / Fluct / Five / PubMatic / InMobi / Google Ads
     * are routed through these SDK Activity hosts and are blocked here.
     */
    private void installAdActivityBlockHook() {
        if (adActivityBlockHookInstalled) return;
        synchronized (NicoEnhance.class) {
            if (adActivityBlockHookInstalled) return;
            try {
                Method m = Activity.class.getDeclaredMethod("startActivity", Intent.class);
                m.setAccessible(true);
                final NicoEnhance self = this;
                hook(m).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Intent intent = (Intent) chain.getArg(0);
                            if (intent == null) return chain.proceed();
                            Activity active = self.currentActivity.get();
                            if (active != null) {
                                self.config.refresh(active);
                            } else {
                                self.ensureConfigLoaded();
                            }
                            if (!self.config.isAdRemovalEnabled()) return chain.proceed();
                            if (!isAdSdkTarget(intent)) return chain.proceed();
                            return null;
                        });
                adActivityBlockHookInstalled = true;
                log(Log.INFO, TAG, "Ad-SDK Activity start hook installed");
            } catch (Throwable t) {
                log(Log.WARN, TAG, "Failed to install ad-SDK Activity start hook", t);
            }
        }
    }

    private static boolean isAdSdkTarget(Intent intent) {
        String pkg = intent.getPackage();
        if (pkg != null) {
            for (String prefix : AD_SDK_PACKAGE_PREFIXES) {
                if (pkg.startsWith(prefix)) return true;
            }
        }
        android.content.ComponentName comp = intent.getComponent();
        if (comp != null) {
            String flat = comp.getClassName();
            if (flat != null) {
                for (String prefix : AD_SDK_PACKAGE_PREFIXES) {
                    if (flat.startsWith(prefix)) return true;
                }
            }
        }
        return false;
    }

    private void hookToastMethods() throws NoSuchMethodException {
        hook(Toast.class.getMethod("makeText", Context.class, CharSequence.class, int.class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                String t = findExactText((CharSequence) chain.getArg(1));
                return t != null ? chain.proceed(new Object[]{chain.getArg(0), t, chain.getArg(2)}) : chain.proceed();
            });

        hook(Toast.class.getMethod("makeText", Context.class, int.class, int.class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                Context ctx = (Context) chain.getArg(0);
                String t = findString(ctx.getResources(), (int) chain.getArg(1));
                return t != null ? chain.proceed(new Object[]{ctx, t, chain.getArg(2)}) : chain.proceed();
            });
    }

    private void hookWebViewMethods() throws NoSuchMethodException {
        Method loadUrl = WebView.class.getMethod("loadUrl", String.class);
        hook(loadUrl)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    WebView wv = (WebView) chain.getThisObject();
                    if (loadTranslatedLocalAsset(wv, (String) chain.getArg(0))) return null;
                    return chain.proceed();
                });

        Method loadUrlWithHeaders = WebView.class.getMethod("loadUrl", String.class, Map.class);
        hook(loadUrlWithHeaders)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    WebView wv = (WebView) chain.getThisObject();
                    if (loadTranslatedLocalAsset(wv, (String) chain.getArg(0))) return null;
                    return chain.proceed();
                });

        Method loadData = WebView.class.getMethod("loadData", String.class, String.class, String.class);
        hook(loadData)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    String translated = translateWebContent((String) chain.getArg(0));
                    if (translated == null) return chain.proceed();
                    return chain.proceed(new Object[]{translated, chain.getArg(1), chain.getArg(2)});
                });

        Method loadDataWithBaseUrl = WebView.class.getMethod(
                "loadDataWithBaseURL", String.class, String.class, String.class, String.class, String.class);
        hook(loadDataWithBaseUrl)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    String translated = translateWebContent((String) chain.getArg(1));
                    if (translated == null) return chain.proceed();
                    return chain.proceed(new Object[]{
                            chain.getArg(0), translated, chain.getArg(2), chain.getArg(3), chain.getArg(4)
                    });
                });
    }

    // ── Config-aware translation wrappers ──

    private String findString(Resources res, int id) {
        if (!shouldTranslateRuntimeText()) return null;
        return repo.findString(res, id);
    }

    private String findQuantityString(Resources res, int id) {
        if (!shouldTranslateRuntimeText()) return null;
        return repo.findQuantityString(res, id);
    }

    private String findArrayItem(Resources res, int id, int index) {
        if (!shouldTranslateRuntimeText()) return null;
        return repo.findArrayItem(res, id, index);
    }

    private String findExactText(CharSequence source) {
        if (!shouldTranslateRuntimeText()) return null;
        return repo.findExactText(source);
    }

    /**
     * Translate a {@link CharSequence} while preserving any spans (links, colours, styles) it
     * carries. A plain {@code String} replacement would silently strip them, so when the source
     * is {@link Spanned} the translated text is wrapped in a {@link SpannableString} and the
     * original spans are re-applied (clamped to the translated length).
     *
     * @return the translated CharSequence, or {@code null} when there is nothing to translate
     */
    private CharSequence translateSpanSafe(CharSequence source) {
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

    private String translateText(CharSequence source) {
        if (source == null || !shouldTranslateRuntimeText()) return null;
        return repo.translateText(source.toString());
    }

    private String translateText(String source) {
        return translateText((CharSequence) source);
    }

    // ── Settings injection ──

    private boolean hookNicoSettingsEntry(ClassLoader classLoader, ClassNameProvider provider) {
        Class<?> fragmentClass = findSettingFragmentClass(classLoader, provider);
        if (fragmentClass == null) {
            log(Log.WARN, TAG, "SettingFragment not found; settings entry will be retried");
            throw new IllegalStateException("SettingFragment not found");
        }
        Method onCreateView = findDeclaredOnCreateView(fragmentClass);
        if (onCreateView == null) {
            log(Log.WARN, TAG, "SettingFragment.onCreateView not found in " + fragmentClass.getName());
            throw new IllegalStateException("SettingFragment.onCreateView not found");
        }
        onCreateView.setAccessible(true);
        hook(onCreateView)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object result = chain.proceed();
                    Object fragment = chain.getThisObject();
                    if (fragmentClass.isInstance(fragment) && result instanceof View) {
                        View root = (View) result;
                        try {
                            config.refresh(root.getContext());
                            attachComposeSettingsEntry(root);
                            log(Log.INFO, TAG, "Settings entry view created: " + root.getClass().getName());
                        } catch (Throwable t) {
                            log(Log.WARN, TAG, "Settings entry injection failed after onCreateView", t);
                        }
                    } else {
                        log(Log.WARN, TAG, "SettingFragment.onCreateView returned " +
                                (result == null ? "null" : result.getClass().getName()));
                    }
                    return result;
                });

        // Some app versions defer/recreate the Compose content after onCreateView. Retry
        // from Fragment.onResume as a second independent attachment point.
        try {
            Method onResume = fragmentClass.getMethod("onResume");
            onResume.setAccessible(true);
            hook(onResume)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        Object fragment = chain.getThisObject();
                        if (fragmentClass.isInstance(fragment)) {
                            try {
                                Method getView = fragmentClass.getMethod("getView");
                                Object view = getView.invoke(fragment);
                                if (view instanceof View) {
                                    attachComposeSettingsEntry((View) view);
                                    log(Log.INFO, TAG, "Settings entry retried from Fragment.onResume");
                                }
                            } catch (Throwable t) {
                                log(Log.WARN, TAG, "Settings entry onResume retry failed", t);
                            }
                        }
                        return result;
                    });
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Could not install settings onResume fallback", t);
        }
        log(Log.INFO, TAG, "Settings entry hooks installed: " + fragmentClass.getName());
        return true;
    }

    /**
     * Compose fallback for the settings entry: overlay a small "NicoEnhance" button on the
     * Activity's content view while the settings screen is shown, and remove it again when the
     * screen is detached. Keeps the Compose tree untouched.
     */
    private void attachComposeSettingsEntry(View root) {
        Activity activity = findActivity(root.getContext());
        if (activity == null) {
            log(Log.WARN, TAG, "Settings entry skipped: no Activity found from root context " +
                    root.getContext().getClass().getName());
            return;
        }
        ViewGroup content = activity.findViewById(android.R.id.content);
        if (content == null) {
            log(Log.WARN, TAG, "Settings entry skipped: Activity content view not found");
            return;
        }
        Runnable add = () -> {
            // A posted callback may run after Fragment's root has detached. Do not leave
            // the overlay on the Activity content once the settings screen is gone.
            if (!root.isAttachedToWindow()) return;
            if (findTaggedView(content, SETTINGS_BUTTON_TAG) != null) return;
            Context ctx = root.getContext();
            if (ctx == null) return;
            View btn = createSettingsEntryButton(ctx);
            btn.setTag(SETTINGS_BUTTON_TAG);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 40), Gravity.BOTTOM | Gravity.END);
            lp.setMargins(0, 0, dp(ctx, 16), dp(ctx, 24));
            try {
                content.addView(btn, lp);
                log(Log.INFO, TAG, "NicoEnhance settings button attached to Activity content");
            } catch (Throwable t) {
                log(Log.WARN, TAG, "Settings button add failed", t);
            }
        };
        root.post(add);
        if (settingsEntryRoots.add(root)) {
            root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) { v.post(add); }
                @Override public void onViewDetachedFromWindow(View v) {
                    View btn = findTaggedView(content, SETTINGS_BUTTON_TAG);
                    if (btn != null) try { content.removeView(btn); } catch (Throwable t) { debugLog("settings button remove failed", t); }
                }
            });
        }
    }

    private Class<?> findSettingFragmentClass(ClassLoader classLoader, ClassNameProvider provider) {
        // The fully-qualified name is stable across niconico 9.x, so load it directly instead of
        // running a DexKit search. The old 設定/アカウント/ヘルプ fingerprints no longer exist in
        // 9.14.0 and always fell through to this same name anyway.
        Class<?> resolved = provider.get(SETTINGS_FRAGMENT_CLASS);
        if (resolved == null) {
            try {
                resolved = Class.forName(SETTINGS_FRAGMENT_CLASS, false, classLoader);
            } catch (Throwable ignored) {
                return null;
            }
        }
        return isFragmentSubclass(resolved) && findDeclaredOnCreateView(resolved) != null
                ? resolved : null;
    }

    private boolean isFragmentSubclass(Class<?> c) {
        Class<?> cur = c;
        while (cur != null) {
            String n = cur.getName();
            if ("androidx.fragment.app.Fragment".equals(n) || "android.app.Fragment".equals(n)) return true;
            cur = cur.getSuperclass();
        }
        return false;
    }

    private Method findDeclaredOnCreateView(Class<?> fragmentClass) {
        Class<?> current = fragmentClass;
        while (current != null && current != Object.class) {
            try {
                return current.getDeclaredMethod("onCreateView",
                        LayoutInflater.class, ViewGroup.class, Bundle.class);
            } catch (NoSuchMethodException ignored) {
                current = current.getSuperclass();
            }
        }
        return null;
    }

    private View createSettingsEntryButton(Context ctx) {
        TextView btn = new TextView(ctx);
        btn.setGravity(Gravity.CENTER);
        btn.setMinHeight(dp(ctx, 48));
        btn.setMinWidth(dp(ctx, 88));
        btn.setPadding(dp(ctx, 12), 0, dp(ctx, 12), 0);
        btn.setSingleLine(true);
        btn.setText(SETTINGS_ENTRY_TITLE + " 设置");
        btn.setTextSize(14);
        btn.setTextColor(0xFFFFFFFF);
        btn.setElevation(dp(ctx, 6));
        android.graphics.drawable.GradientDrawable buttonBackground =
                new android.graphics.drawable.GradientDrawable();
        buttonBackground.setColor(0xFF1769E0);
        buttonBackground.setCornerRadius(dp(ctx, 24));
        btn.setBackground(buttonBackground);
        btn.setClickable(true);
        btn.setFocusable(true);
        Drawable bg = resolveDrawable(ctx, android.R.attr.selectableItemBackgroundBorderless);
        // Keep the custom blue rounded background; use the theme drawable only for ripple feedback.
        if (bg != null) btn.setForeground(bg);
        btn.setOnClickListener(v -> showConfigDialog(v.getContext()));
        return btn;
    }

    // ── Config dialog ──

    /**
     * Backing state for a single configuration row. The dialog builds the matching view from
     * values rather than reading state straight out of {@link ModuleConfig} so the entries can
     * be reordered, grouped, or hidden without touching {@link #showConfigDialog}.
     */
    private static final class ConfigRow {
        final String title;
        final String summary;
        final boolean initial;
        boolean current;

        ConfigRow(String title, String summary, boolean initial) {
            this.title = title;
            this.summary = summary;
            this.initial = initial;
            this.current = initial;
        }
    }

    private void showConfigDialog(Context context) {
        config.refresh(context);
        LinkedHashMap<String, ArrayList<ConfigRow>> groups = new LinkedHashMap<>();
        groups.put(CONFIG_GROUP_TRANSLATION, new ArrayList<>(java.util.Arrays.asList(
                new ConfigRow(CONFIG_TRANSLATION_ENABLED, null,
                        config.isTranslationEnabled()),
                new ConfigRow(CONFIG_RUNTIME_TRANSLATION_TITLE, CONFIG_RUNTIME_TRANSLATION_SUMMARY,
                        config.isRuntimeTextTranslationSwitchEnabled()),
                new ConfigRow(CONFIG_WEBVIEW_TRANSLATION_TITLE, CONFIG_WEBVIEW_TRANSLATION_SUMMARY,
                        config.isWebViewTranslationSwitchEnabled())
        )));
        groups.put(CONFIG_GROUP_AD, new ArrayList<>(java.util.Arrays.asList(
                new ConfigRow(CONFIG_AD_REMOVAL_TITLE, CONFIG_AD_REMOVAL_SUMMARY,
                        config.isAdRemovalEnabled())
        )));
        groups.put(CONFIG_GROUP_PREMIUM, new ArrayList<>(java.util.Arrays.asList(
                new ConfigRow(CONFIG_PREMIUM_UNLOCK_TITLE, CONFIG_PREMIUM_UNLOCK_SUMMARY,
                        config.isPremiumUnlockEnabled())
        )));
        groups.put(CONFIG_GROUP_DEBUG, new ArrayList<>(java.util.Arrays.asList(
                new ConfigRow(CONFIG_DEBUG_LOG_TITLE, CONFIG_DEBUG_LOG_SUMMARY,
                        config.isDebugLogEnabled())
        )));

        android.widget.ScrollView scroll = new android.widget.ScrollView(context);
        scroll.setFillViewport(true);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        for (Map.Entry<String, ArrayList<ConfigRow>> entry : groups.entrySet()) {
            TextView groupTitle = new TextView(context);
            groupTitle.setText(entry.getKey());
            groupTitle.setTextSize(13);
            groupTitle.setTextColor(resolveColor(context, android.R.attr.textColorSecondary, 0xFF888888));
            groupTitle.setPadding(dp(context, 8), dp(context, 12), dp(context, 8), dp(context, 6));
            content.addView(groupTitle);

            for (ConfigRow row : entry.getValue()) {
                content.addView(createConfigRow(context, row));
            }
        }

        new AlertDialog.Builder(context)
                .setTitle(CONFIG_DIALOG_TITLE)
                .setView(scroll)
                .setNegativeButton(CONFIG_CANCEL, null)
                .setPositiveButton(CONFIG_SAVE, (dialog, which) -> {
                    config.save(context,
                            rowsValueOr(groups.get(CONFIG_GROUP_TRANSLATION), 0, true),
                            rowsValueOr(groups.get(CONFIG_GROUP_TRANSLATION), 1, true),
                            rowsValueOr(groups.get(CONFIG_GROUP_TRANSLATION), 2, true),
                            rowsValueOr(groups.get(CONFIG_GROUP_AD), 0, true),
                            rowsValueOr(groups.get(CONFIG_GROUP_DEBUG), 0, false),
                            rowsValueOr(groups.get(CONFIG_GROUP_PREMIUM), 0, true));
                    Toast.makeText(context, CONFIG_SAVED, Toast.LENGTH_LONG).show();
                })
                .show();
    }

    private boolean rowsValueOr(ArrayList<ConfigRow> rows, int index, boolean fallback) {
        if (rows == null || index >= rows.size()) return fallback;
        return rows.get(index).current;
    }

    private View createConfigRow(Context context, ConfigRow row) {
        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.HORIZONTAL);
        container.setGravity(Gravity.CENTER_VERTICAL);
        container.setPadding(dp(context, 12), dp(context, 10), dp(context, 8), dp(context, 10));
        container.setMinimumHeight(dp(context, 48));
        container.setClickable(true);
        container.setFocusable(true);
        Drawable bg = resolveDrawable(context, android.R.attr.selectableItemBackground);
        if (bg != null) container.setBackground(bg);

        LinearLayout labels = new LinearLayout(context);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(context);
        title.setText(row.title);
        title.setTextSize(15);
        title.setTextColor(resolveColor(context, android.R.attr.textColorPrimary, 0xFF222222));
        title.setSingleLine(true);
        labels.addView(title);

        if (row.summary != null) {
            TextView summary = new TextView(context);
            summary.setText(row.summary);
            summary.setTextSize(12);
            summary.setTextColor(resolveColor(context, android.R.attr.textColorSecondary, 0xFF888888));
            summary.setSingleLine(false);
            summary.setMaxLines(2);
            summary.setPadding(0, dp(context, 2), 0, 0);
            labels.addView(summary);
        }
        container.addView(labels);

        Switch s = new Switch(context);
        s.setChecked(row.current);
        s.setOnCheckedChangeListener((btn, checked) -> row.current = checked);
        container.addView(s);

        container.setOnClickListener(v -> s.toggle());
        return container;
    }

    // ── Ad removal ──

    private boolean hookAdRemoval(ClassNameProvider provider) {
        int count = 0;
        count += hookInAppAdFactory(provider);
        count += hookInAppAdController(provider);
        count += hookInAppAdViewClass(provider, "jp.nicovideo.android.ui.inappad.InAppAdMobView");
        count += hookInAppAdViewClass(provider, "jp.nicovideo.android.ui.inappad.InAppAdGenerationView");
        count += hookComposeAdBanner(provider);
        count += hookPlayerVideoAdView(provider);
        if (count > 0) {
            log(Log.INFO, TAG, "Ad removal hooks installed: " + count);
        } else {
            log(Log.WARN, TAG, "No ad removal hooks were installed");
        }
        return count > 0;
    }

    private int hookInAppAdFactory(ClassNameProvider provider) {
        int count = 0;
        Class<?> factoryClass = provider.get("bm.i", "oxInAppAd");
        if (factoryClass != null) {
            count += hookInAppAdFactoryMethods(factoryClass, "known");
        }
        if (count == 0 && provider.bridgeReady()) {
            count += hookInAppAdFactoryWithDexKit(provider);
        }
        return count;
    }

    private int hookInAppAdFactoryWithDexKit(ClassNameProvider provider) {
        int count = 0;
        List<Method> candidates = new ArrayList<>();
        try {
            addMethods(candidates, provider.findMethodsUsingStrings("adUnitId", "baseFrameSizeDp"));
            addMethods(candidates, provider.findMethodsUsingStrings("oxInAppAd"));
            for (Method m : candidates) {
                if (isInAppAdFactoryMethod(m)) count += hookInAppAdFactoryMethod(m, "dexkit");
            }
        } catch (Throwable t) {
            log(Log.WARN, TAG, "DexKit in-app ad factory search failed", t);
        }
        return count;
    }

    private int hookInAppAdFactoryMethods(Class<?> factoryClass, String source) {
        int count = 0;
        for (Method m : factoryClass.getDeclaredMethods()) {
            if (isInAppAdFactoryMethod(m)) count += hookInAppAdFactoryMethod(m, source);
        }
        return count;
    }

    private boolean isInAppAdFactoryMethod(Method m) {
        Class<?>[] pts = m.getParameterTypes();
        return pts.length > 0 && Context.class.isAssignableFrom(pts[0]) && isAdFacadeClass(m.getReturnType());
    }

    private boolean isAdFacadeClass(Class<?> candidate) {
        if (!candidate.isInterface()) return false;
        try { return View.class.isAssignableFrom(candidate.getMethod("getAdView").getReturnType()); }
        catch (NoSuchMethodException e) { return false; }
    }

    private int hookInAppAdFactoryMethod(Method method, String source) {
        method.setAccessible(true);
        try {
            hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Context ctx = (Context) chain.getArg(0);
                        if (!shouldRemoveAds(ctx)) return chain.proceed();
                        return createNoOpAdFacade(method.getReturnType(), ctx);
                    });
            return 1;
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Failed to hook in-app ad factory method", t);
            return 0;
        }
    }

    /**
     * {@code xf.l} (was {@code tf.l} in 9.9.0) is the NativeAd loader; its no-arg
     * {@code a()} (stop/destroy) and {@code e()} (load) methods are neutralised so the ad never
     * loads. In 9.14.0 it no longer owns a View, so the old {@code hideControllerContainer}
     * reflection on a no-arg {@code f()} was dead and has been removed.
     */
    private int hookInAppAdController(ClassNameProvider provider) {
        Class<?> ctrlClass = provider.get("xf.l", "adUnitId", "nativeAd");
        if (ctrlClass == null) return 0;
        int count = 0;
        for (String methodName : new String[]{"a", "e"}) {
            Method m = findNoArgVoidMethod(ctrlClass, methodName);
            if (m != null) count += hookAdControllerMethod(m);
        }
        if (count > 0) {
            log(Log.INFO, TAG, "Ad controller hooks on " + ctrlClass.getName() + ": " + count);
        }
        return count;
    }

    private int hookAdControllerMethod(Method method) {
        method.setAccessible(true);
        try {
            hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        if (!shouldRemoveAds(chain.getThisObject())) return chain.proceed();
                        return null;
                    });
            return 1;
        } catch (Throwable t) {
            debugLog("hookAdControllerMethod failed", t);
            return 0;
        }
    }

    private int hookInAppAdViewClass(ClassNameProvider provider, String className) {
        Class<?> adViewClass = provider.get(className);
        if (adViewClass == null) return 0;
        try {
            int count = 0;
            count += hookAdViewNoArgMethod(adViewClass, "start");
            count += hookAdViewNoArgMethod(adViewClass, "a");
            return count;
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Failed to hook ad view: " + className, t);
            return 0;
        }
    }

    private int hookAdViewNoArgMethod(Class<?> adViewClass, String methodName) {
        Method m = findNoArgVoidMethod(adViewClass, methodName);
        if (m == null) return 0;
        m.setAccessible(true);
        try {
            hook(m)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        if (!shouldRemoveAds(chain.getThisObject())) return chain.proceed();
                        hideAdView(chain.getThisObject());
                        return null;
                    });
            return 1;
        } catch (Throwable t) { log(Log.WARN, TAG, "Failed to hook ad view method", t); return 0; }
    }

    /**
     * {@code getMethod} only returns public methods, so obfuscated/no-visibility ad-view
     * methods named "start" / "a" were silently unhooked. Walk declared methods instead.
     */
    private static Method findNoArgVoidMethod(Class<?> clazz, String name) {
        Class<?> cur = clazz;
        while (cur != null && cur != Object.class) {
            for (Method m : cur.getDeclaredMethods()) {
                if (name.equals(m.getName()) && m.getParameterTypes().length == 0
                        && m.getReturnType() == Void.TYPE) {
                    return m;
                }
            }
            cur = cur.getSuperclass();
        }
        return null;
    }

    private int hookComposeAdBanner(ClassNameProvider provider) {
        return hookKnownComposeAdBanner(provider);
    }

    private int hookKnownComposeAdBanner(ClassNameProvider provider) {
        Class<?> containerClass = provider.get("qk.c", "AdBannerContainer");
        if (containerClass == null) return 0;
        try {
            int count = 0;
            for (Method m : containerClass.getDeclaredMethods()) {
                if (isComposableFunction(m)) count += hookComposeAdBannerMethod(m, "known");
            }
            return count;
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Failed to hook known Compose ad banner", t);
            return 0;
        }
    }

    private boolean isComposableFunction(Method m) {
        if (m == null || m.getReturnType() != Void.TYPE) return false;
        for (Class<?> pt : m.getParameterTypes()) {
            if ("androidx.compose.runtime.Composer".equals(pt.getName())) return true;
        }
        return false;
    }

    private int hookComposeAdBannerMethod(Method method, String source) {
        method.setAccessible(true);
        try {
            hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object adEntry = chain.getArgs().isEmpty() ? null : chain.getArg(0);
                        View adView = getAdEntryView(adEntry);
                        if (!shouldRemoveAds(adView != null ? adView : adEntry)) return chain.proceed();
                        hideAdView(adView);
                        stopAdEntry(adEntry);
                        return null;
                    });
            return 1;
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Failed to hook Compose ad banner method", t);
            return 0;
        }
    }

    private int hookPlayerVideoAdView(ClassNameProvider provider) {
        Class<?> playerAdClass = provider.get("jp.nicovideo.android.ui.player.panel.PlayerVideoAdvertisementView");
        if (playerAdClass == null) return 0;
        try {
            int count = 0;
            for (Method m : playerAdClass.getDeclaredMethods()) {
                if (("l".equals(m.getName()) && m.getParameterTypes().length == 0)
                        || ("n".equals(m.getName()) && m.getParameterTypes().length == 1)) {
                    count += hookPlayerVideoAdMethod(m);
                }
            }
            return count;
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Failed to hook player video ad", t);
            return 0;
        }
    }

    private int hookPlayerVideoAdMethod(Method method) {
        method.setAccessible(true);
        try {
            hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        if (!shouldRemoveAds(chain.getThisObject())) return chain.proceed();
                        hideAdView(chain.getThisObject());
                        if ("n".equals(method.getName())) invokePlayerVideoAdSkip(chain.getThisObject());
                        return null;
                    });
            return 1;
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Failed to hook player video ad method", t);
            return 0;
        }
    }

    // ── Ad helper methods ──

    private Object createNoOpAdFacade(Class<?> facadeClass, Context context) {
        View adView = createEmptyAdView(context);
        InvocationHandler handler = (proxy, method, args) -> {
            String name = method.getName();
            if ("getAdView".equals(name) && method.getParameterTypes().length == 0) return adView;
            if ("toString".equals(name)) return "NicoEnhanceNoOpAdFacade";
            if ("hashCode".equals(name)) return System.identityHashCode(proxy);
            if ("equals".equals(name)) return proxy == args[0];
            return defaultValue(method.getReturnType());
        };
        return Proxy.newProxyInstance(facadeClass.getClassLoader(), new Class<?>[]{facadeClass}, handler);
    }

    private View createEmptyAdView(Context context) {
        FrameLayout v = new FrameLayout(context);
        v.setVisibility(View.GONE);
        v.setMinimumWidth(0);
        v.setMinimumHeight(0);
        v.setLayoutParams(new ViewGroup.LayoutParams(0, 0));
        return v;
    }

    private Object defaultValue(Class<?> type) {
        if (type == Void.TYPE || !type.isPrimitive()) return null;
        if (type == Boolean.TYPE) return false;
        if (type == Character.TYPE) return (char) 0;
        if (type == Byte.TYPE) return (byte) 0;
        if (type == Short.TYPE) return (short) 0;
        if (type == Integer.TYPE) return 0;
        if (type == Long.TYPE) return 0L;
        if (type == Float.TYPE) return 0f;
        if (type == Double.TYPE) return 0d;
        return null;
    }

    private boolean shouldRemoveAds(Object source) {
        Context ctx = extractContext(source);
        if (ctx == null) ctx = currentActivity.get();
        if (ctx != null) config.refreshThrottled(ctx);
        else ensureConfigLoaded();
        return config.isAdRemovalEnabled();
    }

    private Context extractContext(Object source) {
        if (source instanceof Context) return (Context) source;
        if (source instanceof View) return ((View) source).getContext();
        return null;
    }

    private View getAdEntryView(Object adEntry) {
        if (adEntry == null) return null;
        Class<?> cls = adEntry.getClass();
        Context ctx = extractContext(adEntry);
        if (ctx == null) ctx = currentActivity.get();
        for (Method m : cls.getMethods()) {
            if (!"b".equals(m.getName())) continue;
            Class<?>[] pts = m.getParameterTypes();
            Object result;
            try {
                if (pts.length == 0) {
                    result = m.invoke(adEntry);
                } else if (pts.length >= 1 && Context.class.isAssignableFrom(pts[pts.length - 1]) && ctx != null) {
                    Object[] args = new Object[pts.length];
                    args[args.length - 1] = ctx;
                    for (int i = 0; i < args.length - 1; i++) args[i] = adEntry;
                    result = m.invoke(adEntry, args);
                } else {
                    continue;
                }
            } catch (Throwable t) {
                debugLog("getAdEntryView invoke failed", t);
                continue;
            }
            if (result instanceof View) return (View) result;
        }
        return null;
    }

    private void stopAdEntry(Object adEntry) {
        if (adEntry == null) return;
        try {
            adEntry.getClass().getMethod("h").invoke(adEntry);
        } catch (Throwable t) {
            debugLog("stopAdEntry failed", t);
        }
    }

    private void hideAdView(Object object) {
        if (!(object instanceof View)) return;
        View v = (View) object;
        v.setVisibility(View.GONE);
        v.setMinimumWidth(0);
        v.setMinimumHeight(0);
        ViewGroup.LayoutParams p = v.getLayoutParams();
        if (p != null) {
            p.width = 0;
            p.height = 0;
            v.setLayoutParams(p);
        }
        if (v instanceof ViewGroup) ((ViewGroup) v).removeAllViews();
    }

    private void invokePlayerVideoAdSkip(Object playerAdView) {
        Class<?> cur = playerAdView.getClass();
        while (cur != null) {
            for (Field f : cur.getDeclaredFields()) {
                Class<?> ft = f.getType();
                if (!ft.getName().startsWith("jp.nicovideo.android.ui.player.panel.PlayerVideoAdvertisementView$")) continue;
                try {
                    f.setAccessible(true);
                    Object listener = f.get(playerAdView);
                    if (listener == null) continue;
                    ft.getMethod("a").invoke(listener);
                    return;
                } catch (Throwable t) {
                    debugLog("invokePlayerVideoAdSkip failed", t);
                }
            }
            cur = cur.getSuperclass();
        }
    }

    // ── Premium unlock ──

    private boolean hookPremiumUnlock(ClassNameProvider provider) {
        int count = 0;
        count += hookNicoSessionGetter(provider);
        count += hookNicoSessionReturn(provider);
        count += hookSettingUiStatePremium(provider);
        count += hookDataModelPremiumWithDexKit(provider);
        if (count > 0) {
            log(Log.INFO, TAG, "Premium unlock hooks installed: " + count);
        } else {
            log(Log.WARN, TAG, "No premium unlock hooks were installed");
        }
        return count > 0;
    }

    private int hookNicoSessionGetter(ClassNameProvider provider) {
        try {
            Class<?> sessionClass = provider.get(
                    "jp.co.dwango.niconico.domain.user.NicoSession",
                    "isPremium");
            if (sessionClass == null) return 0;
            Method isPremium = sessionClass.getDeclaredMethod("isPremium");
            isPremium.setAccessible(true);
            hook(isPremium)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        if (!shouldUnlockPremium()) return chain.proceed();
                        return true;
                    });
            return 1;
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Failed to hook NicoSession.isPremium", t);
            return 0;
        }
    }

    private int hookNicoSessionReturn(ClassNameProvider provider) {
        try {
            Class<?> sessionClass = provider.get(
                    "jp.co.dwango.niconico.domain.user.NicoSession",
                    "isPremium");
            if (sessionClass == null) return 0;
            int count = 0;
            for (Method m : sessionClass.getDeclaredMethods()) {
                if (m.getReturnType() != sessionClass || m.getParameterTypes().length != 0) continue;
                m.setAccessible(true);
                hook(m)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object result = chain.proceed();
                            if (!shouldUnlockPremium() || result == null) return result;
                            forcePremiumField(result);
                            return result;
                        });
                count++;
            }
            return count;
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Failed to hook NicoSession return methods", t);
            return 0;
        }
    }

    private void forcePremiumField(Object nicoSession) {
        try {
            Field f = nicoSession.getClass().getDeclaredField("isPremium");
            f.setAccessible(true);
            makeFieldModifiable(f);
            f.setBoolean(nicoSession, true);
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Failed to force isPremium field on NicoSession", t);
        }
    }

    private void makeFieldModifiable(Field field) {
        try {
            Field af = Field.class.getDeclaredField("accessFlags");
            af.setAccessible(true);
            af.setInt(field, field.getModifiers() & ~0x10);
        } catch (NoSuchFieldException e) {
            try {
                Field mf = Field.class.getDeclaredField("modifiers");
                mf.setAccessible(true);
                mf.setInt(field, field.getModifiers() & ~0x10);
            } catch (Throwable t) {
                debugLog("makeFieldModifiable modifiers failed", t);
            }
        } catch (Throwable t) {
            debugLog("makeFieldModifiable accessFlags failed", t);
        }
    }

    private int hookSettingUiStatePremium(ClassNameProvider provider) {
        int count = 0;
        Class<?> uiStateClass = provider.get("pp.z1", "isPremium", "premiumExpirationDateText");
        if (uiStateClass == null) return 0;
        try {
            for (Method m : uiStateClass.getDeclaredMethods()) {
                if (m.getReturnType() != Boolean.TYPE || m.getParameterTypes().length != 0) continue;
                if ("e".equals(m.getName())) {
                    m.setAccessible(true);
                    hook(m)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                if (!shouldUnlockPremium()) return chain.proceed();
                                return true;
                            });
                    count++;
                    break;
                }
            }
            if (count == 0) {
                // This is a single, targeted UI-state class whose premium getter historically
                // had a short obfuscated name ("e"); hooking every boolean getter here is safe.
                count += hookBooleanGettersOnClass(uiStateClass, false);
            }
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Failed to hook " + uiStateClass.getName() + " premium getter", t);
        }
        return count;
    }

    private int hookDataModelPremiumWithDexKit(ClassNameProvider provider) {
        if (!provider.bridgeReady()) return 0;
        int count = 0;
        try {
            List<Class<?>> candidates = provider.findClassesUsingStrings("isPremium");
            for (Class<?> clazz : candidates) {
                count += hookBooleanGettersOnClass(clazz, true);
            }
        } catch (Throwable t) {
            log(Log.WARN, TAG, "DexKit failed to find premium data models", t);
        }
        return count;
    }

    private int hookBooleanGettersOnClass(Class<?> clazz, boolean onlyPremiumNames) {
        int count = 0;
        for (Method m : clazz.getDeclaredMethods()) {
            if (m.getReturnType() != Boolean.TYPE || m.getParameterTypes().length != 0) continue;
            String n = m.getName();
            if ("equals".equals(n) || "hashCode".equals(n) || "toString".equals(n)) continue;
            if (m.getDeclaringClass().equals(Object.class)) continue;
            // Only force getters that are plausibly premium-related. Blanket-hooking every
            // boolean getter on a DexKit sweep forces unrelated flags (isEnabled, isNetworkOK,
            // isInitialized, ...) to true and breaks app behaviour.
            if (onlyPremiumNames && !n.toLowerCase(Locale.ROOT).contains("premium")) continue;
            m.setAccessible(true);
            try {
                hook(m)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            if (!shouldUnlockPremium()) return chain.proceed();
                            return true;
                        });
                count++;
            } catch (Throwable t) {
                debugLog("hookBooleanGettersOnClass " + m.getName() + " failed", t);
            }
        }
        return count;
    }

    private boolean shouldUnlockPremium() {
        ensureConfigLoaded();
        return config.isPremiumUnlockEnabled();
    }

    // ── WebView translation helpers ──

    private boolean loadTranslatedLocalAsset(WebView webView, String url) {
        config.refresh(webView.getContext());
        if (!shouldTranslateWebContent()) return false;
        if (COPYRIGHT_ASSET_URL.equals(url)) {
            String html = "<!DOCTYPE html>"
                    + "<html><head>"
                    + "<meta http-equiv=\"Content-Type\" content=\"text/html; charset=UTF-8\" />"
                    + "<meta http-equiv=\"Content-Script-Type\" content=\"text/javascript\" />"
                    + "<title>niconico | 版权信息</title>"
                    + "<link rel=\"stylesheet\" href=\"style.css\" type=\"text/css\" />"
                    + "<meta name=\"viewport\" content=\"width=device-width, user-scalable=no, initial-scale=1.0, maximum-scale=1.0\" />"
                    + "</head><body><div id=\"content\">"
                    + "<span style=\"color:#0099ff; font-size:18px\"><strong>版权信息</strong></span>"
                    + "<div class=\"contentBlock\"><p>niconico (niconico 动画 / niconico 直播)</p>"
                    + "<p>(C) DWANGO Co., Ltd.</p></div>"
                    + "</div></body></html>";
            webView.loadDataWithBaseURL(COPYRIGHT_BASE_URL, html, "text/html", "UTF-8", null);
            return true;
        }
        if (SUPPORTER_RENDERER_ASSET_URL.equals(url)) return loadTranslatedSupporterRenderer(webView);
        return false;
    }

    private boolean loadTranslatedSupporterRenderer(WebView webView) {
        try {
            String script = translateSupporterRendererScript(readTargetAsset(webView, SUPPORTER_RENDERER_SCRIPT_ASSET));
            String html = "<!DOCTYPE html>"
                    + "<html><head>"
                    + "<link rel=\"stylesheet\" href=\"./index.css\">"
                    + "</head><body><div id=\"app\" width=\"1280\" height=\"720\"></div>"
                    + "<script>" + script.replace("</script", "<\\/script") + "</script>"
                    + "</body></html>";
            webView.loadDataWithBaseURL(SUPPORTER_RENDERER_BASE_URL, html, "text/html", "UTF-8", null);
            return true;
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Failed to load translated supporter renderer", t);
            return false;
        }
    }

    private String readTargetAsset(WebView webView, String path) throws Exception {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                webView.getContext().getAssets().open(path), StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[4096];
            int read;
            while ((read = r.read(buf)) != -1) sb.append(buf, 0, read);
            return sb.toString();
        }
    }

    private String translateSupporterRendererScript(String script) {
        return script
                .replace("\"ja-jp\":\"提　供\"", "\"ja-jp\":\"赞　助\"")
                .replace("\"zh-tw\":\"贊　助\"", "\"zh-tw\":\"赞　助\"")
                .replace("\"左側サイドバナー\"", "\"左侧边栏横幅\"")
                .replace("\"右側サイドバナー\"", "\"右侧边栏横幅\"")
                .replace("\"ready()が完了していません\"", "\"ready() 尚未完成\"");
    }

    private String translateWebContent(String data) {
        if (data == null || !shouldTranslateWebContent()) return null;
        return repo.translateText(data);
    }

    private boolean shouldTranslateWebContent() {
        ensureConfigLoaded();
        return config.isWebViewTranslationEnabled();
    }

    // ── Compose text hooks ──

    private boolean hookComposeTextMethods(ClassLoader classLoader) {
        int count = 0;
        count += hookComposeTextClass(classLoader, "androidx.compose.material3.TextKt");
        count += hookComposeTextClass(classLoader, "androidx.compose.material.TextKt");
        count += hookComposeTextClass(classLoader, "androidx.compose.foundation.text.BasicTextKt");
        return count > 0;
    }

    private int hookComposeTextClass(ClassLoader classLoader, String className) {
        try {
            Class<?> textClass = Class.forName(className, false, classLoader);
            Method[] methods = textClass.getDeclaredMethods();
            int count = 0;
            for (Method m : methods) {
                Class<?>[] pts = m.getParameterTypes();
                if (pts.length == 0 || pts[0] != String.class) continue;
                try {
                    hook(m)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                String translated = translateText((String) chain.getArg(0));
                                if (translated == null) return chain.proceed();
                                Object[] args = chain.getArgs().toArray();
                                args[0] = translated;
                                return chain.proceed(args);
                            });
                    count++;
                } catch (Throwable t) {
                    debugLog("hookComposeTextClass method " + m.getName() + " failed", t);
                }
            }
            if (count > 0) log(Log.INFO, TAG, "Compose text hooks for " + className + ": " + count);
            return count;
        } catch (ClassNotFoundException t) {
            debugLog("hookComposeTextClass class not found: " + className, t);
            return 0;
        }
    }

    // ── Preference hooks ──

    private boolean hookPreferenceMethods(ClassLoader classLoader) {
        final Class<?> prefClass;
        final Method getContext;
        try {
            prefClass = Class.forName("androidx.preference.Preference", false, classLoader);
            getContext = prefClass.getMethod("getContext");
        } catch (ClassNotFoundException | NoSuchMethodException e) {
            debugLog("Preference API not available yet; will retry", e);
            return false;
        }

        int installed = 0;
        if (tryInstallPreferenceHook("setTitle", () -> hookPreferenceTextSetter(prefClass, "setTitle"))) installed++;
        if (tryInstallPreferenceHook("setSummary", () -> hookPreferenceTextSetter(prefClass, "setSummary"))) installed++;
        if (tryInstallPreferenceHook("getTitle", () -> hookPreferenceTextGetter(prefClass, "getTitle"))) installed++;
        if (tryInstallPreferenceHook("getSummary", () -> hookPreferenceTextGetter(prefClass, "getSummary"))) installed++;
        if (tryInstallPreferenceHook("setTitle(resource)", () -> hookPreferenceResourceSetter(prefClass, getContext, "setTitle"))) installed++;
        if (tryInstallPreferenceHook("setSummary(resource)", () -> hookPreferenceResourceSetter(prefClass, getContext, "setSummary"))) installed++;

        if (installed == 0) {
            log(Log.WARN, TAG, "No compatible Preference methods were hooked; keeping group retryable");
            return false;
        }

        // Install optional bind/dialog/list hooks only after at least one core Preference hook
        // succeeded, so a zero-success retry cannot duplicate their interceptors.
        hookPreferenceBindViewHolder(classLoader, prefClass);
        hookDialogPreferenceMethods(classLoader);
        hookListPreferenceMethods(classLoader);
        log(Log.INFO, TAG, "Preference translation hooks installed: " + installed);
        return true;
    }

    private boolean tryInstallPreferenceHook(String name, HookInstaller installer) {
        try {
            installer.install();
            return true;
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Failed to install Preference hook " + name, t);
            return false;
        }
    }

    private void hookPreferenceTextSetter(Class<?> prefClass, String methodName) throws NoSuchMethodException {
        Method m = prefClass.getMethod(methodName, CharSequence.class);
        hook(m)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    String t = findExactText((CharSequence) chain.getArg(0));
                    return t != null ? chain.proceed(new Object[]{t}) : chain.proceed();
                });
    }

    private void hookPreferenceTextGetter(Class<?> prefClass, String methodName) throws NoSuchMethodException {
        Method m = prefClass.getMethod(methodName);
        hook(m)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object r = chain.proceed();
                    return r instanceof String ? translateResult((String) r) : r;
                });
    }

    private void hookPreferenceBindViewHolder(ClassLoader classLoader, Class<?> prefClass) {
        try {
            Class<?> holderClass = Class.forName("androidx.preference.PreferenceViewHolder", false, classLoader);
            Field itemView = Class.forName("androidx.recyclerview.widget.RecyclerView$ViewHolder", false, classLoader)
                    .getField("itemView");
            Method m = prefClass.getMethod("onBindViewHolder", holderClass);
            hook(m)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object r = chain.proceed();
                        translateViewTree((View) itemView.get(chain.getArg(0)));
                        return r;
                    });
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Failed to hook Preference.onBindViewHolder", t);
        }
    }

    private void hookPreferenceResourceSetter(Class<?> prefClass, Method getContext, String methodName) throws NoSuchMethodException {
        Method resMethod = prefClass.getMethod(methodName, int.class);
        Method textMethod = prefClass.getMethod(methodName, CharSequence.class);
        hook(resMethod)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Context ctx = (Context) getContext.invoke(chain.getThisObject());
                    String t = findString(ctx.getResources(), (Integer) chain.getArg(0));
                    if (t == null) return chain.proceed();
                    textMethod.invoke(chain.getThisObject(), t);
                    return null;
                });
    }

    private void hookDialogPreferenceMethods(ClassLoader classLoader) {
        hookPreferenceSubclassTextSetter(classLoader, "androidx.preference.DialogPreference", "setDialogTitle");
        hookPreferenceSubclassTextSetter(classLoader, "androidx.preference.DialogPreference", "setDialogMessage");
        hookPreferenceSubclassTextSetter(classLoader, "androidx.preference.DialogPreference", "setPositiveButtonText");
        hookPreferenceSubclassTextSetter(classLoader, "androidx.preference.DialogPreference", "setNegativeButtonText");
        hookPreferenceSubclassResourceSetter(classLoader, "androidx.preference.DialogPreference", "setDialogTitle");
        hookPreferenceSubclassResourceSetter(classLoader, "androidx.preference.DialogPreference", "setDialogMessage");
        hookPreferenceSubclassResourceSetter(classLoader, "androidx.preference.DialogPreference", "setPositiveButtonText");
        hookPreferenceSubclassResourceSetter(classLoader, "androidx.preference.DialogPreference", "setNegativeButtonText");
    }

    private void hookListPreferenceMethods(ClassLoader classLoader) {
        hookPreferenceEntriesSetter(classLoader, "androidx.preference.ListPreference");
        hookPreferenceEntriesSetter(classLoader, "androidx.preference.MultiSelectListPreference");
        hookPreferenceSubclassTextGetter(classLoader, "androidx.preference.ListPreference", "getEntry");
    }

    private void hookPreferenceSubclassTextGetter(ClassLoader classLoader, String className, String methodName) {
        try {
            Class<?> c = Class.forName(className, false, classLoader);
            Method m = c.getMethod(methodName);
            hook(m)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object r = chain.proceed();
                        return r instanceof String ? translateResult((String) r) : r;
                    });
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Failed to hook " + className + "." + methodName, t);
        }
    }

    private void hookPreferenceSubclassTextSetter(ClassLoader classLoader, String className, String methodName) {
        try {
            Class<?> c = Class.forName(className, false, classLoader);
            Method m = c.getMethod(methodName, CharSequence.class);
            hook(m)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        String t = findExactText((CharSequence) chain.getArg(0));
                        return t != null ? chain.proceed(new Object[]{t}) : chain.proceed();
                    });
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Failed to hook " + className + "." + methodName, t);
        }
    }

    private void hookPreferenceSubclassResourceSetter(ClassLoader classLoader, String className, String methodName) {
        try {
            Class<?> c = Class.forName(className, false, classLoader);
            Method getContext = c.getMethod("getContext");
            Method resMethod = c.getMethod(methodName, int.class);
            Method textMethod = c.getMethod(methodName, CharSequence.class);
            hook(resMethod)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Context ctx = (Context) getContext.invoke(chain.getThisObject());
                        String t = findString(ctx.getResources(), (Integer) chain.getArg(0));
                        if (t == null) return chain.proceed();
                        textMethod.invoke(chain.getThisObject(), t);
                        return null;
                    });
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Failed to hook " + className + "." + methodName + " resource", t);
        }
    }

    private void hookPreferenceEntriesSetter(ClassLoader classLoader, String className) {
        try {
            Class<?> c = Class.forName(className, false, classLoader);
            Method setEntries = c.getMethod("setEntries", CharSequence[].class);
            hook(setEntries)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        CharSequence[] translated = translateTextArray((CharSequence[]) chain.getArg(0));
                        if (translated == chain.getArg(0)) return chain.proceed();
                        return chain.proceed(new Object[]{translated});
                    });
            Method getContext = c.getMethod("getContext");
            Method setEntriesRes = c.getMethod("setEntries", int.class);
            hook(setEntriesRes)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Context ctx = (Context) getContext.invoke(chain.getThisObject());
                        CharSequence[] original = ctx.getResources().getTextArray((Integer) chain.getArg(0));
                        CharSequence[] translated = translateTextArray(original);
                        if (translated == original) return chain.proceed();
                        setEntries.invoke(chain.getThisObject(), new Object[]{translated});
                        return null;
                    });
        } catch (Throwable t) {
            log(Log.WARN, TAG, "Failed to hook " + className + ".setEntries", t);
        }
    }

    private CharSequence[] translateTextArray(CharSequence[] original) {
        if (original == null) return null;
        CharSequence[] translated = Arrays.copyOf(original, original.length);
        boolean changed = false;
        for (int i = 0; i < translated.length; i++) {
            String item = translateText(original[i]);
            if (item != null) { translated[i] = item; changed = true; }
        }
        return changed ? translated : original;
    }

    private String translateResult(String result) {
        String t = translateText(result);
        return t != null ? t : result;
    }

    // ── Common helpers ──

    private void addMethods(List<Method> target, List<Method> source) {
        for (Method m : source) {
            if (!target.contains(m)) target.add(m);
        }
    }

    private int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private int resolveColor(Context context, int attr, int fallback) {
        TypedValue tv = new TypedValue();
        if (!context.getTheme().resolveAttribute(attr, tv, true)) return fallback;
        if (tv.resourceId != 0) {
            try { return context.getColor(tv.resourceId); } catch (Throwable ignored) { return fallback; }
        }
        return tv.data;
    }

    private Drawable resolveDrawable(Context context, int attr) {
        TypedValue tv = new TypedValue();
        if (!context.getTheme().resolveAttribute(attr, tv, true) || tv.resourceId == 0) return null;
        try { return context.getDrawable(tv.resourceId); } catch (Throwable ignored) { return null; }
    }

    private Activity findActivity(Context context) {
        Context cur = context;
        while (cur instanceof ContextWrapper) {
            if (cur instanceof Activity) return (Activity) cur;
            cur = ((ContextWrapper) cur).getBaseContext();
        }
        return cur instanceof Activity ? (Activity) cur : null;
    }

    private View findTaggedView(View view, Object tag) {
        if (tag.equals(view.getTag())) return view;
        if (!(view instanceof ViewGroup)) return null;
        ViewGroup g = (ViewGroup) view;
        for (int i = 0; i < g.getChildCount(); i++) {
            View found = findTaggedView(g.getChildAt(i), tag);
            if (found != null) return found;
        }
        return null;
    }

    private void debugLog(String msg, Throwable t) {
        ensureConfigLoaded();
        if (config.isDebugLogEnabled()) {
            log(Log.DEBUG, TAG, msg, t);
        }
    }

    private void ensureConfigLoaded() {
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

    private boolean shouldTranslateRuntimeText() {
        ensureConfigLoaded();
        return config.isRuntimeTextTranslationEnabled();
    }

    // ── Translation helpers (existing) ──

    private String[] translateStringArray(Resources res, int id, String[] orig) {
        String[] r = Arrays.copyOf(orig, orig.length);
        boolean changed = false;
        for (int i = 0; i < r.length; i++) {
            String item = findArrayItem(res, id, i);
            if (item == null) item = translateText(orig[i]);
            if (item != null) { r[i] = item; changed = true; }
        }
        return changed ? r : orig;
    }

    private CharSequence[] translateCharArray(Resources res, int id, CharSequence[] orig) {
        CharSequence[] r = Arrays.copyOf(orig, orig.length);
        boolean changed = false;
        for (int i = 0; i < r.length; i++) {
            String item = findArrayItem(res, id, i);
            if (item == null) item = translateText(orig[i].toString());
            if (item != null) { r[i] = item; changed = true; }
        }
        return changed ? r : orig;
    }

    /**
     * Translate a view and its descendants. Used by the unconditional walks (Activity
     * {@code onResume}, Preference binding), which must stay repeatable so a config toggle can
     * re-translate already-visible text.
     */
    private void translateViewTree(View view) {
        translateViewTree(view, 0);
    }

    private void translateViewTree(View view, int depth) {
        if (view == null || depth > MAX_VIEW_DEPTH) return;
        translateView(view);
        if (view instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) view;
            for (int i = 0; i < g.getChildCount(); i++) translateViewTree(g.getChildAt(i), depth + 1);
        }
    }

    /**
     * {@code onAttachedToWindow} fires for every view top-down, so an unconditional walk here
     * would re-translate each subtree once per ancestor (O(n·depth)). Marking visited views
     * keeps the whole attach pass O(n); later text changes are still handled by the setText
     * hooks, and the {@code onResume} walk remains unconditional.
     */
    private void translateAttachedTree(View view) {
        if (view == null || !translatedSubtrees.add(view)) return;
        translateView(view);
        if (view instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) view;
            for (int i = 0; i < g.getChildCount(); i++) translateAttachedTree(g.getChildAt(i));
        }
    }

    private void translateView(View view) {
        String cd = findExactText(view.getContentDescription());
        if (cd != null) view.setContentDescription(cd);
        if (view instanceof TextView) {
            TextView tv = (TextView) view;
            String t = findExactText(tv.getText());
            if (t != null) tv.setText(t);
            String h = findExactText(tv.getHint());
            if (h != null) tv.setHint(h);
        }
    }
}
