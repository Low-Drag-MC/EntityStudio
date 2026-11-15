package com.lowdragmc.entitystudio.runtime.preload;

import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;

/**
 * Something a preload loaded, which unloading the prefab lets go of (doc 66 §7.1). Two are equal when they are the same
 * thing, so what another preloaded prefab loaded too stays.
 *
 * <p>Let go of, not thrown away: whatever still uses it — a body in the world — keeps it, and it is the same object
 * the next one asking gets; what nothing uses is freed.
 */
public interface Preloaded {

    /** On the side's game thread. */
    void release(ESAssets library);

    /** Held again: preloaded once more. On the side's game thread. */
    void keep(ESAssets library);

    /** An asset of the side's library, and what is derived from it. */
    record Asset(ESAssetKind<?> kind, String ref) implements Preloaded {
        @Override
        public void release(ESAssets library) {
            library.release(kind, ref);
        }

        @Override
        public void keep(ESAssets library) {
            library.keep(kind, ref);
        }
    }
}
