package io.github.nicoenhance;

/**
 * Immutable snapshot of the module's runtime state as reported by the target process.
 *
 * <p>Produced by {@link ModuleState#fromBundle(android.os.Bundle)} and consumed by the UI to
 * render the status card. Kept as a separate value type so the UI never has to reason about
 * raw timestamps or bitmasks.</p>
 */
final class ModuleStateSnapshot {

    /** Epoch millis of the last heartbeat, 0 when the target was never seen. */
    final long lastHeartbeatTs;

    /** Epoch millis of the first heartbeat, 0 when the target was never seen. */
    final long firstSeenTs;

    /** Bitmask of installed hook families ({@link ModuleState} {@code CAP_*} flags). */
    final int capabilities;

    /** Number of hook families the target reported on. */
    final int reportedHookGroups;

    ModuleStateSnapshot(long lastHeartbeatTs, long firstSeenTs, int capabilities, int reportedHookGroups) {
        this.lastHeartbeatTs = lastHeartbeatTs;
        this.firstSeenTs = firstSeenTs;
        this.capabilities = capabilities;
        this.reportedHookGroups = reportedHookGroups;
    }

    /** Never observed the target process at all. */
    boolean isUnknown() {
        return lastHeartbeatTs <= 0L;
    }

    /** The verdict this snapshot maps to. */
    int verdict() {
        return ModuleState.classify(lastHeartbeatTs, firstSeenTs, capabilities, reportedHookGroups);
    }

    /** Milliseconds since the last heartbeat, 0 when unknown. */
    long heartbeatAgeMs() {
        if (lastHeartbeatTs <= 0L) return 0L;
        long age = System.currentTimeMillis() - lastHeartbeatTs;
        return age < 0L ? 0L : age;
    }
}
