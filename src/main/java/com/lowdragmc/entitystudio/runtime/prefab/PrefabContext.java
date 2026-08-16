package com.lowdragmc.entitystudio.runtime.prefab;

import java.util.function.BooleanSupplier;

/**
 * The host a prefab tree is living in — set on the ROOT object, read by components through
 * {@link ESObject#context()}.
 *
 * <p>It exists because the same component classes run in two hosts at once, in the same process:
 * the editor's preview (which must obey the editor's play/pause transport, and which wants extra
 * editor-only work such as mirroring the pose onto bone objects) and the world (which must not care
 * that an editor exists at all). A static flag cannot express that — pausing the editor would
 * freeze every entity in the world — so the answer has to travel with the tree.
 */
public final class PrefabContext {

    /** The world's host: always running, no editor affordances. */
    public static final PrefabContext WORLD = new PrefabContext(() -> true, false);

    private final BooleanSupplier playGate;
    private final boolean editor;

    public PrefabContext(BooleanSupplier playGate, boolean editor) {
        this.playGate = playGate;
        this.editor = editor;
    }

    /** Whether animation should advance this frame. */
    public boolean isPlaying() {
        return playGate.getAsBoolean();
    }

    /**
     * Whether this tree is being edited, as opposed to being run.
     *
     * <p>Editor-only work hangs off this: bone objects mirrored from the pose so they can be
     * selected and gizmo-dragged (design doc 17 §5), inspector refresh requests, and the transport.
     * An entity in the world pays for none of it.
     */
    public boolean isEditor() {
        return editor;
    }
}
