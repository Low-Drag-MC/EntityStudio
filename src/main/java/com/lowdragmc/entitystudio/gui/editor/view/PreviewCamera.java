package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Scene;
import java.util.Collection;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/** Aiming a preview viewport's camera at what is in it. */
public final class PreviewCamera {

    /** The nearest a framing comes: what a single point, or a subtree no bigger, is framed from. */
    public static final float CLOSEST = 1.5f;

    private PreviewCamera() {}

    /** Where a camera framing a subtree looks, and how far back it stands. */
    public record Framing(Vector3f center, float zoom) {}

    /**
     * Points {@code scene} at the middle of {@code root}'s subtree and pulls back far enough to
     * hold all of it. Does nothing for a subtree with no objects in it.
     */
    public static void frame(Scene scene, ESObject root) {
        Framing framing = framing(root);
        if (framing != null) {
            scene.setCenter(framing.center());
            scene.setZoom(framing.zoom());
        }
    }

    /**
     * What {@link #frame} aims at, or null for a subtree with no objects in it.
     *
     * <p>Bounds over object positions, not meshes: every preview here is a rig, and the joints are what an author wants
     * framed; a mesh's bounds would be the same box plus its skin.
     */
    @Nullable
    public static Framing framing(ESObject root) {
        return framing(List.of(root));
    }

    /** As {@link #framing(ESObject)}, holding every one of {@code roots}' subtrees: several objects selected. */
    @Nullable
    public static Framing framing(Collection<ESObject> roots) {
        float[] bounds = {
            Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE
        };
        boolean[] seen = {false};
        for (ESObject root : roots) {
            root.forEachInSubtree(object -> {
                Vector3f p = object.transform().worldPosition();
                bounds[0] = Math.min(bounds[0], p.x);
                bounds[1] = Math.min(bounds[1], p.y);
                bounds[2] = Math.min(bounds[2], p.z);
                bounds[3] = Math.max(bounds[3], p.x);
                bounds[4] = Math.max(bounds[4], p.y);
                bounds[5] = Math.max(bounds[5], p.z);
                seen[0] = true;
            });
        }
        if (!seen[0]) {
            return null;
        }
        Vector3f center =
                new Vector3f((bounds[0] + bounds[3]) / 2f, (bounds[1] + bounds[4]) / 2f, (bounds[2] + bounds[5]) / 2f);
        float extent = Math.max(bounds[4] - bounds[1], Math.max(bounds[3] - bounds[0], bounds[5] - bounds[2]));
        return new Framing(center, Math.max(CLOSEST, extent * 1.9f)); // headroom, not flush to the pane edges
    }
}
