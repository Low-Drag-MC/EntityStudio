package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.function.BooleanSupplier;

/**
 * The host a prefab tree is living in — set on the ROOT object, read by components through
 * {@link ESObject#context()}.
 *
 * <p>It exists because the same component classes run in several hosts at once, in the same process:
 * the editor's preview (which must obey the editor's play/pause transport, and which wants extra
 * editor-only work such as mirroring the pose onto bone objects), a client entity, and — since the
 * server got trees — a server entity, which has a different asset library from all of them. A static
 * flag cannot express that: pausing the editor would freeze every entity in the world, and a single
 * global resolver would hand the integrated server the client's meshes. So the answer has to travel
 * with the tree.
 */
public final class PrefabContext {

    /**
     * A tree nobody has placed: no entity, no host, and <b>no assets</b>.
     *
     * <p>The fallback {@link ESObject#context()} returns for a tree whose root was never given a
     * context. Resolving nothing is the honest answer — an unplaced tree has no side, so there is no
     * library it could correctly be asked about. Every real host sets one.
     */
    public static final PrefabContext DETACHED =
            new PrefabContext(() -> true, false, null, PrefabAssets.NONE);

    private final BooleanSupplier playGate;
    private final boolean editor;
    @Nullable
    private final Entity host;
    private final PrefabAssets.Resolver assets;
    private final BooleanSupplier controls;

    public PrefabContext(BooleanSupplier playGate, boolean editor, @Nullable Entity host,
                         PrefabAssets.Resolver assets) {
        this(playGate, editor, host, assets, () -> false);
    }

    /**
     * @param controls whether the components in this tree may <b>write to</b> the host entity rather
     *                 than only read it. Comes from the mount's {@code ESMountFlags.CONTROL},
     *                 because which prefab is in charge of an entity is a property of how it was
     *                 attached. Always false for an editor preview and for a tree nobody placed,
     *                 both of which have no host to be in charge of.
     *
     *                 <p>⚠️ <b>A supplier, not a boolean, and that is load-bearing.</b> It used to be
     *                 read once and frozen into the tree, while everything else asked the mount's
     *                 flags live — so changing a mount's flags without changing its prefab left the
     *                 two disagreeing. The tree is only rebuilt when the <i>prefab</i> changes
     *                 ({@code ESEntityInstances.sync}), so nothing ever refreshed the frozen copy,
     *                 and the result was the worst failure this codebase has: a mover that still
     *                 owned the body while {@code DrivenEntities} had stopped suppressing vanilla,
     *                 which is <b>two things moving one entity</b> — no throw, no log, just a body
     *                 travelling at twice the speed it animates at. Confirmed with a GameTest before
     *                 it was fixed; that test is {@code ESMountGameTest}.
     */
    public PrefabContext(BooleanSupplier playGate, boolean editor, @Nullable Entity host,
                         PrefabAssets.Resolver assets, BooleanSupplier controls) {
        this.playGate = playGate;
        this.editor = editor;
        this.host = host;
        this.assets = assets;
        this.controls = controls;
    }

    /**
     * Whether this tree's components may write to {@link #hostEntity()} — asked <b>every time</b>,
     * because a mount's flags can change without its prefab changing.
     *
     * <p>The one question a movement component asks before deciding whether it is a driver or an
     * observer. Two prefabs on the same entity can disagree about where it should be; this is what
     * says which of them gets to act on that.
     */
    public boolean controlsHost() {
        return host != null && controls.getAsBoolean();
    }

    /**
     * The world's host, for one entity — what a component moves and reads state from.
     *
     * <p>The side comes from the entity's own level, which is the only place it can honestly come
     * from: the same entity id exists on both sides of a single-player game, in one process, and
     * the two want different libraries.
     *
     * <p>{@code controls} has no default on purpose. It was overloaded to mean "false unless you
     * say otherwise", which reads as a safe default and is not one: the caller that forgets it
     * builds a tree whose mover silently observes an entity it was attached to in order to move.
     * There is exactly one caller, it knows the mount, and it says so.
     */
    public static PrefabContext forEntity(Entity entity, BooleanSupplier controls) {
        return new PrefabContext(() -> true, false, entity,
                PrefabAssets.of(entity.level().isClientSide), controls);
    }

    /** The editor's host: its own transport, its own affordances, and the client's library. */
    public static PrefabContext forEditor(BooleanSupplier playGate) {
        return new PrefabContext(playGate, true, null, PrefabAssets.of(true));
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

    /**
     * The library this tree may ask about assets.
     *
     * <p>Never null and never global. A server tree gets a resolver that answers structure and
     * refuses geometry; a client tree gets the whole library; an unplaced tree gets nothing.
     */
    public PrefabAssets.Resolver assets() {
        return assets;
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
