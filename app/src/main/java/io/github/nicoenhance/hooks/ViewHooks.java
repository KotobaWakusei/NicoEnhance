package io.github.nicoenhance.hooks;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedInterface;

/**
 * Hook family that walks the host's view tree and translates whatever it finds, plus the
 * {@code Toast} entry points.
 *
 * <p>Two distinct traversal strategies live here on purpose:</p>
 * <ul>
 *   <li>{@link #translateViewTree} — unconditional, repeatable; used by the Activity
 *       {@code onResume} and the Preference binding pass, so toggling the translation switch
 *       re-translates already-visible text.</li>
 *   <li>{@link #translateAttachedTree} — memoised; used by the {@code onAttachedToWindow} pass,
 *       which fires for every view top-down. Without the memo the pass would be O(n·depth).</li>
 * </ul>
 */
public final class ViewHooks {

    private final HookContext ctx;

    /**
     * Views already visited by the {@link #translateAttachedTree} attach pass. Prevents the
     * O(n·depth) re-traversal that happens when every view reports onAttachedToWindow and each
     * one re-walks its descendants. Entries are weakly held so recycled/GC'd views can be
     * translated again if they are ever re-created. Only touched on the main thread.
     */
    private final Set<View> translatedSubtrees =
            Collections.newSetFromMap(new WeakHashMap<View, Boolean>());

    public ViewHooks(HookContext ctx) {
        this.ctx = ctx;
    }

    // ── hooks ──────────────────────────────────────────────────────────────

    /** {@code View.setContentDescription} plus the attach-time tree translation. */
    public void hookViewMethods() throws NoSuchMethodException {
        ctx.hook(View.class.getMethod("setContentDescription", CharSequence.class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                String t = ctx.findExactText((CharSequence) chain.getArg(0));
                return t != null ? chain.proceed(new Object[]{t}) : chain.proceed();
            });

        Method oa = View.class.getDeclaredMethod("onAttachedToWindow");
        oa.setAccessible(true);
        ctx.hook(oa).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                Object r = chain.proceed();
                translateAttachedTree((View) chain.getThisObject());
                return r;
            });
    }

    /**
     * {@code Activity.onResume}.
     *
     * <p>The bookkeeping (current Activity, config refresh, injection report, heartbeat,
     * app-hook retry) lives in {@link HookContext#onActivityResumed(Activity)} so the entry
     * point stays the single owner of that state.</p>
     */
    public void hookActivityMethods() throws NoSuchMethodException {
        Method or = Activity.class.getDeclaredMethod("onResume");
        or.setAccessible(true);
        ctx.hook(or).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                Object r = chain.proceed();
                Activity a = (Activity) chain.getThisObject();
                ctx.onActivityResumed(a);
                // Skip the decor-view walk entirely when translation is off; otherwise every
                // resume pays a full view-tree traversal only to no-op on every node.
                if (ctx.shouldTranslateRuntimeText()) {
                    android.view.Window w = a.getWindow();
                    if (w != null) translateViewTree(w.getDecorView());
                }
                return r;
            });
    }

    /** {@code Toast.makeText}, both the CharSequence and the resource-id overload. */
    public void hookToastMethods() throws NoSuchMethodException {
        ctx.hook(Toast.class.getMethod("makeText", Context.class, CharSequence.class, int.class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                String t = ctx.findExactText((CharSequence) chain.getArg(1));
                return t != null ? chain.proceed(new Object[]{chain.getArg(0), t, chain.getArg(2)}) : chain.proceed();
            });

        ctx.hook(Toast.class.getMethod("makeText", Context.class, int.class, int.class))
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(chain -> {
                Context c = (Context) chain.getArg(0);
                String t = ctx.findString(c.getResources(), (int) chain.getArg(1));
                return t != null ? chain.proceed(new Object[]{c, t, chain.getArg(2)}) : chain.proceed();
            });
    }

    // ── view tree traversal ────────────────────────────────────────────────

    /**
     * Translate a view and its descendants. Used by the unconditional walks (Activity
     * {@code onResume}, Preference binding), which must stay repeatable so a config toggle can
     * re-translate already-visible text.
     */
    public void translateViewTree(View view) {
        CommonHooks.translateViewTree(ctx, view);
    }

    /**
     * {@code onAttachedToWindow} fires for every view top-down, so an unconditional walk here
     * would re-translate each subtree once per ancestor (O(n·depth)). Marking visited views
     * keeps the whole attach pass O(n); later text changes are still handled by the setText
     * hooks, and the {@code onResume} walk remains unconditional.
     */
    public void translateAttachedTree(View view) {
        if (view == null || !ctx.shouldTranslateRuntimeText()) return;
        if (!translatedSubtrees.add(view)) return;
        CommonHooks.translateView(ctx, view);
        if (view instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) view;
            for (int i = 0; i < g.getChildCount(); i++) translateAttachedTree(g.getChildAt(i));
        }
    }

    /** Translate a single view: content description plus, for a {@link TextView}, text and hint. */
    public void translateView(View view) {
        CommonHooks.translateView(ctx, view);
    }
}
