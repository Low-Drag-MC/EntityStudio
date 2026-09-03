package com.lowdragmc.entitystudio.core.montage;

import com.lowdragmc.entitystudio.core.clip.Clip;
import org.jetbrains.annotations.Nullable;

/**
 * What a montage's root motion needs in order to be re-derived from a name: the montage, and the
 * clips its first slot track names.
 *
 * <p>The solver-side {@link com.lowdragmc.entitystudio.core.movement.layered.MontageRootMotionMove}
 * carries only the reference, because it travels in the move state and is rebuilt on every copy
 * that receives it — a simulated proxy, a rolled-back predictor — none of which were there when it
 * was created. Each side answers this from its own library.
 */
public interface MontageAssets {

    @Nullable
    Montage montage(String ref);

    @Nullable
    Clip clip(String name);
}
