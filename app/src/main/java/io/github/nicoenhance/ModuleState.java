package io.github.nicoenhance;

import android.os.Bundle;

/**
 * Structured, evidence-based description of whether the module is actually running inside the
 * target app — replacing the old "last hook timestamp within 24 hours" boolean.
 *
 * <p>Why the old check was wrong: a single {@code markActive} timestamp could not distinguish
 * <em>injected and healthy</em> from <em>injected once, then crashed / was disabled / the target
 * process died</em>. Worse, the 24-hour window meant a module that had been working for a week
 * and then stopped working still displayed "已激活" for a full day. The user got a green light
 * for a broken module.</p>
 *
 * <p>The new model keeps two independent signals:</p>
 * <ul>
 *   <li><b>Heartbeat</b> — the target process re-reports on a timer while it is alive. A fresh
 *       heartbeat means the hooks are installed <em>right now</em>; a stale one means the target
 *       process died or was force-stopped.</li>
 *   <li><b>Capability report</b> — the target process reports which hook families actually
 *       installed successfully. This turns "the module is loaded" into "the module is loaded
 *       <em>and these features are alive</em>", which is the question a user actually has.</li>
 * </ul>
 *
 * <p>States are derived from those signals by {@link #classify(long, long, int, int)}, never
 * guessed by the UI. The UI only renders what this class reports.</p>
 */
final class ModuleState {

    /**
     * Heartbeat freshness thresholds, in milliseconds.
     *
     * <p>The target process reports a heartbeat on every Activity resume and on a periodic
     * timer. {@link #HEARTBEAT_FRESH_MS} is generous enough to survive a backgrounded app for
     * a while (the user may be reading a video for minutes without resuming), but tight enough
     * that a force-stopped target is noticed within a minute rather than a day.</p>
     */
    static final long HEARTBEAT_FRESH_MS = 2L * 60L * 1000L;

    /** Beyond this the heartbeat is treated as gone entirely (target was never seen). */
    static final long HEARTBEAT_STALE_MS = 24L * 60L * 60L * 1000L;

    /** Heartbeat cadence the target process aims for. */
    static final long HEARTBEAT_INTERVAL_MS = 30L * 1000L;

    /** How many hook families the target process reports on. */
    static final int CAPABILITY_COUNT = 5;

    /** Capability bit flags, matching the hook-group names used by the injector. */
    static final int CAP_SETTINGS_ENTRY = 1;
    static final int CAP_AD_REMOVAL = 1 << 1;
    static final int CAP_COMPOSE_TEXT = 1 << 2;
    static final int CAP_PREFERENCE = 1 << 3;
    static final int CAP_PREMIUM_UNLOCK = 1 << 4;

    /** Everything the injector can report. */
    static final int CAPABILITY_ALL =
            CAP_SETTINGS_ENTRY | CAP_AD_REMOVAL | CAP_COMPOSE_TEXT | CAP_PREFERENCE | CAP_PREMIUM_UNLOCK;

    /** Verdict kinds, ordered from best to worst. */
    static final int VERDICT_HEALTHY = 0;
    static final int VERDICT_DEGRADED = 1;
    static final int VERDICT_STOPPED = 2;
    static final int VERDICT_UNKNOWN = 3;

    private ModuleState() {
        // value holder, not meant to be instantiated
    }

    /**
     * Classify the current module state.
     *
     * @param lastHeartbeatTs epoch millis of the most recent heartbeat, 0 if never seen
     * @param firstSeenTs     epoch millis of the very first heartbeat, 0 if never seen
     * @param capabilities    bitmask of installed hook families
     * @param reportedCount   number of hook families the target reported (may be less than
     *                         {@link #CAPABILITY_COUNT} when some groups are still retrying)
     * @return one of the {@code VERDICT_*} constants
     */
    static int classify(long lastHeartbeatTs, long firstSeenTs, int capabilities, int reportedCount) {
        if (lastHeartbeatTs <= 0L) return VERDICT_UNKNOWN;

        long age = System.currentTimeMillis() - lastHeartbeatTs;
        if (age < 0L) {
            // Clock moved backwards (or the target's clock is ahead). Treat as fresh rather
            // than reporting a bogus stale state.
            age = 0L;
        }
        if (age > HEARTBEAT_STALE_MS) return VERDICT_STOPPED;

        if (age <= HEARTBEAT_FRESH_MS) {
            // Fresh heartbeat: healthy when every family reported, degraded when some are
            // still missing (the target may still be installing them).
            if (reportedCount >= CAPABILITY_COUNT && capabilities == CAPABILITY_ALL) {
                return VERDICT_HEALTHY;
            }
            return VERDICT_DEGRADED;
        }

        // Stale but not ancient: the target process is gone (force-stopped / crashed) but we
        // have proof it worked before. This is the case the old 24h window reported as
        // "still active" — now it is reported as stopped.
        return VERDICT_STOPPED;
    }

    /** True when the verdict means "the hooks are running right now". */
    static boolean isRunning(int verdict) {
        return verdict == VERDICT_HEALTHY || verdict == VERDICT_DEGRADED;
    }

    /**
     * Human-readable capability summary, e.g. "3/5". Returns "0/5" when nothing is known.
     */
    static String capabilitySummary(int capabilities) {
        int count = 0;
        for (int i = 0; i < CAPABILITY_COUNT; i++) {
            if ((capabilities & (1 << i)) != 0) count++;
        }
        return count + "/" + CAPABILITY_COUNT;
    }

    /**
     * Number of capability families currently reported as installed.
     */
    static int capabilityCount(int capabilities) {
        int count = 0;
        for (int i = 0; i < CAPABILITY_COUNT; i++) {
            if ((capabilities & (1 << i)) != 0) count++;
        }
        return count;
    }

    /**
     * Read a module-state snapshot from a provider bundle.
     *
     * @return the snapshot, never null
     */
    static ModuleStateSnapshot fromBundle(Bundle bundle) {
        if (bundle == null) {
            return new ModuleStateSnapshot(0L, 0L, 0, 0);
        }
        return new ModuleStateSnapshot(
                bundle.getLong(ModuleConstants.KEY_LAST_HEARTBEAT_TS, 0L),
                bundle.getLong(ModuleConstants.KEY_FIRST_HEARTBEAT_TS, 0L),
                bundle.getInt(ModuleConstants.KEY_CAPABILITIES, 0),
                bundle.getInt(ModuleConstants.KEY_REPORTED_HOOK_GROUPS, 0));
    }
}
