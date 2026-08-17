package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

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
    @Nullable
    private final Entity host;

    public PrefabContext(BooleanSupplier playGate, boolean editor) {
        this(playGate, editor, null);
    }

    public PrefabContext(BooleanSupplier playGate, boolean editor, @Nullable Entity host) {
        this.playGate = playGate;
        this.editor = editor;
        this.host = host;
    }

    /** The world's host, for one entity — what a component moves and reads state from. */
    public static PrefabContext forEntity(Entity entity) {
        return new PrefabContext(() -> true, false, entity);
    }

    /**
     * The entity this tree is running on, or null when there is not one.
     *
     * <p>Null is ordinary: the editor previews a tree with no entity anywhere, and that is the case
     * this whole class exists to keep separate from the world. A component that needs an entity has
     * to cope with not having one rather than assume.
     */
    @Nullable
    public Entity hostEntity() {
        return host;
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
