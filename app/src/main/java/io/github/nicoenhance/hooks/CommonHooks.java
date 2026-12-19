package io.github.nicoenhance.hooks;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.util.List;

/**
 * Stateless helpers shared by the hook families.
 *
 * <p>Everything here is a pure function of its arguments, so it is kept {@code static} and
 * free of mutable state. That satisfies the "no cross-class static mutable state" rule without
 * threading a helper object through every call site.</p>
 */
final class CommonHooks {

    /**
     * Maximum depth of an unconditional view-tree walk. A niconico settings tree is far
     * shallower than this; the cap only guards against a pathological cycle.
     */
    private static final int MAX_VIEW_DEPTH = 32;

    private CommonHooks() {
        // utility class, not meant to be instantiated
    }

    /** Append {@code source} to {@code target}, skipping duplicates. */
    static void addMethods(List<Method> target, List<Method> source) {
        for (Method m : source) {
            if (!target.contains(m)) target.add(m);
        }
    }

    /** Convert a dp value into pixels for the given context's display metrics. */
    static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    /** Resolve a theme attribute to a colour, falling back to {@code fallback}. */
    static int resolveColor(Context context, int attr, int fallback) {
        TypedValue tv = new TypedValue();
        if (!context.getTheme().resolveAttribute(attr, tv, true)) return fallback;
        if (tv.resourceId != 0) {
            try { return context.getColor(tv.resourceId); } catch (Throwable ignored) { return fallback; }
        }
        return tv.data;
    }

    /** Resolve a theme attribute to a drawable, or {@code null} when it has none. */
    static Drawable resolveDrawable(Context context, int attr) {
        TypedValue tv = new TypedValue();
        if (!context.getTheme().resolveAttribute(attr, tv, true) || tv.resourceId == 0) return null;
        try { return context.getDrawable(tv.resourceId); } catch (Throwable ignored) { return null; }
    }

    /** Unwrap a (possibly wrapped) context until an Activity is found. */
    static Activity findActivity(Context context) {
        Context cur = context;
        while (cur instanceof ContextWrapper) {
            if (cur instanceof Activity) return (Activity) cur;
            cur = ((ContextWrapper) cur).getBaseContext();
        }
        return cur instanceof Activity ? (Activity) cur : null;
    }

    /** Depth-first search for the first descendant (or self) carrying {@code tag}. */
    static View findTaggedView(View view, Object tag) {
        if (tag.equals(view.getTag())) return view;
        if (!(view instanceof ViewGroup)) return null;
        ViewGroup g = (ViewGroup) view;
        for (int i = 0; i < g.getChildCount(); i++) {
            View found = findTaggedView(g.getChildAt(i), tag);
            if (found != null) return found;
        }
        return null;
    }

    /** The default value for a primitive return type (used by the no-op ad facade proxy). */
    static Object defaultValue(Class<?> type) {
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

    /**
     * Translate a single view: its content description and, for a {@link TextView}, its text
     * and hint.
     */
    static void translateView(HookContext ctx, View view) {
        // Single gate per view: when translation is off, skip the three dictionary lookups
        // (content description, text, hint) instead of paying them per field.
        if (!ctx.shouldTranslateRuntimeText()) return;
        String cd = ctx.findExactText(view.getContentDescription());
        if (cd != null) view.setContentDescription(cd);
        if (view instanceof TextView) {
            TextView tv = (TextView) view;
            String t = ctx.findExactText(tv.getText());
            if (t != null) tv.setText(t);
            String h = ctx.findExactText(tv.getHint());
            if (h != null) tv.setHint(h);
        }
    }

    /**
     * Translate a view and its descendants. Used by the unconditional walks (Activity
     * {@code onResume}, Preference binding), which must stay repeatable so a config toggle can
     * re-translate already-visible text.
     */
    static void translateViewTree(HookContext ctx, View view) {
        if (view == null || !ctx.shouldTranslateRuntimeText()) return;
        translateViewTree(ctx, view, 0);
    }

    static void translateViewTree(HookContext ctx, View view, int depth) {
        if (view == null || depth > MAX_VIEW_DEPTH) return;
        translateView(ctx, view);
        if (view instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) view;
            for (int i = 0; i < g.getChildCount(); i++) translateViewTree(ctx, g.getChildAt(i), depth + 1);
        }
    }
}
