package io.github.nicoenhance.hooks;

import android.util.Log;

import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;

/**
 * Hook family for the Compose text primitives.
 *
 * <p>Needs the target app's {@code ClassLoader} (it is an app-hook group), because the Compose
 * classes live in the host APK's classpath.</p>
 */
public final class ComposeTextHooks {

    private final HookContext ctx;

    public ComposeTextHooks(HookContext ctx) {
        this.ctx = ctx;
    }

    /**
     * @return true when at least one Compose text method was hooked
     */
    public boolean hookComposeTextMethods(ClassLoader classLoader) {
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
                    ctx.hook(m)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                String translated = ctx.translateText((String) chain.getArg(0));
                                if (translated == null) return chain.proceed();
                                Object[] args = chain.getArgs().toArray();
                                args[0] = translated;
                                return chain.proceed(args);
                            });
                    count++;
                } catch (Throwable t) {
                    ctx.debugLog("hookComposeTextClass method " + m.getName() + " failed", t);
                }
            }
            if (count > 0) ctx.log(Log.INFO, HookContext.TAG, "Compose text hooks for " + className + ": " + count);
            return count;
        } catch (ClassNotFoundException t) {
            ctx.debugLog("hookComposeTextClass class not found: " + className, t);
            return 0;
        }
    }
}
