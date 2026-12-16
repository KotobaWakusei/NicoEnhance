package io.github.nicoenhance.hooks;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedInterface;
import io.github.nicoenhance.ClassNameProvider;

/**
 * Hook family that injects the module's own entry into niconico's settings screen.
 *
 * <p>The entry is a small floating button that opens {@link InHostSettingsUi}; it is attached
 * to the Activity's content view so the Compose settings tree stays untouched.</p>
 */
public final class SettingsEntryHooks {

    private static final String SETTINGS_FRAGMENT_CLASS = "jp.nicovideo.android.ui.setting.SettingFragment";
    private static final String SETTINGS_BUTTON_TAG = "nicoenhance_settings_button";
    private static final String SETTINGS_ENTRY_TITLE = "NicoEnhance";

    private final HookContext ctx;
    private final InHostSettingsUi settingsUi;

    /**
     * Roots that already have the settings-entry attach/detach listener. The weak keys avoid
     * retaining destroyed Fragment views, while the set prevents duplicate listeners when
     * Fragment.onResume repeatedly retries settings-entry attachment for the same root.
     * Accessed only from the main thread.
     */
    private final Set<View> settingsEntryRoots =
            Collections.newSetFromMap(new WeakHashMap<View, Boolean>());

    public SettingsEntryHooks(HookContext ctx, InHostSettingsUi settingsUi) {
        this.ctx = ctx;
        this.settingsUi = settingsUi;
    }

    public boolean hookNicoSettingsEntry(ClassLoader classLoader, ClassNameProvider provider) {
        Class<?> fragmentClass = findSettingFragmentClass(classLoader, provider);
        if (fragmentClass == null) {
            ctx.log(Log.WARN, HookContext.TAG, "SettingFragment not found; settings entry will be retried");
            throw new IllegalStateException("SettingFragment not found");
        }
        Method onCreateView = findDeclaredOnCreateView(fragmentClass);
        if (onCreateView == null) {
            ctx.log(Log.WARN, HookContext.TAG, "SettingFragment.onCreateView not found in " + fragmentClass.getName());
            throw new IllegalStateException("SettingFragment.onCreateView not found");
        }
        onCreateView.setAccessible(true);
        ctx.hook(onCreateView)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object result = chain.proceed();
                    Object fragment = chain.getThisObject();
                    if (fragmentClass.isInstance(fragment) && result instanceof View) {
                        View root = (View) result;
                        try {
                            ctx.refreshConfig(root.getContext());
                            attachComposeSettingsEntry(root);
                            ctx.log(Log.INFO, HookContext.TAG, "Settings entry view created: " + root.getClass().getName());
                        } catch (Throwable t) {
                            ctx.log(Log.WARN, HookContext.TAG, "Settings entry injection failed after onCreateView", t);
                        }
                    } else {
                        ctx.log(Log.WARN, HookContext.TAG, "SettingFragment.onCreateView returned " +
                                (result == null ? "null" : result.getClass().getName()));
                    }
                    return result;
                });

        // Some app versions defer/recreate the Compose content after onCreateView. Retry
        // from Fragment.onResume as a second independent attachment point.
        try {
            Method onResume = fragmentClass.getMethod("onResume");
            onResume.setAccessible(true);
            ctx.hook(onResume)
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
                                    ctx.log(Log.INFO, HookContext.TAG, "Settings entry retried from Fragment.onResume");
                                }
                            } catch (Throwable t) {
                                ctx.log(Log.WARN, HookContext.TAG, "Settings entry onResume retry failed", t);
                            }
                        }
                        return result;
                    });
        } catch (Throwable t) {
            ctx.log(Log.WARN, HookContext.TAG, "Could not install settings onResume fallback", t);
        }
        ctx.log(Log.INFO, HookContext.TAG, "Settings entry hooks installed: " + fragmentClass.getName());
        return true;
    }

    /**
     * Compose fallback for the settings entry: overlay a small "NicoEnhance" button on the
     * Activity's content view while the settings screen is shown, and remove it again when the
     * screen is detached. Keeps the Compose tree untouched.
     */
    private void attachComposeSettingsEntry(View root) {
        Activity activity = CommonHooks.findActivity(root.getContext());
        if (activity == null) {
            ctx.log(Log.WARN, HookContext.TAG, "Settings entry skipped: no Activity found from root context " +
                    root.getContext().getClass().getName());
            return;
        }
        ViewGroup content = activity.findViewById(android.R.id.content);
        if (content == null) {
            ctx.log(Log.WARN, HookContext.TAG, "Settings entry skipped: Activity content view not found");
            return;
        }
        Runnable add = () -> {
            // A posted callback may run after Fragment's root has detached. Do not leave
            // the overlay on the Activity content once the settings screen is gone.
            if (!root.isAttachedToWindow()) return;
            if (CommonHooks.findTaggedView(content, SETTINGS_BUTTON_TAG) != null) return;
            Context appContext = root.getContext();
            if (appContext == null) return;
            View btn = createSettingsEntryButton(appContext);
            btn.setTag(SETTINGS_BUTTON_TAG);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, CommonHooks.dp(appContext, 40), Gravity.BOTTOM | Gravity.END);
            lp.setMargins(0, 0, CommonHooks.dp(appContext, 16), CommonHooks.dp(appContext, 24));
            try {
                content.addView(btn, lp);
                ctx.log(Log.INFO, HookContext.TAG, "NicoEnhance settings button attached to Activity content");
            } catch (Throwable t) {
                ctx.log(Log.WARN, HookContext.TAG, "Settings button add failed", t);
            }
        };
        root.post(add);
        if (settingsEntryRoots.add(root)) {
            root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) { v.post(add); }
                @Override public void onViewDetachedFromWindow(View v) {
                    View btn = CommonHooks.findTaggedView(content, SETTINGS_BUTTON_TAG);
                    if (btn != null) try { content.removeView(btn); } catch (Throwable t) { ctx.debugLog("settings button remove failed", t); }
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
        btn.setMinHeight(CommonHooks.dp(ctx, 48));
        btn.setMinWidth(CommonHooks.dp(ctx, 88));
        btn.setPadding(CommonHooks.dp(ctx, 12), 0, CommonHooks.dp(ctx, 12), 0);
        btn.setSingleLine(true);
        btn.setText(SETTINGS_ENTRY_TITLE + " 设置");
        btn.setTextSize(14);
        btn.setTextColor(0xFFFFFFFF);
        btn.setElevation(CommonHooks.dp(ctx, 6));
        android.graphics.drawable.GradientDrawable buttonBackground =
                new android.graphics.drawable.GradientDrawable();
        buttonBackground.setColor(0xFF1769E0);
        buttonBackground.setCornerRadius(CommonHooks.dp(ctx, 24));
        btn.setBackground(buttonBackground);
        btn.setClickable(true);
        btn.setFocusable(true);
        Drawable bg = CommonHooks.resolveDrawable(ctx, android.R.attr.selectableItemBackgroundBorderless);
        // Keep the custom blue rounded background; use the theme drawable only for ripple feedback.
        if (bg != null) btn.setForeground(bg);
        btn.setOnClickListener(v -> settingsUi.show(ctx));
        return btn;
    }
}
