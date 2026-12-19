package io.github.nicoenhance;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ModuleStateTest {

    @Test
    public void classify_unknownWhenNeverSeen() {
        assertEquals(ModuleState.VERDICT_UNKNOWN,
                ModuleState.classify(0L, ModuleState.CAPABILITY_ALL, ModuleState.CAPABILITY_COUNT));
    }

    @Test
    public void classify_healthyWhenFreshAndAllCapabilitiesReported() {
        long now = System.currentTimeMillis();
        assertEquals(ModuleState.VERDICT_HEALTHY,
                ModuleState.classify(now, ModuleState.CAPABILITY_ALL, ModuleState.CAPABILITY_COUNT));
    }

    @Test
    public void classify_degradedWhenFreshButMissingCapabilities() {
        long now = System.currentTimeMillis();
        assertEquals(ModuleState.VERDICT_DEGRADED,
                ModuleState.classify(now, ModuleState.CAP_SETTINGS_ENTRY, 1));
        assertEquals(ModuleState.VERDICT_DEGRADED,
                ModuleState.classify(now, ModuleState.CAPABILITY_ALL, ModuleState.CAPABILITY_COUNT - 1));
    }

    @Test
    public void classify_stoppedWhenHeartbeatIsStale() {
        long stale = System.currentTimeMillis() - ModuleState.HEARTBEAT_FRESH_MS - 60_000L;
        assertEquals(ModuleState.VERDICT_STOPPED,
                ModuleState.classify(stale, ModuleState.CAPABILITY_ALL, ModuleState.CAPABILITY_COUNT));
    }

    @Test
    public void classify_stoppedWhenHeartbeatIsAncient() {
        long ancient = System.currentTimeMillis() - ModuleState.HEARTBEAT_STALE_MS - 60_000L;
        assertEquals(ModuleState.VERDICT_STOPPED,
                ModuleState.classify(ancient, ModuleState.CAPABILITY_ALL, ModuleState.CAPABILITY_COUNT));
    }

    @Test
    public void classify_futureTimestampIsTreatedAsFresh() {
        long future = System.currentTimeMillis() + 60_000L;
        assertEquals(ModuleState.VERDICT_HEALTHY,
                ModuleState.classify(future, ModuleState.CAPABILITY_ALL, ModuleState.CAPABILITY_COUNT));
    }

    @Test
    public void capabilityHelpersIgnoreUnknownBits() {
        assertEquals(2, ModuleState.capabilityCount(
                ModuleState.CAP_AD_REMOVAL | ModuleState.CAP_PREFERENCE | (1 << 20)));
        assertEquals("2/" + ModuleState.CAPABILITY_COUNT,
                ModuleState.capabilitySummary(
                        ModuleState.CAP_AD_REMOVAL | ModuleState.CAP_PREFERENCE | (1 << 20)));
        assertEquals("0/" + ModuleState.CAPABILITY_COUNT, ModuleState.capabilitySummary(0));
    }
}
