package com.lowdragmc.entitystudio.runtime.sequence;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Where an editor previews a sequence (doc 69 §31): inside a scene, laid out from one of its objects (an anchor, as a
 * rule), its roles played by the scene's objects ({@link SequenceBinding#sceneObject}). Only an editor reads it: a game
 * plays the sequence wherever it is played, on whoever is bound.
 *
 * @param scene  the scene's id; empty for the editor's own world, where the preview has always been
 * @param origin the id of the scene's object the sequence is laid out from; null for in front of the camera
 * @implNote Unreal edits a level sequence in the level its bindings name; here the sequence names nobody, so the scene
 *     is only where it is looked at.
 */
public record SequencePreviewScene(String scene, @Nullable UUID origin) {

    public static final SequencePreviewScene NONE = new SequencePreviewScene("", null);

    private static final String SCENE_KEY = "scene";
    private static final String ORIGIN_KEY = "origin";

    public SequencePreviewScene {
        scene = scene == null ? "" : scene;
        if (scene.isEmpty()) {
            origin = null;
        }
    }

    public boolean isNone() {
        return scene.isEmpty();
    }

    /** Null for none, or for a name no scene could have. */
    @Nullable
    public ResourceLocation sceneId() {
        return scene.isEmpty() ? null : ResourceLocation.tryParse(scene);
    }

    public SequencePreviewScene withOrigin(@Nullable UUID object) {
        return new SequencePreviewScene(scene, object);
    }

    public CompoundTag write() {
        CompoundTag tag = new CompoundTag();
        if (!scene.isEmpty()) {
            tag.putString(SCENE_KEY, scene);
            if (origin != null) {
                tag.putUUID(ORIGIN_KEY, origin);
            }
        }
        return tag;
    }

    public static SequencePreviewScene read(CompoundTag tag) {
        return new SequencePreviewScene(
                tag.getString(SCENE_KEY), tag.hasUUID(ORIGIN_KEY) ? tag.getUUID(ORIGIN_KEY) : null);
    }
}
