package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * An object's own position, rotation and scale as they were, put back exactly: what an undo of a move or a gizmo drag
 * restores. Worked out again from where the object stands in the world, they came back a float off.
 */
public record TransformSnapshot(Vector3f position, Quaternionf rotation, Vector3f scale) {

    public static TransformSnapshot of(ESTransform transform) {
        return new TransformSnapshot(
                new Vector3f(transform.localPosition()),
                new Quaternionf(transform.localRotation()),
                new Vector3f(transform.localScale()));
    }

    public void applyTo(ESTransform transform) {
        transform.localPosition(new Vector3f(position));
        transform.localRotation(new Quaternionf(rotation));
        transform.localScale(new Vector3f(scale));
    }
}
