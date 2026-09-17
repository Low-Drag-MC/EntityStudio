package com.lowdragmc.entitystudio.gui.editor.prefab;

import org.joml.Vector3f;
import oshi.util.tuples.Pair;

import java.util.List;

/** Line shapes several gizmos draw, so the marker for "a point" is one marker everywhere. */
public final class GizmoLines {

    private GizmoLines() {
    }

    /** Three axis-aligned segments through {@code at} — the marker for a single point. */
    public static void cross(List<Pair<Vector3f, Vector3f>> into, Vector3f at, float size) {
        into.add(new Pair<>(new Vector3f(at).sub(size, 0f, 0f), new Vector3f(at).add(size, 0f, 0f)));
        into.add(new Pair<>(new Vector3f(at).sub(0f, size, 0f), new Vector3f(at).add(0f, size, 0f)));
        into.add(new Pair<>(new Vector3f(at).sub(0f, 0f, size), new Vector3f(at).add(0f, 0f, size)));
    }
}
