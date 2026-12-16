package io.github.nicoenhance.hooks;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The module's own configuration dialog, rendered inside the niconico process.
 *
 * <p>Pure UI: it reads the current switch state through {@link HookContext} and writes the new
 * state back through {@link HookContext#saveConfig}. It knows nothing about hooks.</p>
 */
public final class InHostSettingsUi {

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

    private final HookContext ctx;

    public InHostSettingsUi(HookContext ctx) {
        this.ctx = ctx;
    }

    /**
     * Backing state for a single configuration row. The dialog builds the matching view from
     * values rather than reading state straight out of the config so the entries can be
     * reordered, grouped, or hidden without touching {@link #show(Context)}.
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

    public void show(Context context) {
        ctx.refreshConfig(context);
        LinkedHashMap<String, ArrayList<ConfigRow>> groups = new LinkedHashMap<>();
        groups.put(CONFIG_GROUP_TRANSLATION, new ArrayList<>(java.util.Arrays.asList(
                new ConfigRow(CONFIG_TRANSLATION_ENABLED, null,
                        ctx.isTranslationEnabled()),
                new ConfigRow(CONFIG_RUNTIME_TRANSLATION_TITLE, CONFIG_RUNTIME_TRANSLATION_SUMMARY,
                        ctx.isRuntimeTextTranslationSwitchEnabled()),
                new ConfigRow(CONFIG_WEBVIEW_TRANSLATION_TITLE, CONFIG_WEBVIEW_TRANSLATION_SUMMARY,
                        ctx.isWebViewTranslationSwitchEnabled())
        )));
        groups.put(CONFIG_GROUP_AD, new ArrayList<>(java.util.Arrays.asList(
                new ConfigRow(CONFIG_AD_REMOVAL_TITLE, CONFIG_AD_REMOVAL_SUMMARY,
                        ctx.isAdRemovalEnabled())
        )));
        groups.put(CONFIG_GROUP_PREMIUM, new ArrayList<>(java.util.Arrays.asList(
                new ConfigRow(CONFIG_PREMIUM_UNLOCK_TITLE, CONFIG_PREMIUM_UNLOCK_SUMMARY,
                        ctx.isPremiumUnlockEnabled())
        )));
        groups.put(CONFIG_GROUP_DEBUG, new ArrayList<>(java.util.Arrays.asList(
                new ConfigRow(CONFIG_DEBUG_LOG_TITLE, CONFIG_DEBUG_LOG_SUMMARY,
                        ctx.isDebugLogEnabled())
        )));

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        for (Map.Entry<String, ArrayList<ConfigRow>> entry : groups.entrySet()) {
            TextView groupTitle = new TextView(context);
            groupTitle.setText(entry.getKey());
            groupTitle.setTextSize(13);
            groupTitle.setTextColor(CommonHooks.resolveColor(context, android.R.attr.textColorSecondary, 0xFF888888));
            groupTitle.setPadding(CommonHooks.dp(context, 8), CommonHooks.dp(context, 12), CommonHooks.dp(context, 8), CommonHooks.dp(context, 6));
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
                    ctx.saveConfig(context,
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
        container.setPadding(CommonHooks.dp(context, 12), CommonHooks.dp(context, 10), CommonHooks.dp(context, 8), CommonHooks.dp(context, 10));
        container.setMinimumHeight(CommonHooks.dp(context, 48));
        container.setClickable(true);
        container.setFocusable(true);
        Drawable bg = CommonHooks.resolveDrawable(context, android.R.attr.selectableItemBackground);
        if (bg != null) container.setBackground(bg);

        LinearLayout labels = new LinearLayout(context);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(context);
        title.setText(row.title);
        title.setTextSize(15);
        title.setTextColor(CommonHooks.resolveColor(context, android.R.attr.textColorPrimary, 0xFF222222));
        title.setSingleLine(true);
        labels.addView(title);

        if (row.summary != null) {
            TextView summary = new TextView(context);
            summary.setText(row.summary);
            summary.setTextSize(12);
            summary.setTextColor(CommonHooks.resolveColor(context, android.R.attr.textColorSecondary, 0xFF888888));
            summary.setSingleLine(false);
            summary.setMaxLines(2);
            summary.setPadding(0, CommonHooks.dp(context, 2), 0, 0);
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
}
