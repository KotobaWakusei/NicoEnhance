package io.github.nicoenhance.hooks;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;

import io.github.libxposed.api.XposedInterface;
import io.github.nicoenhance.ClassNameProvider;

/**
 * Hook family that lifts the premium membership checks.
 *
 * <p>Three layers: the {@code NicoSession} domain object (its {@code isPremium} getter and the
 * factory methods that hand it out), the settings UI state (so premium-only rows become
 * visible), and a DexKit sweep for premium data models that expose a boolean getter.</p>
 */
public final class PremiumUnlockHooks {

    private final HookContext ctx;

    public PremiumUnlockHooks(HookContext ctx) {
        this.ctx = ctx;
    }

    public boolean hookPremiumUnlock(ClassNameProvider provider) {
        int count = 0;
        count += hookNicoSessionGetter(provider);
        count += hookNicoSessionReturn(provider);
        count += hookSettingUiStatePremium(provider);
        count += hookDataModelPremiumWithDexKit(provider);
        if (count > 0) {
            ctx.log(android.util.Log.INFO, HookContext.TAG, "Premium unlock hooks installed: " + count);
        } else {
            ctx.log(android.util.Log.WARN, HookContext.TAG, "No premium unlock hooks were installed");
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
            ctx.hook(isPremium)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        if (!shouldUnlockPremium()) return chain.proceed();
                        return true;
                    });
            return 1;
        } catch (Throwable t) {
            ctx.log(android.util.Log.WARN, HookContext.TAG, "Failed to hook NicoSession.isPremium", t);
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
                ctx.hook(m)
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
            ctx.log(android.util.Log.WARN, HookContext.TAG, "Failed to hook NicoSession return methods", t);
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
            ctx.log(android.util.Log.WARN, HookContext.TAG, "Failed to force isPremium field on NicoSession", t);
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
                ctx.debugLog("makeFieldModifiable modifiers failed", t);
            }
        } catch (Throwable t) {
            ctx.debugLog("makeFieldModifiable accessFlags failed", t);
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
                    ctx.hook(m)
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
            ctx.log(android.util.Log.WARN, HookContext.TAG, "Failed to hook " + uiStateClass.getName() + " premium getter", t);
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
            ctx.log(android.util.Log.WARN, HookContext.TAG, "DexKit failed to find premium data models", t);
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
                ctx.hook(m)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            if (!shouldUnlockPremium()) return chain.proceed();
                            return true;
                        });
                count++;
            } catch (Throwable t) {
                ctx.debugLog("hookBooleanGettersOnClass " + m.getName() + " failed", t);
            }
        }
        return count;
    }

    private boolean shouldUnlockPremium() {
        ctx.ensureConfigLoaded();
        return ctx.isPremiumUnlockEnabled();
    }
}
