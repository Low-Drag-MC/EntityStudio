package com.lowdragmc.entitystudio.runtime.sequence;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Where an editor previews a sequence (doc 69 §31, §32): inside a scene, its roles played by the scene's objects
 * ({@link SequenceBinding#sceneObject}), laid out in the scene's own numbers — at the scene's origin unless the author
 * put it on one of its anchors or somewhere else. Read by an editor, and by a {@link SequencePlayerComponent} in that
 * scene, which lays the sequence out there by default; anywhere else a game plays it wherever it is played, on whoever
 * is bound.
 *
 * @param scene  the scene's id; empty for the editor's own world, where the preview is laid out by the tab alone
 * @param anchor the scene's anchor the sequence is laid out on, by its id there; null for {@code at}
 * @param at     with no anchor, where it is laid out, in the scene's numbers: the scene's origin, {@link Vec3#ZERO}, as
 *               the author found it
 * @param yaw    with no anchor, the way it faces there, in degrees as an entity's
 * @implNote Unreal edits a level sequence in the level its bindings name, its keys in the level's numbers unless a
 *     transform origin is given; here the scene is only where it is looked at, its origin the default origin.
 */
public record SequencePreviewScene(String scene, @Nullable UUID anchor, Vec3 at, float yaw) {

    public static final SequencePreviewScene NONE = new SequencePreviewScene("", null, Vec3.ZERO, 0f);

    private static final String SCENE_KEY = "scene";
    private static final String ANCHOR_KEY = "anchor";
    private static final String AT_KEY = "at";
    private static final String YAW_KEY = "yaw";

    public SequencePreviewScene {
        scene = scene == null ? "" : scene;
        at = at == null || !Double.isFinite(at.x) || !Double.isFinite(at.y) || !Double.isFinite(at.z) ? Vec3.ZERO : at;
        yaw = Float.isFinite(yaw) ? yaw : 0f;
        if (scene.isEmpty() || anchor != null) {
            at = Vec3.ZERO;
            yaw = 0f;
        }
        if (scene.isEmpty()) {
            anchor = null;
        }
    }

    /** Laid out at the scene's origin. */
    public static SequencePreviewScene of(String scene) {
        return new SequencePreviewScene(scene, null, Vec3.ZERO, 0f);
    }

    public boolean isNone() {
        return scene.isEmpty();
    }

    /** Laid out at the scene's origin, neither on an anchor nor moved off it. */
    public boolean atSceneOrigin() {
        return anchor == null && at.equals(Vec3.ZERO) && yaw == 0f;
    }

    /** Null for none, or for a name no scene could have. */
    @Nullable
    public ResourceLocation sceneId() {
        return scene.isEmpty() ? null : ResourceLocation.tryParse(scene);
    }

    public SequencePreviewScene onAnchor(@Nullable UUID anchor) {
        return new SequencePreviewScene(scene, anchor, Vec3.ZERO, 0f);
    }

    public SequencePreviewScene laidOutAt(Vec3 at, float yaw) {
        return new SequencePreviewScene(scene, null, at, yaw);
    }

    public CompoundTag write() {
        CompoundTag tag = new CompoundTag();
        if (scene.isEmpty()) {
            return tag;
        }
        tag.putString(SCENE_KEY, scene);
        if (anchor != null) {
            tag.putUUID(ANCHOR_KEY, anchor);
        } else if (!atSceneOrigin()) {
            ListTag list = new ListTag();
            list.add(DoubleTag.valueOf(at.x));
            list.add(DoubleTag.valueOf(at.y));
            list.add(DoubleTag.valueOf(at.z));
            tag.put(AT_KEY, list);
            tag.putFloat(YAW_KEY, yaw);
        }
        return tag;
    }

    public static SequencePreviewScene read(CompoundTag tag) {
        ListTag at = tag.getList(AT_KEY, Tag.TAG_DOUBLE);
        return new SequencePreviewScene(
                tag.getString(SCENE_KEY),
                tag.hasUUID(ANCHOR_KEY) ? tag.getUUID(ANCHOR_KEY) : null,
                at.size() == 3 ? new Vec3(at.getDouble(0), at.getDouble(1), at.getDouble(2)) : Vec3.ZERO,
                tag.getFloat(YAW_KEY));
    }
}
