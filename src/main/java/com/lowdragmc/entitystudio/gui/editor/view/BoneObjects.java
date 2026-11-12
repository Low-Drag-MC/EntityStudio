package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * A rig's bone objects by joint, found once per set of refs, tree and structure: a ref's {@link ESObjectRef#resolve} walks
 * the whole tree, and a viewport drawing a rig asks for every bone and its parent each frame (some 800 walks a frame for a
 * 270-bone rig).
 */
public final class BoneObjects {

    @Nullable
    private ESObject[] found;
    /** What each was found from: a ref is pointed elsewhere in place ({@link ESObjectRef#set}) */
    @Nullable
    private UUID[] targets;

    @Nullable
    private ESObjectRef[] of;

    @Nullable
    private ESObject in;

    private int epoch;

    /** Joint {@code joint}'s object under {@code root}, or null where there is none. */
    @Nullable
    public ESObject get(ESObjectRef[] bones, int joint, ESObject root) {
        if (joint < 0 || joint >= bones.length || bones[joint] == null) {
            return null;
        }
        if (found == null || of != bones || in != root || epoch != root.structureEpoch()) {
            found = new ESObject[bones.length];
            targets = new UUID[bones.length];
            for (int i = 0; i < bones.length; i++) {
                targets[i] = bones[i] == null ? null : bones[i].target();
                found[i] = bones[i] == null ? null : bones[i].resolve(root);
            }
            of = bones;
            in = root;
            epoch = root.structureEpoch();
        } else if (!Objects.equals(targets[joint], bones[joint].target())) {
            targets[joint] = bones[joint].target();
            found[joint] = bones[joint].resolve(root);
        }
        return found[joint];
    }
}
