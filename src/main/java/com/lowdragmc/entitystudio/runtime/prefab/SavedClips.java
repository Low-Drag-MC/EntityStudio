package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.runtime.asset.BlendSpaceCodec;
import com.lowdragmc.entitystudio.runtime.asset.ClipCodec;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Function;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * What a clip or a blend space was saved as since a reference resolved to it: another object under the reference, and
 * one that says something else. Saving any clip has the editor's library let go of them all, and read an unchanged file
 * into a new object: no reason to start over what plays it.
 */
final class SavedClips {

    /** For each object held, the last one it was compared with, so a crowd holding it has the two compared once. */
    private static final Map<Object, Compared> COMPARED = Collections.synchronizedMap(new WeakHashMap<>());

    private record Compared(WeakReference<Object> with, boolean same) {}

    private SavedClips() {}

    /**
     * @param held what {@code ref} resolved to, null for nothing
     * @return null when it was not saved again; one that is no more was not
     */
    @Nullable
    static Clip savedSince(ESAssets library, String ref, @Nullable Clip held) {
        return unlessSame(library.getKnown(ESAssetKinds.CLIP, ref), held, ClipCodec::write);
    }

    /** As the clip's. */
    @Nullable
    static BlendSpace savedSince(ESAssets library, String ref, @Nullable BlendSpace held) {
        return unlessSame(library.getKnown(ESAssetKinds.BLEND_SPACE, ref), held, BlendSpaceCodec::write);
    }

    @Nullable
    private static <T> T unlessSame(@Nullable T now, @Nullable T held, Function<T, CompoundTag> content) {
        if (now == null || now == held) {
            return null;
        }
        if (held == null) {
            return now;
        }
        Compared last = COMPARED.get(held);
        if (last == null || last.with.get() != now) {
            boolean same = content.apply(now).equals(content.apply(held));
            last = new Compared(new WeakReference<>(now), same);
            COMPARED.put(held, last);
        }
        return last.same ? null : now;
    }
}
