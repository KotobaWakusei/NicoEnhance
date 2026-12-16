package io.github.nicoenhance.hooks;

import android.content.Context;
import android.view.View;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;

/**
 * Hook family that translates the androidx.preference screens.
 *
 * <p>The core {@code Preference} hooks are installed first and gate the optional
 * bind/dialog/list hooks: when none of the core hooks could be installed the whole group stays
 * retryable, so a later retry cannot end up installing the optional interceptors twice.</p>
 */
public final class PreferenceHooks {

    private final HookContext ctx;
    private final ViewHooks viewHooks;

    public PreferenceHooks(HookContext ctx, ViewHooks viewHooks) {
        this.ctx = ctx;
        this.viewHooks = viewHooks;
    }

    public boolean hookPreferenceMethods(ClassLoader classLoader) {
        final Class<?> prefClass;
        final Method getContext;
        try {
            prefClass = Class.forName("androidx.preference.Preference", false, classLoader);
            getContext = prefClass.getMethod("getContext");
        } catch (ClassNotFoundException | NoSuchMethodException e) {
            ctx.debugLog("Preference API not available yet; will retry", e);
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
            ctx.log(android.util.Log.WARN, HookContext.TAG, "No compatible Preference methods were hooked; keeping group retryable");
            return false;
        }

        // Install optional bind/dialog/list hooks only after at least one core Preference hook
        // succeeded, so a zero-success retry cannot duplicate their interceptors.
        hookPreferenceBindViewHolder(classLoader, prefClass);
        hookDialogPreferenceMethods(classLoader);
        hookListPreferenceMethods(classLoader);
        ctx.log(android.util.Log.INFO, HookContext.TAG, "Preference translation hooks installed: " + installed);
        return true;
    }

    private boolean tryInstallPreferenceHook(String name, HookContext.HookTask installer) {
        try {
            installer.install();
            return true;
        } catch (Throwable t) {
            ctx.log(android.util.Log.WARN, HookContext.TAG, "Failed to install Preference hook " + name, t);
            return false;
        }
    }

    private void hookPreferenceTextSetter(Class<?> prefClass, String methodName) throws NoSuchMethodException {
        Method m = prefClass.getMethod(methodName, CharSequence.class);
        ctx.hook(m)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    String t = ctx.findExactText((CharSequence) chain.getArg(0));
                    return t != null ? chain.proceed(new Object[]{t}) : chain.proceed();
                });
    }

    private void hookPreferenceTextGetter(Class<?> prefClass, String methodName) throws NoSuchMethodException {
        Method m = prefClass.getMethod(methodName);
        ctx.hook(m)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object r = chain.proceed();
                    return r instanceof String ? ctx.translateResult((String) r) : r;
                });
    }

    private void hookPreferenceBindViewHolder(ClassLoader classLoader, Class<?> prefClass) {
        try {
            Class<?> holderClass = Class.forName("androidx.preference.PreferenceViewHolder", false, classLoader);
            Field itemView = Class.forName("androidx.recyclerview.widget.RecyclerView$ViewHolder", false, classLoader)
                    .getField("itemView");
            Method m = prefClass.getMethod("onBindViewHolder", holderClass);
            ctx.hook(m)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object r = chain.proceed();
                        viewHooks.translateViewTree((View) itemView.get(chain.getArg(0)));
                        return r;
                    });
        } catch (Throwable t) {
            ctx.log(android.util.Log.WARN, HookContext.TAG, "Failed to hook Preference.onBindViewHolder", t);
        }
    }

    private void hookPreferenceResourceSetter(Class<?> prefClass, Method getContext, String methodName) throws NoSuchMethodException {
        Method resMethod = prefClass.getMethod(methodName, int.class);
        Method textMethod = prefClass.getMethod(methodName, CharSequence.class);
        ctx.hook(resMethod)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Context prefCtx = (Context) getContext.invoke(chain.getThisObject());
                    String t = this.ctx.findString(prefCtx.getResources(), (Integer) chain.getArg(0));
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
            ctx.hook(m)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object r = chain.proceed();
                        return r instanceof String ? ctx.translateResult((String) r) : r;
                    });
        } catch (Throwable t) {
            ctx.log(android.util.Log.WARN, HookContext.TAG, "Failed to hook " + className + "." + methodName, t);
        }
    }

    private void hookPreferenceSubclassTextSetter(ClassLoader classLoader, String className, String methodName) {
        try {
            Class<?> c = Class.forName(className, false, classLoader);
            Method m = c.getMethod(methodName, CharSequence.class);
            ctx.hook(m)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        String t = ctx.findExactText((CharSequence) chain.getArg(0));
                        return t != null ? chain.proceed(new Object[]{t}) : chain.proceed();
                    });
        } catch (Throwable t) {
            ctx.log(android.util.Log.WARN, HookContext.TAG, "Failed to hook " + className + "." + methodName, t);
        }
    }

    private void hookPreferenceSubclassResourceSetter(ClassLoader classLoader, String className, String methodName) {
        try {
            Class<?> c = Class.forName(className, false, classLoader);
            Method getContext = c.getMethod("getContext");
            Method resMethod = c.getMethod(methodName, int.class);
            Method textMethod = c.getMethod(methodName, CharSequence.class);
            ctx.hook(resMethod)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Context prefCtx = (Context) getContext.invoke(chain.getThisObject());
                        String t = this.ctx.findString(prefCtx.getResources(), (Integer) chain.getArg(0));
                        if (t == null) return chain.proceed();
                        textMethod.invoke(chain.getThisObject(), t);
                        return null;
                    });
        } catch (Throwable t) {
            ctx.log(android.util.Log.WARN, HookContext.TAG, "Failed to hook " + className + "." + methodName + " resource", t);
        }
    }

    private void hookPreferenceEntriesSetter(ClassLoader classLoader, String className) {
        try {
            Class<?> c = Class.forName(className, false, classLoader);
            Method setEntries = c.getMethod("setEntries", CharSequence[].class);
            ctx.hook(setEntries)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        CharSequence[] translated = ctx.translateTextArray((CharSequence[]) chain.getArg(0));
                        if (translated == chain.getArg(0)) return chain.proceed();
                        return chain.proceed(new Object[]{translated});
                    });
            Method getContext = c.getMethod("getContext");
            Method setEntriesRes = c.getMethod("setEntries", int.class);
            ctx.hook(setEntriesRes)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Context prefCtx = (Context) getContext.invoke(chain.getThisObject());
                        CharSequence[] original = prefCtx.getResources().getTextArray((Integer) chain.getArg(0));
                        CharSequence[] translated = this.ctx.translateTextArray(original);
                        if (translated == original) return chain.proceed();
                        setEntries.invoke(chain.getThisObject(), new Object[]{translated});
                        return null;
                    });
        } catch (Throwable t) {
            ctx.log(android.util.Log.WARN, HookContext.TAG, "Failed to hook " + className + ".setEntries", t);
        }
    }
}
