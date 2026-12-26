package io.github.nicoenhance;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * The module's launcher UI.
 *
 * <p>The status card is driven by {@link ModuleStateReader} / {@link ModuleState}, which answer
 * "is the module actually alive inside niconico right now, and which of its features are
 * working?" — instead of the old "has the target process injected within the last 24 hours?"
 * question, which could not tell a healthy module from one whose host process had died.</p>
 *
 * <p>The screen is edge-to-edge on Android 15+, so the content column applies the system-bar
 * insets itself (the page gradient is allowed to draw behind the bars).</p>
 */
public class MainActivity extends AppCompatActivity {

    private static final String GITHUB_REPO = "https://github.com/KotobaWakusei/NicoEnhance";
    private static final String LATEST_RELEASE_API =
            "https://api.github.com/repos/KotobaWakusei/NicoEnhance/releases/latest";

    /**
     * Index of each feature card's switch inside {@link #featureSwitches}. The four cards map
     * one-to-one onto a single configuration flag each — a switch that stands for two
     * independent flags cannot show a truthful state.
     */
    private static final int FEATURE_TRANSLATION = 0;
    private static final int FEATURE_AD_REMOVAL = 1;
    private static final int FEATURE_RUNTIME_TEXT = 2;
    private static final int FEATURE_PREMIUM = 3;

    /** Accent colour of each feature card, in the same order as {@link #featureSwitches}. */
    private static final int[] FEATURE_ACCENT_RES = {
            R.color.feature_translate_accent,
            R.color.feature_ad_accent,
            R.color.feature_webview_accent,
            R.color.feature_premium_accent,
    };

    private final ModuleConfig moduleConfig = new ModuleConfig();
    private String latestReleaseUrl = GITHUB_REPO + "/releases/latest";

    private TextView updateStatus;
    private TextView moduleStatusText;
    private TextView statusDetail;
    private TextView statusHeartbeat;
    private TextView statusBadge;
    private TextView statusMissingLabel;
    private View statusDot;
    private View statusHalo;
    private MaterialCardView moduleStatusCard;
    private TextView appVersionChip;
    private String currentVersion;
    private ProgressBar statusProgress;
    private ChipGroup capabilityChips;
    private ChipGroup capabilityMissingChips;

    /** Switches of the four feature cards, in layout order. */
    private final CompoundButton[] featureSwitches = new CompoundButton[4];

    /** Tap-anywhere cards that mirror the four switches. */
    private final MaterialCardView[] featureCards = new MaterialCardView[4];

    /** Small "已开启 / 已关闭" labels under each switch. */
    private final TextView[] featureStates = new TextView[4];

    /** Mirror of the four switch states, so a toggle can save the other flags unchanged. */
    private final boolean[] featureEnabled = new boolean[4];

    /** Last capability/verdict rendered into the chip rows; skips rebuilding them on unchanged resumes. */
    private int renderedCapabilities = -1;
    private int renderedVerdict = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_main);
        applyEdgeToEdgeInsets();

        currentVersion = "unknown";
        try {
            currentVersion = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
        }

        appVersionChip = findViewById(R.id.appVersionChip);
        appVersionChip.setText(currentVersion.startsWith("v") ? currentVersion : "v" + currentVersion);

        updateStatus = findViewById(R.id.updateStatus);
        moduleStatusText = findViewById(R.id.statusText);
        moduleStatusCard = findViewById(R.id.statusCard);
        statusDot = findViewById(R.id.statusDot);
        statusHalo = findViewById(R.id.statusHalo);
        statusProgress = findViewById(R.id.statusProgress);
        statusDetail = findViewById(R.id.statusDetail);
        statusHeartbeat = findViewById(R.id.statusHeartbeat);
        statusBadge = findViewById(R.id.statusBadge);
        capabilityChips = findViewById(R.id.capabilityChips);
        capabilityMissingChips = findViewById(R.id.capabilityMissingChips);
        statusMissingLabel = findViewById(R.id.statusMissingLabel);

        featureSwitches[FEATURE_TRANSLATION] = findViewById(R.id.featureSwitch1);
        featureSwitches[FEATURE_AD_REMOVAL] = findViewById(R.id.featureSwitch2);
        featureSwitches[FEATURE_RUNTIME_TEXT] = findViewById(R.id.featureSwitch3);
        featureSwitches[FEATURE_PREMIUM] = findViewById(R.id.featureSwitch4);

        featureCards[FEATURE_TRANSLATION] = findViewById(R.id.featureCard1);
        featureCards[FEATURE_AD_REMOVAL] = findViewById(R.id.featureCard2);
        featureCards[FEATURE_RUNTIME_TEXT] = findViewById(R.id.featureCard3);
        featureCards[FEATURE_PREMIUM] = findViewById(R.id.featureCard4);

        featureStates[FEATURE_TRANSLATION] = findViewById(R.id.featureState1);
        featureStates[FEATURE_AD_REMOVAL] = findViewById(R.id.featureState2);
        featureStates[FEATURE_RUNTIME_TEXT] = findViewById(R.id.featureState3);
        featureStates[FEATURE_PREMIUM] = findViewById(R.id.featureState4);

        loadTranslationStats();
        setupFeatureSwitches();
        setupClickListeners();
    }

    /**
     * Let the gradient page background draw behind the status/navigation bars while keeping the
     * scrollable content clear of them. The bars are transparent (see the theme), and the insets
     * are added on top of the XML padding so the layout keeps its designed spacing.
     */
    private void applyEdgeToEdgeInsets() {
        View root = findViewById(R.id.rootScroll);
        LinearLayout content = findViewById(R.id.contentRoot);
        if (root == null || content == null) return;
        final int left = content.getPaddingLeft();
        final int top = content.getPaddingTop();
        final int right = content.getPaddingRight();
        final int bottom = content.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            content.setPadding(left, top + bars.top, right, bottom + bars.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshModuleStatus();
        refreshFeatureSwitches();
    }

    private void setupClickListeners() {
        findViewById(R.id.btnGitHub).setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_REPO));
            startActivity(intent);
        });

        MaterialButton checkBtn = findViewById(R.id.btnCheckUpdate);
        checkBtn.setOnClickListener(v -> checkForUpdates());

        findViewById(R.id.btnModuleSettings).setOnClickListener(v -> showModuleSettingsDialog());
        findViewById(R.id.btnLSPosed).setOnClickListener(v -> openLSPosed());

        findViewById(R.id.btnRefreshStatus).setOnClickListener(v -> refreshModuleStatus());
    }

    // ------------------------------------------------------------------
    // Module state
    // ------------------------------------------------------------------

    /**
     * Read the live module state and repaint the status card.
     *
     * <p>{@link ModuleStateReader#read} is a synchronous binder call to a ContentProvider that
     * lives in this very process, so it is cheap — but it can still block for a moment when the
     * provider has to be started. It is done on the main thread to match the previous
     * implementation's synchronous status read and to keep the card from showing a stale frame
     * before it corrects itself; the read never throws.</p>
     */
    private void refreshModuleStatus() {
        if (statusProgress != null) {
            statusProgress.setVisibility(View.VISIBLE);
            statusProgress.postDelayed(() -> {
                if (statusProgress != null) statusProgress.setVisibility(View.GONE);
            }, 600);
        }

        ModuleStateSnapshot snapshot = ModuleStateReader.read(this);
        renderModuleState(snapshot);
    }

    /**
     * Paint the four verdict states.
     *
     * <p>Each verdict gets its own title, colour and explanation so the states can never be
     * confused with one another:</p>
     * <ul>
     *   <li>{@code UNKNOWN} — grey "尚未检测到": the target was never observed. This is
     *       deliberately <em>not</em> "未启用", because the user may simply never have opened
     *       niconico.</li>
     *   <li>{@code HEALTHY} — green "运行中": heartbeat fresh and every hook family alive.</li>
     *   <li>{@code DEGRADED} — amber "部分功能不可用", with the missing families listed.</li>
     *   <li>{@code STOPPED} — red "已停止": it ran before but the heartbeat went stale.</li>
     * </ul>
     */
    private void renderModuleState(ModuleStateSnapshot snapshot) {
        int verdict = snapshot.verdict();
        // Compute both capability name lists once and reuse them for the detail text and the
        // chip rows instead of rebuilding them three times per refresh.
        List<String> enabled = enabledCapabilityNames(snapshot.capabilities);
        List<String> missing = missingCapabilityNames(snapshot.capabilities);

        int accent;
        int badgeContainer;
        int verdictTitle;
        String detail;

        switch (verdict) {
            case ModuleState.VERDICT_HEALTHY:
                accent = R.color.status_healthy;
                badgeContainer = R.color.status_healthy_container;
                verdictTitle = R.string.status_verdict_healthy;
                detail = getString(R.string.status_hint_healthy,
                        ModuleState.capabilityCount(snapshot.capabilities));
                break;
            case ModuleState.VERDICT_DEGRADED:
                accent = R.color.status_degraded;
                badgeContainer = R.color.status_degraded_container;
                verdictTitle = R.string.status_verdict_degraded;
                detail = buildDegradedDetail(missing);
                break;
            case ModuleState.VERDICT_STOPPED:
                accent = R.color.status_stopped;
                badgeContainer = R.color.status_stopped_container;
                verdictTitle = R.string.status_verdict_stopped;
                detail = getString(R.string.status_hint_stopped, formatHeartbeatAge(snapshot.heartbeatAgeMs()));
                break;
            case ModuleState.VERDICT_UNKNOWN:
            default:
                accent = R.color.status_unknown;
                badgeContainer = R.color.status_unknown_container;
                verdictTitle = R.string.status_verdict_unknown;
                detail = getString(R.string.status_hint_unknown);
                break;
        }

        int accentColor = getColor(accent);
        moduleStatusText.setText(verdictTitle);
        moduleStatusText.setTextColor(accentColor);
        if (statusDot != null) {
            statusDot.setBackgroundTintList(ColorStateList.valueOf(accentColor));
            statusDot.setContentDescription(getString(verdictTitle));
        }
        if (statusHalo != null) {
            statusHalo.setBackgroundTintList(
                    ColorStateList.valueOf(ColorUtils.setAlphaComponent(accentColor, 0x2B)));
        }
        if (moduleStatusCard != null) {
            moduleStatusCard.setStrokeColor(
                    ColorStateList.valueOf(ColorUtils.setAlphaComponent(accentColor, 0x4D)));
            moduleStatusCard.setCardBackgroundColor(
                    ColorUtils.setAlphaComponent(accentColor, 0x0F));
        }
        if (statusBadge != null) {
            statusBadge.setBackgroundTintList(ColorStateList.valueOf(getColor(badgeContainer)));
            statusBadge.setTextColor(accentColor);
            statusBadge.setText(ModuleState.capabilitySummary(snapshot.capabilities));
        }
        if (statusDetail != null) {
            statusDetail.setText(detail);
        }
        if (statusHeartbeat != null) {
            statusHeartbeat.setText(snapshot.isUnknown()
                    ? getString(R.string.status_heartbeat_never)
                    : heartbeatText(snapshot.heartbeatAgeMs()));
        }

        renderCapabilities(snapshot.capabilities, enabled, missing, verdict);

        // Clicking the card is only useful when something can be done about the state: for the
        // unknown / stopped verdicts that means jumping to LSPosed, otherwise a refresh.
        if (verdict == ModuleState.VERDICT_UNKNOWN || verdict == ModuleState.VERDICT_STOPPED) {
            moduleStatusCard.setOnClickListener(v -> openLSPosed());
        } else {
            moduleStatusCard.setOnClickListener(v -> refreshModuleStatus());
        }
    }

    /**
     * Build the explanation for the degraded verdict. The user asked to know <em>which</em>
     * features are broken, so the missing families are named explicitly instead of a vague
     * "something is off".
     */
    private String buildDegradedDetail(List<String> missing) {
        if (missing.isEmpty()) {
            return getString(R.string.status_hint_degraded_unknown);
        }
        return getString(R.string.status_hint_degraded_missing, String.join("、", missing));
    }

    /** Names of the capability families the target has not reported yet. */
    private List<String> missingCapabilityNames(int capabilities) {
        List<String> missing = new ArrayList<>();
        if ((capabilities & ModuleState.CAP_SETTINGS_ENTRY) == 0) {
            missing.add(getString(R.string.capability_settings_entry));
        }
        if ((capabilities & ModuleState.CAP_AD_REMOVAL) == 0) {
            missing.add(getString(R.string.capability_ad_removal));
        }
        if ((capabilities & ModuleState.CAP_COMPOSE_TEXT) == 0) {
            missing.add(getString(R.string.capability_compose_text));
        }
        if ((capabilities & ModuleState.CAP_PREFERENCE) == 0) {
            missing.add(getString(R.string.capability_preference));
        }
        if ((capabilities & ModuleState.CAP_PREMIUM_UNLOCK) == 0) {
            missing.add(getString(R.string.capability_premium_unlock));
        }
        return missing;
    }

    /** Names of the capability families the target reported as installed. */
    private List<String> enabledCapabilityNames(int capabilities) {
        List<String> enabled = new ArrayList<>();
        if ((capabilities & ModuleState.CAP_SETTINGS_ENTRY) != 0) {
            enabled.add(getString(R.string.capability_settings_entry));
        }
        if ((capabilities & ModuleState.CAP_AD_REMOVAL) != 0) {
            enabled.add(getString(R.string.capability_ad_removal));
        }
        if ((capabilities & ModuleState.CAP_COMPOSE_TEXT) != 0) {
            enabled.add(getString(R.string.capability_compose_text));
        }
        if ((capabilities & ModuleState.CAP_PREFERENCE) != 0) {
            enabled.add(getString(R.string.capability_preference));
        }
        if ((capabilities & ModuleState.CAP_PREMIUM_UNLOCK) != 0) {
            enabled.add(getString(R.string.capability_premium_unlock));
        }
        return enabled;
    }

    /**
     * Render the reported and the missing capability lists as chips.
     *
     * <p>Only the degraded verdict shows the "missing" row — in the other states the user would
     * only be looking at a list of things that do not exist yet.</p>
     */
    private void renderCapabilities(int capabilities, List<String> enabled, List<String> missing, int verdict) {
        if (capabilities == renderedCapabilities && verdict == renderedVerdict) return;
        renderedCapabilities = capabilities;
        renderedVerdict = verdict;
        capabilityChips.removeAllViews();
        if (enabled.isEmpty()) {
            capabilityChips.addView(buildChip(getString(R.string.status_capabilities_none),
                    R.color.status_unknown));
        } else {
            for (String name : enabled) {
                capabilityChips.addView(buildChip(name, R.color.status_healthy));
            }
        }

        boolean showMissing = verdict == ModuleState.VERDICT_DEGRADED && !missing.isEmpty();
        capabilityMissingChips.setVisibility(showMissing ? View.VISIBLE : View.GONE);
        if (statusMissingLabel != null) {
            statusMissingLabel.setVisibility(showMissing ? View.VISIBLE : View.GONE);
        }
        capabilityMissingChips.removeAllViews();
        if (showMissing) {
            for (String name : missing) {
                capabilityMissingChips.addView(buildChip(name, R.color.status_degraded));
            }
        }
    }

    /** Build a non-interactive tonal pill used as a status label. */
    private Chip buildChip(String label, int textColorRes) {
        int accent = getColor(textColorRes);
        Chip chip = new Chip(this);
        chip.setText(label);
        chip.setTextSize(11.5f);
        chip.setTypeface(Typeface.DEFAULT_BOLD);
        chip.setClickable(false);
        chip.setCheckable(false);
        chip.setCheckedIconVisible(false);
        chip.setChipIconVisible(false);
        chip.setEnsureMinTouchTargetSize(false);
        chip.setChipMinHeight(dp(30));
        chip.setChipStartPadding(dp(4));
        chip.setChipEndPadding(dp(4));
        chip.setTextStartPadding(dp(10));
        chip.setTextEndPadding(dp(10));
        chip.setChipStrokeWidth(0f);
        chip.setChipBackgroundColor(
                ColorStateList.valueOf(ColorUtils.setAlphaComponent(accent, 0x24)));
        chip.setTextColor(accent);
        return chip;
    }

    /** "最后心跳：12 秒前" — the unit is chosen by the magnitude of the age. */
    private String heartbeatText(long ageMs) {
        if (ageMs <= 0L) return getString(R.string.status_heartbeat_never);
        long seconds = ageMs / 1000L;
        if (seconds < 60L) return getString(R.string.status_heartbeat_seconds, seconds);
        long minutes = seconds / 60L;
        if (minutes < 60L) return getString(R.string.status_heartbeat_minutes, minutes);
        long hours = minutes / 60L;
        if (hours < 24L) return getString(R.string.status_heartbeat_hours, hours);
        long days = hours / 24L;
        return getString(R.string.status_heartbeat_days, days);
    }

    /**
     * Bare age ("12 秒前"), used where the sentence already supplies the subject — the
     * stopped-state hint reads "最后心跳于 12 秒前" instead of repeating the prefix.
     */
    private String formatHeartbeatAge(long ageMs) {
        if (ageMs <= 0L) return getString(R.string.status_heartbeat_never);
        long seconds = ageMs / 1000L;
        if (seconds < 60L) return getString(R.string.status_age_seconds, seconds);
        long minutes = seconds / 60L;
        if (minutes < 60L) return getString(R.string.status_age_minutes, minutes);
        long hours = minutes / 60L;
        if (hours < 24L) return getString(R.string.status_age_hours, hours);
        long days = hours / 24L;
        return getString(R.string.status_age_days, days);
    }

    private void openLSPosed() {
        // 优先深链直达本模块页面（LSPosed 支持 lsposed://module/<包名>）
        Intent deep = new Intent(Intent.ACTION_VIEW,
                Uri.parse("lsposed://module/" + getPackageName()));
        try {
            startActivity(deep);
            return;
        } catch (Exception ignored) {
        }
        // 退而求其次：打开 LSPosed 管理器主页
        Intent launch = getPackageManager().getLaunchIntentForPackage("org.lsposed.manager");
        if (launch != null) {
            startActivity(launch);
        } else {
            Toast.makeText(this, R.string.lsposed_not_found, Toast.LENGTH_LONG).show();
        }
    }

    // ------------------------------------------------------------------
    // Feature toggles
    // ------------------------------------------------------------------

    private void setupFeatureSwitches() {
        for (int i = 0; i < featureSwitches.length; i++) {
            CompoundButton toggle = featureSwitches[i];
            if (toggle != null) {
                toggle.setOnCheckedChangeListener(this::onFeatureToggled);
            }
            final int index = i;
            MaterialCardView card = featureCards[i];
            if (card != null) {
                // The whole card is a comfortable tap target for the switch.
                card.setClickable(true);
                card.setFocusable(true);
                card.setOnClickListener(v -> {
                    CompoundButton target = featureSwitches[index];
                    if (target != null) target.setChecked(!target.isChecked());
                });
            }
        }
    }

    /**
     * Push a switch state into {@link ModuleConfig}.
     *
     * <p>The configuration keeps all six flags in one place, so a single switch change has to
     * write the whole set back. The flags that no card owns (WebView translation, debug log)
     * are taken from the current configuration so they are never silently reset.</p>
     */
    private void onFeatureToggled(CompoundButton button, boolean isChecked) {
        int index = indexOfSwitch(button);
        if (index < 0) return;

        featureEnabled[index] = isChecked;
        updateFeatureStateLabel(index);
        moduleConfig.save(this,
                featureEnabled[FEATURE_TRANSLATION],
                featureEnabled[FEATURE_RUNTIME_TEXT],
                moduleConfig.isWebViewTranslationSwitchEnabled(),
                featureEnabled[FEATURE_AD_REMOVAL],
                moduleConfig.isDebugLogEnabled(),
                featureEnabled[FEATURE_PREMIUM]);
    }

    private int indexOfSwitch(CompoundButton button) {
        for (int i = 0; i < featureSwitches.length; i++) {
            if (featureSwitches[i] == button) return i;
        }
        return -1;
    }

    /** Read the current configuration and mirror it onto the four switches. */
    private void refreshFeatureSwitches() {
        moduleConfig.refresh(this);
        featureEnabled[FEATURE_TRANSLATION] = moduleConfig.isTranslationEnabled();
        featureEnabled[FEATURE_AD_REMOVAL] = moduleConfig.isAdRemovalEnabled();
        featureEnabled[FEATURE_RUNTIME_TEXT] = moduleConfig.isRuntimeTextTranslationSwitchEnabled();
        featureEnabled[FEATURE_PREMIUM] = moduleConfig.isPremiumUnlockEnabled();

        setSwitchSilently(featureSwitches[FEATURE_TRANSLATION], featureEnabled[FEATURE_TRANSLATION]);
        setSwitchSilently(featureSwitches[FEATURE_AD_REMOVAL], featureEnabled[FEATURE_AD_REMOVAL]);
        setSwitchSilently(featureSwitches[FEATURE_RUNTIME_TEXT], featureEnabled[FEATURE_RUNTIME_TEXT]);
        setSwitchSilently(featureSwitches[FEATURE_PREMIUM], featureEnabled[FEATURE_PREMIUM]);
        updateFeatureStates();
    }

    /** Set a switch without triggering its listener (used while syncing from the config). */
    private void setSwitchSilently(CompoundButton toggle, boolean checked) {
        if (toggle == null) return;
        toggle.setOnCheckedChangeListener(null);
        toggle.setChecked(checked);
        toggle.setOnCheckedChangeListener(this::onFeatureToggled);
    }

    private void updateFeatureStates() {
        for (int i = 0; i < featureStates.length; i++) {
            updateFeatureStateLabel(i);
        }
    }

    /** Paint the small "已开启 / 已关闭" caption under a feature switch. */
    private void updateFeatureStateLabel(int index) {
        TextView label = featureStates[index];
        if (label == null) return;
        boolean enabled = featureEnabled[index];
        label.setText(enabled ? R.string.feature_state_on : R.string.feature_state_off);
        label.setTextColor(enabled
                ? getColor(FEATURE_ACCENT_RES[index])
                : getColor(R.color.feature_state_off));
    }

    // ------------------------------------------------------------------
    // Translation stats
    // ------------------------------------------------------------------

    private void loadTranslationStats() {
        // Parsing ~4k properties lines is I/O + work; keep it off the UI thread so onCreate
        // does not block on it.
        new Thread(() -> {
            String total;
            String exact;
            try {
                total = String.valueOf(countEntries("translations/zh-CN/strings.properties"));
                exact = String.valueOf(countEntries("translations/zh-CN/exact.properties"));
            } catch (Exception e) {
                total = "?";
                exact = "?";
            }
            final String t = total;
            final String e = exact;
            runOnUiThread(() -> {
                ((TextView) findViewById(R.id.statTotalValue)).setText(t);
                ((TextView) findViewById(R.id.statExactValue)).setText(e);
                ProgressBar bar = findViewById(R.id.statExactProgress);
                TextView pct = findViewById(R.id.statExactPercent);
                try {
                    int totalCount = Integer.parseInt(t);
                    int exactCount = Integer.parseInt(e);
                    bar.setMax(Math.max(totalCount, 1));
                    bar.setProgress(Math.min(exactCount, totalCount));
                    int percent = totalCount > 0 ? Math.round(exactCount * 100f / totalCount) : 0;
                    pct.setText(getString(R.string.stat_exact_percent, percent));
                } catch (NumberFormatException ex) {
                    bar.setVisibility(View.GONE);
                    pct.setVisibility(View.GONE);
                }
            });
        }).start();
    }

    private int countEntries(String assetPath) throws java.io.IOException {
        Properties props = new Properties();
        try (java.io.InputStream in = getAssets().open(assetPath)) {
            props.load(in);
        }
        return props.size();
    }

    // ------------------------------------------------------------------
    // Update check
    // ------------------------------------------------------------------

    private void checkForUpdates() {
        MaterialButton checkBtn = findViewById(R.id.btnCheckUpdate);
        ProgressBar progress = findViewById(R.id.updateProgress);
        checkBtn.setEnabled(false);
        progress.setVisibility(View.VISIBLE);
        updateStatus.setText(R.string.update_checking);
        updateStatus.setOnClickListener(null);
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(LATEST_RELEASE_API).openConnection();
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setRequestProperty("User-Agent", "NicoEnhance-Android");
                conn.setConnectTimeout(12000);
                conn.setReadTimeout(12000);
                int code = conn.getResponseCode();
                java.io.InputStream stream = (code >= 200 && code < 300)
                        ? conn.getInputStream() : conn.getErrorStream();
                StringBuilder body = new StringBuilder();
                if (stream != null) {
                    try (BufferedReader reader = new BufferedReader(
                            new InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = reader.readLine()) != null) body.append(line);
                    }
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    String detail = body.toString();
                    if (detail.length() > 180) detail = detail.substring(0, 180);
                    throw new java.io.IOException("HTTP " + code + (detail.isEmpty() ? "" : ": " + detail));
                }
                JSONObject release = new JSONObject(body.toString());
                if (release.optBoolean("draft", false) || release.optBoolean("prerelease", false)) {
                    throw new java.io.IOException(getString(R.string.update_not_stable));
                }
                String tag = release.optString("tag_name", "").trim();
                String version = tag.replaceFirst("(?i)^v", "");
                if (!version.matches("\\d+(\\.\\d+){1,3}([+-].*)?")) {
                    throw new java.io.IOException(getString(R.string.update_bad_tag, tag));
                }
                try {
                    currentVersion = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
                } catch (PackageManager.NameNotFoundException ignored) {
                }
                final String installed = currentVersion == null ? "0.0.0" : currentVersion;
                final String releaseUrl = release.optString("html_url",
                        GITHUB_REPO + "/releases/tag/" + tag);
                final String result = compareVersions(installed, version) >= 0
                        ? getString(R.string.update_latest, installed, tag)
                        : getString(R.string.update_available, tag);
                runOnUiThread(() -> {
                    latestReleaseUrl = releaseUrl;
                    updateStatus.setText(result);
                    updateStatus.setOnClickListener(v -> {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(latestReleaseUrl)));
                        } catch (Exception e) {
                            updateStatus.setText(getString(R.string.update_open_failed,
                                    e.getClass().getSimpleName()));
                        }
                    });
                    progress.setVisibility(View.GONE);
                    checkBtn.setEnabled(true);
                });
            } catch (Exception e) {
                String detail = e.getMessage();
                final String message = getString(R.string.update_failed,
                        e.getClass().getSimpleName(),
                        detail == null || detail.trim().isEmpty() ? "" : detail);
                runOnUiThread(() -> {
                    updateStatus.setText(message);
                    updateStatus.setOnClickListener(v -> startActivity(
                            new Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_REPO + "/releases"))));
                    progress.setVisibility(View.GONE);
                    checkBtn.setEnabled(true);
                });
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }

    private static int compareVersions(String left, String right) {
        String[] a = left.replaceFirst("(?i)^v", "").split("[.+-]");
        String[] b = right.replaceFirst("(?i)^v", "").split("[.+-]");
        int length = Math.max(a.length, b.length);
        for (int i = 0; i < length; i++) {
            int x = i < a.length ? parseVersionPart(a[i]) : 0;
            int y = i < b.length ? parseVersionPart(b[i]) : 0;
            if (x != y) return Integer.compare(x, y);
        }
        return 0;
    }

    private static int parseVersionPart(String value) {
        try {
            return Integer.parseInt(value.replaceAll("[^0-9].*$", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // ------------------------------------------------------------------
    // Dialog
    // ------------------------------------------------------------------

    private void showModuleSettingsDialog() {
        moduleConfig.refresh(this);
        View content = getLayoutInflater().inflate(R.layout.dialog_module_settings, null);
        MaterialSwitch translation = content.findViewById(R.id.dialogSwitchTranslation);
        MaterialSwitch runtime = content.findViewById(R.id.dialogSwitchRuntime);
        MaterialSwitch webview = content.findViewById(R.id.dialogSwitchWebview);
        MaterialSwitch ads = content.findViewById(R.id.dialogSwitchAds);
        MaterialSwitch premium = content.findViewById(R.id.dialogSwitchPremium);
        MaterialSwitch debug = content.findViewById(R.id.dialogSwitchDebug);

        translation.setChecked(moduleConfig.isTranslationEnabled());
        runtime.setChecked(moduleConfig.isRuntimeTextTranslationSwitchEnabled());
        webview.setChecked(moduleConfig.isWebViewTranslationSwitchEnabled());
        ads.setChecked(moduleConfig.isAdRemovalEnabled());
        premium.setChecked(moduleConfig.isPremiumUnlockEnabled());
        debug.setChecked(moduleConfig.isDebugLogEnabled());

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.dialog_module_settings_title)
                .setView(content)
                .setNegativeButton(R.string.dialog_cancel, null)
                .setPositiveButton(R.string.dialog_save, (dialog, which) -> {
                    moduleConfig.save(this, translation.isChecked(), runtime.isChecked(),
                            webview.isChecked(), ads.isChecked(), debug.isChecked(), premium.isChecked());
                    updateStatus.setText(getString(R.string.update_saved));
                    // Mirror the freshly saved configuration onto the feature cards.
                    refreshFeatureSwitches();
                })
                .show();
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}