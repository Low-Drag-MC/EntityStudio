package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import java.util.HashMap;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * What each name something was built from resolved to, missing ones included: a name goes on naming the asset after it
 * is saved again, so only what it stood for tells that it was. Filled while building, only read after.
 */
final class AssetsRead {

    private final ClipResolver clipResolver;
    private final BlendSpaceResolver spaceResolver;
    private final Map<String, Clip> clips = new HashMap<>();
    private final Map<String, BlendSpace> spaces = new HashMap<>();

    AssetsRead(ClipResolver clipResolver, BlendSpaceResolver spaceResolver) {
        this.clipResolver = clipResolver;
        this.spaceResolver = spaceResolver;
    }

    /** Resolved once: a name asked for twice in one build is one clip, whatever is saved between the two. */
    @Nullable
    Clip clip(String name) {
        if (!clips.containsKey(name)) {
            clips.put(name, clipResolver.resolve(name));
        }
        return clips.get(name);
    }

    @Nullable
    BlendSpace space(String name) {
        if (!spaces.containsKey(name)) {
            spaces.put(name, spaceResolver.resolve(name));
        }
        return spaces.get(name);
    }

    boolean savedAgain() {
        for (var read : clips.entrySet()) {
            if (clipResolver.savedAgain(read.getKey(), read.getValue())) {
                return true;
            }
        }
        for (var read : spaces.entrySet()) {
            if (spaceResolver.savedAgain(read.getKey(), read.getValue())) {
                return true;
            }
        }
        return false;
    }
}
