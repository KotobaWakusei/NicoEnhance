package io.github.nicoenhance;

import android.content.ContentResolver;
import android.content.Context;
import android.os.Bundle;

import static io.github.nicoenhance.ModuleConstants.CONFIG_URI;

/**
 * Reads the module's runtime state from {@link ConfigProvider}.
 *
 * <p>Kept separate from {@link ModuleConfig} because the two answer different questions:
 * {@code ModuleConfig} holds the user's feature toggles, this holds evidence about whether the
 * module is actually alive inside the target app.</p>
 */
final class ModuleStateReader {

    private ModuleStateReader() {
        // utility class, not meant to be instantiated
    }

    /**
     * Read the current state snapshot.
     *
     * <p>Never throws: a provider that is missing (module not installed / provider killed)
     * yields an "unknown" snapshot, which the UI renders as "not yet detected" rather than
     * crashing the settings screen.</p>
     */
    static ModuleStateSnapshot read(Context context) {
        if (context == null) return new ModuleStateSnapshot(0L, 0L, 0, 0);
        try {
            ContentResolver resolver = context.getContentResolver();
            Bundle bundle = resolver.call(CONFIG_URI, ModuleConstants.METHOD_GET_STATE, null, null);
            return ModuleState.fromBundle(bundle);
        } catch (Throwable ignored) {
            return new ModuleStateSnapshot(0L, 0L, 0, 0);
        }
    }
}
