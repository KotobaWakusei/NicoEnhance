package io.github.nicoenhance.hooks;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import io.github.libxposed.api.XposedInterface;
import io.github.nicoenhance.ClassNameProvider;

/**
 * Hook family that removes niconico's advertisements.
 *
 * <p>Two layers: per-view removal (in-app ad views, the Compose ad banner, the player's video
 * ad) and a catch-all that suppresses {@code Activity.startActivity} calls aimed at a bundled
 * ad SDK. The catch-all covers the long tail of ad-network entry points the per-view hooks do
 * not know about.</p>
 */
public final class AdRemovalHooks {

    /**
     * Package-name prefixes for third-party ad SDKs that niconico bundles. Any
     * {@link Intent} resolved against a class inside these packages is a pure-play ad landing
     * and is suppressed before niconico even starts the target Activity.
     * Ad SDKs that bundle their own Activity hosts are matched by {@code startsWith}; a new
     * SDK only needs to be appended to this list.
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

    /**
     * One-shot guard for the Activity-level ad block.
     *
     * <p>Originally a {@code static volatile} field on the god class; it is now per-instance
     * state on this hook family. The module instance is a process singleton, so the
     * "install at most once" semantics are unchanged, and the flag can no longer be observed
     * half-initialised across classes.</p>
     */
    private volatile boolean adActivityBlockHookInstalled;

    private static final Method[] EMPTY_METHODS = new Method[0];
    private static final Field[] EMPTY_FIELDS = new Field[0];

    /**
     * Reflective lookups cached per concrete class. The Compose ad banner is recomposed many
     * times per second, and {@code getAdEntryView()} / {@code stopAdEntry()} used to run
     * {@code Class.getMethods()} / {@code getMethod()} on every call.
     */
    private final ConcurrentMap<Class<?>, Method[]> adEntryViewMethods = new ConcurrentHashMap<>();
    private final ConcurrentMap<Class<?>, Method[]> stopMethods = new ConcurrentHashMap<>();
    private final ConcurrentMap<Class<?>, Field[]> skipListenerFields = new ConcurrentHashMap<>();

    private final HookContext ctx;

    public AdRemovalHooks(HookContext ctx) {
        this.ctx = ctx;
    }

    /**
     * Install every ad-removal hook.
     *
     * @return true when at least one hook was installed
     */
    public boolean hookAdRemoval(ClassNameProvider provider) {
        int count = 0;
        count += hookInAppAdFactory(provider);
        count += hookInAppAdController(provider);
        count += hookInAppAdViewClass(provider, "jp.nicovideo.android.ui.inappad.InAppAdMobView");
        count += hookInAppAdViewClass(provider, "jp.nicovideo.android.ui.inappad.InAppAdGenerationView");
        count += hookKnownComposeAdBanner(provider);
        count += hookPlayerVideoAdView(provider);
        // The Activity-level catch-all was written but never wired into hookAdRemoval(), so
        // ad-SDK landing activities were not actually being blocked. Install it here, but do
        // not count it towards the return value: the group must stay retryable when every
        // version-specific hook missed (the catch-all alone cannot hide in-page ad views).
        boolean activityBlockInstalled = installAdActivityBlockHook();
        int total = count + (activityBlockInstalled ? 1 : 0);
        if (total > 0) {
            ctx.log(android.util.Log.INFO, HookContext.TAG, "Ad removal hooks installed: " + total);
        } else {
            ctx.log(android.util.Log.WARN, HookContext.TAG, "No ad removal hooks were installed");
        }
        return count > 0;
    }

    // ── in-app ad factory ──────────────────────────────────────────────────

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
            CommonHooks.addMethods(candidates, provider.findMethodsUsingStrings("adUnitId", "baseFrameSizeDp"));
            CommonHooks.addMethods(candidates, provider.findMethodsUsingStrings("oxInAppAd"));
            for (Method m : candidates) {
                if (isInAppAdFactoryMethod(m)) count += hookInAppAdFactoryMethod(m, "dexkit");
            }
        } catch (Throwable t) {
            ctx.log(android.util.Log.WARN, HookContext.TAG, "DexKit in-app ad factory search failed", t);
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
            ctx.hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Context ctx = (Context) chain.getArg(0);
                        if (!shouldRemoveAds(ctx)) return chain.proceed();
                        return createNoOpAdFacade(method.getReturnType(), ctx);
                    });
            return 1;
        } catch (Throwable t) {
            ctx.log(android.util.Log.WARN, HookContext.TAG, "Failed to hook in-app ad factory method", t);
            return 0;
        }
    }

    // ── native ad controller ───────────────────────────────────────────────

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
            ctx.log(android.util.Log.INFO, HookContext.TAG, "Ad controller hooks on " + ctrlClass.getName() + ": " + count);
        }
        return count;
    }

    private int hookAdControllerMethod(Method method) {
        method.setAccessible(true);
        try {
            ctx.hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        if (!shouldRemoveAds(chain.getThisObject())) return chain.proceed();
                        return null;
                    });
            return 1;
        } catch (Throwable t) {
            ctx.debugLog("hookAdControllerMethod failed", t);
            return 0;
        }
    }

    // ── ad views ───────────────────────────────────────────────────────────

    private int hookInAppAdViewClass(ClassNameProvider provider, String className) {
        Class<?> adViewClass = provider.get(className);
        if (adViewClass == null) return 0;
        try {
            int count = 0;
            count += hookAdViewNoArgMethod(adViewClass, "start");
            count += hookAdViewNoArgMethod(adViewClass, "a");
            return count;
        } catch (Throwable t) {
            ctx.log(android.util.Log.WARN, HookContext.TAG, "Failed to hook ad view: " + className, t);
            return 0;
        }
    }

    private int hookAdViewNoArgMethod(Class<?> adViewClass, String methodName) {
        Method m = findNoArgVoidMethod(adViewClass, methodName);
        if (m == null) return 0;
        m.setAccessible(true);
        try {
            ctx.hook(m)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        if (!shouldRemoveAds(chain.getThisObject())) return chain.proceed();
                        hideAdView(chain.getThisObject());
                        return null;
                    });
            return 1;
        } catch (Throwable t) { ctx.log(android.util.Log.WARN, HookContext.TAG, "Failed to hook ad view method", t); return 0; }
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

    // ── Compose ad banner ──────────────────────────────────────────────────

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
            ctx.log(android.util.Log.WARN, HookContext.TAG, "Failed to hook known Compose ad banner", t);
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
            ctx.hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object adEntry = chain.getArgs().isEmpty() ? null : chain.getArg(0);
                        // Check the switch first: getAdEntryView() invokes a reflective method on
                        // every recomposition, which is pure waste when ad removal is off.
                        if (!shouldRemoveAds(adEntry)) return chain.proceed();
                        View adView = getAdEntryView(adEntry);
                        hideAdView(adView);
                        stopAdEntry(adEntry);
                        return null;
                    });
            return 1;
        } catch (Throwable t) {
            ctx.log(android.util.Log.WARN, HookContext.TAG, "Failed to hook Compose ad banner method", t);
            return 0;
        }
    }

    // ── player video ad ────────────────────────────────────────────────────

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
            ctx.log(android.util.Log.WARN, HookContext.TAG, "Failed to hook player video ad", t);
            return 0;
        }
    }

    private int hookPlayerVideoAdMethod(Method method) {
        method.setAccessible(true);
        final boolean skip = "n".equals(method.getName());
        try {
            ctx.hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        if (!shouldRemoveAds(chain.getThisObject())) return chain.proceed();
                        hideAdView(chain.getThisObject());
                        if (skip) invokePlayerVideoAdSkip(chain.getThisObject());
                        return null;
                    });
            return 1;
        } catch (Throwable t) {
            ctx.log(android.util.Log.WARN, HookContext.TAG, "Failed to hook player video ad method", t);
            return 0;
        }
    }

    // ── Activity-level ad block ────────────────────────────────────────────

    /**
     * Block {@code Activity#startActivity} calls that target a bundled ad-SDK Activity.
     * Catches the long tail of ad-network entry points not covered by the per-view
     * removal hooks. Best-effort: reflection-induced launches may still slip through,
     * but the visible ads from ByteDance / Fluct / Five / PubMatic / InMobi / Google Ads
     * are routed through these SDK Activity hosts and are blocked here.
     */
    public boolean installAdActivityBlockHook() {
        if (adActivityBlockHookInstalled) return true;
        synchronized (this) {
            if (adActivityBlockHookInstalled) return true;
            try {
                Method m = android.app.Activity.class.getDeclaredMethod("startActivity", Intent.class);
                m.setAccessible(true);
                ctx.hook(m).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Intent intent = (Intent) chain.getArg(0);
                            if (intent == null || !isAdSdkTarget(intent)) return chain.proceed();
                            // Config is only consulted for the rare ad-SDK intents, and that
                            // read is throttled so this global startActivity hook stays cheap.
                            android.app.Activity active = ctx.currentActivity();
                            if (active != null) {
                                ctx.refreshConfigThrottled(active);
                            } else {
                                ctx.ensureConfigLoaded();
                            }
                            if (!ctx.isAdRemovalEnabled()) return chain.proceed();
                            return null;
                        });
                adActivityBlockHookInstalled = true;
                ctx.log(android.util.Log.INFO, HookContext.TAG, "Ad-SDK Activity start hook installed");
                return true;
            } catch (Throwable t) {
                ctx.log(android.util.Log.WARN, HookContext.TAG, "Failed to install ad-SDK Activity start hook", t);
                return false;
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

    // ── ad helper methods ──────────────────────────────────────────────────

    private Object createNoOpAdFacade(Class<?> facadeClass, Context context) {
        View adView = createEmptyAdView(context);
        InvocationHandler handler = (proxy, method, args) -> {
            String name = method.getName();
            if ("getAdView".equals(name) && method.getParameterTypes().length == 0) return adView;
            if ("toString".equals(name)) return "NicoEnhanceNoOpAdFacade";
            if ("hashCode".equals(name)) return System.identityHashCode(proxy);
            if ("equals".equals(name)) return proxy == args[0];
            return CommonHooks.defaultValue(method.getReturnType());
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

    private boolean shouldRemoveAds(Object source) {
        Context ctx = extractContext(source);
        if (ctx == null) ctx = this.ctx.currentActivity();
        if (ctx != null) this.ctx.refreshConfigThrottled(ctx);
        else this.ctx.ensureConfigLoaded();
        return this.ctx.isAdRemovalEnabled();
    }

    private Context extractContext(Object source) {
        if (source instanceof Context) return (Context) source;
        if (source instanceof View) return ((View) source).getContext();
        return null;
    }

    private View getAdEntryView(Object adEntry) {
        if (adEntry == null) return null;
        Context ctx = extractContext(adEntry);
        if (ctx == null) ctx = this.ctx.currentActivity();
        Method[] candidates = adEntryViewMethods.computeIfAbsent(
                adEntry.getClass(), AdRemovalHooks::findAdEntryViewMethods);
        for (Method m : candidates) {
            Class<?>[] pts = m.getParameterTypes();
            Object result;
            try {
                if (pts.length == 0) {
                    result = m.invoke(adEntry);
                } else if (ctx != null) {
                    Object[] args = new Object[pts.length];
                    args[args.length - 1] = ctx;
                    for (int i = 0; i < args.length - 1; i++) args[i] = adEntry;
                    result = m.invoke(adEntry, args);
                } else {
                    continue;
                }
            } catch (Throwable t) {
                this.ctx.debugLog("getAdEntryView invoke failed", t);
                continue;
            }
            if (result instanceof View) return (View) result;
        }
        return null;
    }

    /** Public {@code b(...)} methods: either no-arg or taking a trailing {@link Context}. */
    private static Method[] findAdEntryViewMethods(Class<?> cls) {
        List<Method> out = new ArrayList<>();
        for (Method m : cls.getMethods()) {
            if (!"b".equals(m.getName())) continue;
            Class<?>[] pts = m.getParameterTypes();
            if (pts.length == 0 || Context.class.isAssignableFrom(pts[pts.length - 1])) {
                out.add(m);
            }
        }
        return out.isEmpty() ? EMPTY_METHODS : out.toArray(new Method[0]);
    }

    private void stopAdEntry(Object adEntry) {
        if (adEntry == null) return;
        try {
            Method[] cached = stopMethods.computeIfAbsent(
                    adEntry.getClass(), AdRemovalHooks::findStopMethod);
            if (cached.length == 0) return;
            cached[0].invoke(adEntry);
        } catch (Throwable t) {
            ctx.debugLog("stopAdEntry failed", t);
        }
    }

    private static Method[] findStopMethod(Class<?> cls) {
        try {
            return new Method[]{cls.getMethod("h")};
        } catch (NoSuchMethodException e) {
            return EMPTY_METHODS;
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
        Field[] fields = skipListenerFields.computeIfAbsent(
                playerAdView.getClass(), AdRemovalHooks::findSkipListenerFields);
        for (Field f : fields) {
            try {
                f.setAccessible(true);
                Object listener = f.get(playerAdView);
                if (listener == null) continue;
                f.getType().getMethod("a").invoke(listener);
                return;
            } catch (Throwable t) {
                ctx.debugLog("invokePlayerVideoAdSkip failed", t);
            }
        }
    }

    /** Declared fields of {@code PlayerVideoAdvertisementView$*} listener types, superclasses included. */
    private static Field[] findSkipListenerFields(Class<?> cls) {
        List<Field> out = new ArrayList<>();
        Class<?> cur = cls;
        while (cur != null) {
            for (Field f : cur.getDeclaredFields()) {
                if (f.getType().getName().startsWith(
                        "jp.nicovideo.android.ui.player.panel.PlayerVideoAdvertisementView$")) {
                    out.add(f);
                }
            }
            cur = cur.getSuperclass();
        }
        return out.isEmpty() ? EMPTY_FIELDS : out.toArray(new Field[0]);
    }
}
