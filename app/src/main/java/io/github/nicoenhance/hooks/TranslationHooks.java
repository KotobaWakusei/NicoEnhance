package io.github.nicoenhance.hooks;

import android.content.res.Resources;
import android.content.res.TypedArray;
import android.util.Log;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.util.Arrays;

import io.github.libxposed.api.XposedInterface;

/**
 * Hook family that translates niconico's own resources into Simplified Chinese.
 *
 * <p>Covers the {@code Resources} / {@code TypedArray} / {@code TextView} entry points.
 * The Compose text primitives live in {@link ComposeTextHooks} because they need the target
 * app's {@code ClassLoader}.</p>
 */
public final class TranslationHooks {

    private final HookContext ctx;

    public TranslationHooks(HookContext ctx) {
        this.ctx = ctx;
    }

    /** {@code Resources.getString(int)} and {@code getString(int, Object...)}. */
    public void hookStringMethods() throws NoSuchMethodException {
        ctx.hook(Resources.class.getMethod("getString", int.class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                String t = ctx.findString((Resources) chain.getThisObject(), (int) chain.getArg(0));
                return t != null ? t : chain.proceed();
            });

        ctx.hook(Resources.class.getMethod("getString", int.class, Object[].class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                Resources res = (Resources) chain.getThisObject();
                int id = (int) chain.getArg(0);
                String t = ctx.findString(res, id);
                if (t == null) return chain.proceed();
                Object[] args = (Object[]) chain.getArg(1);
                return (args != null && args.length > 0) ? ctx.repository().format(t, args) : t;
            });
    }

    /** {@code Resources.getText(int)}. */
    public void hookTextMethods() throws NoSuchMethodException {
        ctx.hook(Resources.class.getMethod("getText", int.class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                String t = ctx.findString((Resources) chain.getThisObject(), (int) chain.getArg(0));
                return t != null ? t : chain.proceed();
            });
    }

    /** {@code Resources.getQuantityText} / {@code getQuantityString}. */
    public void hookQuantityMethods() throws NoSuchMethodException {
        for (Method m : Arrays.asList(
            Resources.class.getMethod("getQuantityText", int.class, int.class),
            Resources.class.getMethod("getQuantityString", int.class, int.class)
        )) {
            ctx.hook(m).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    String t = ctx.findQuantityString((Resources) chain.getThisObject(), (int) chain.getArg(0));
                    if (t != null) return t;
                    Object original = chain.proceed();
                    return translateQuantityFallback(original);
                });
        }

        ctx.hook(Resources.class.getMethod("getQuantityString", int.class, int.class, Object[].class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                Resources res = (Resources) chain.getThisObject();
                int id = (int) chain.getArg(0);
                String t = ctx.findQuantityString(res, id);
                if (t != null) return ctx.repository().format(t, (Object[]) chain.getArg(2));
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
        String translated = ctx.translateText(text);
        return translated != null ? translated : original;
    }

    /** {@code Resources.getStringArray} / {@code getTextArray}. */
    public void hookArrayMethods() throws NoSuchMethodException {
        ctx.hook(Resources.class.getMethod("getStringArray", int.class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                Object r = chain.proceed();
                return r instanceof String[]
                    ? ctx.translateStringArray((Resources) chain.getThisObject(), (int) chain.getArg(0), (String[]) r)
                    : r;
            });

        ctx.hook(Resources.class.getMethod("getTextArray", int.class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                Object r = chain.proceed();
                return r instanceof CharSequence[]
                    ? ctx.translateCharArray((Resources) chain.getThisObject(), (int) chain.getArg(0), (CharSequence[]) r)
                    : r;
            });
    }

    /** {@code TypedArray.getText} / {@code getString} / {@code getTextArray}. */
    public void hookTypedArrayMethods() throws NoSuchMethodException {
        for (Method m : Arrays.asList(
            TypedArray.class.getMethod("getText", int.class),
            TypedArray.class.getMethod("getString", int.class)
        )) {
            ctx.hook(m).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    TypedArray arr = (TypedArray) chain.getThisObject();
                    int resid = arr.getResourceId((int) chain.getArg(0), 0);
                    String t = resid != 0 ? ctx.findString(arr.getResources(), resid) : null;
                    return t != null ? t : chain.proceed();
                });
        }

        ctx.hook(TypedArray.class.getMethod("getTextArray", int.class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                Object r = chain.proceed();
                if (!(r instanceof CharSequence[])) return r;
                TypedArray arr = (TypedArray) chain.getThisObject();
                int resid = arr.getResourceId((int) chain.getArg(0), 0);
                return resid != 0 ? ctx.translateCharArray(arr.getResources(), resid, (CharSequence[]) r) : r;
            });
    }

    /** {@code TextView.setText} / {@code setHint}, both the CharSequence and the int overloads. */
    public void hookTextViewMethods() throws NoSuchMethodException {
        ctx.hook(TextView.class.getMethod("setText", CharSequence.class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                CharSequence t = ctx.translateSpanSafe((CharSequence) chain.getArg(0));
                return t != null ? chain.proceed(new Object[]{t}) : chain.proceed();
            });

        ctx.hook(TextView.class.getMethod("setText", CharSequence.class, TextView.BufferType.class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                CharSequence t = ctx.translateSpanSafe((CharSequence) chain.getArg(0));
                return t != null
                    ? chain.proceed(new Object[]{t, chain.getArg(1)})
                    : chain.proceed();
            });

        ctx.hook(TextView.class.getMethod("setHint", CharSequence.class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                CharSequence t = ctx.translateSpanSafe((CharSequence) chain.getArg(0));
                return t != null ? chain.proceed(new Object[]{t}) : chain.proceed();
            });

        Method setTextId = TextView.class.getMethod("setText", int.class);
        ctx.hook(setTextId).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                TextView tv = (TextView) chain.getThisObject();
                String t = ctx.findString(tv.getResources(), (int) chain.getArg(0));
                if (t == null) return chain.proceed();
                tv.setText(t);
                return null;
            });

        Method setTextIdBuf = TextView.class.getMethod("setText", int.class, TextView.BufferType.class);
        ctx.hook(setTextIdBuf).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                TextView tv = (TextView) chain.getThisObject();
                String t = ctx.findString(tv.getResources(), (int) chain.getArg(0));
                if (t == null) return chain.proceed();
                tv.setText(t, (TextView.BufferType) chain.getArg(1));
                return null;
            });

        Method setHintId = TextView.class.getMethod("setHint", int.class);
        ctx.hook(setHintId).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                TextView tv = (TextView) chain.getThisObject();
                String t = ctx.findString(tv.getResources(), (int) chain.getArg(0));
                if (t == null) return chain.proceed();
                tv.setHint(t);
                return null;
            });
    }
}
