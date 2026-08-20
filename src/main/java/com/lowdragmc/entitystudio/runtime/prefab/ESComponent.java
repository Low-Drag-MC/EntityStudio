package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.syncdata.IPersistedSerializable;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;

/**
 * A component attached to an {@link ESObject} — the Unity Component analog and the framework's
 * primary extension point: rendering, animation, collision (P2), FX all attach here. Components are
 * pure behavior + data; the object owns the transform and the hierarchy.
 *
 * <p><b>There is no {@code draw} here</b> (design doc 17 §3'.1). Every component exists on both
 * sides — the server has to know that an object carries a renderer, which bone it hangs off and how
 * big it is — but only the client executes a draw. So drawing is a <i>capability</i> a component
 * may additionally implement ({@code client/prefab/IPrefabRenderer}), and this base class holds
 * only structure and state. The same reasoning is why Unreal's dedicated server still owns its
 * SkeletalMeshComponents.
 *
 * <p><b>Annotated fields are the component's data.</b> {@link IConfigurable} turns
 * {@code @Configurable} fields into inspector rows and {@link IPersistedSerializable} writes the
 * same fields (plus {@code @Persisted} ones) to NBT, so the usual component declares its state once
 * and writes no serialization code. Annotations are here to remove boilerplate, not to be
 * mandatory: anything genuinely awkward to express — dynamic row counts, reference remapping,
 * the replication payload — stays an ordinary method.
 */
public abstract class ESComponent implements IConfigurable, IPersistedSerializable {
    @Nullable
    protected ESObject owner;

    /** Stable registry key used for serialization dispatch (see {@link ESComponents}). */
    public abstract String type();

    @Override
    public String getConfigurableName() {
        return type();
    }

    void setOwner(@Nullable ESObject owner) {
        this.owner = owner;
    }

    @Nullable
    public ESObject owner() {
        return owner;
    }

    /**
     * The asset library <b>of the side this component's tree is on</b>.
     *
     * <p>Never a global: the same class runs in the editor, on a client entity and on a server
     * entity in one process, and the three have different libraries — the server's deliberately
     * answers structure and refuses geometry. The answer travels with the tree
     * ({@link PrefabContext#assets()}), so a component gets the right one by asking rather than by
     * being on the right side.
     *
     * <p>A component with no owner resolves nothing, which is the honest answer: it is not in a
     * tree, so there is no host whose library it could mean.
     */
    protected PrefabAssets.Resolver assets() {
        return owner == null ? PrefabAssets.NONE : owner.context().assets();
    }

    /** Called once the component is on an object; the owner is set by then. */
    public void onAttach() {
    }

    public void onDetach() {
    }

    /**
     * Advances one simulation tick. <b>Both sides run this.</b>
     *
     * <p>The only clock a component gets from the base class, because it is the only one both sides
     * have. There is no per-frame hook at all: advancing by the <i>display's</i> clock is
     * {@code client/prefab/IPrefabAnimator} and drawing is {@code client/prefab/IPrefabDrawer},
     * both separate objects registered against a component type. A method named after one side's
     * clock, on a class the other side loads, is what made a component two things at once.
     *
     * <p>What a component may have instead is an {@code advance(float seconds)} — an amount of time
     * rather than a frame — which both sides can call, and which is how a server-authoritative
     * montage will drive the same code the client's animator does.
     */
    public void updateTick() {
    }

    /**
     * <b>The last few ticks did not happen.</b> Called after a movement correction rolled the
     * simulation back and replayed it.
     *
     * <p>The simulation itself needs nothing from this — its state is restored and its inputs are
     * re-run, which is what makes it a simulation. This is for everything that <i>watched</i> it and
     * cannot be re-run: a playhead that advanced, an effect that was spawned, a sound that started,
     * a value cached because recomputing it was expensive. Those were produced from a history that
     * has just been withdrawn.
     *
     * <p>Called at most once per correction, not once per replayed tick — a component reacting to it
     * should treat it as "resynchronise", not as "step backwards N times".
     *
     * <p>Unreal's {@code UMoverComponent::OnSimulationRollback}, which exists for exactly this and
     * whose first act is to invalidate its blackboard. Ours has no blackboard to invalidate
     * ({@code MoveEnv} is re-sampled every tick), so what is left is telling the watchers.
     */
    public void onSimulationRollback() {
    }

    /**
     * Rewrites this component's {@link ESObjectRef}s after a deep copy re-minted the tree's uuids.
     *
     * <p>Instantiating a prefab has to leave every internal reference pointing inside the new
     * instance; a reference left pointing at the template would make a thousand entities share one
     * character's bones.
     */
    public void remapReferences(Map<UUID, UUID> oldToNew) {
    }

    // ---- authored data (the asset) ----

    /**
     * The component's authored state — <b>the fields it annotated</b>.
     *
     * <p>{@code @Configurable} declares a field authored (inspector row + persisted) and
     * {@code @Persisted} declares it persisted only; between them a component normally writes no
     * serialization code at all. What still belongs in Java is the data that is not a field in the
     * first place — a row count derived from a mesh, a reference fixed up after a copy — and those
     * stay as methods rather than being contorted into annotations.
     *
     * <p><b>Not the replicated state.</b> {@link #serializeState()} is a different payload with
     * different rules and is written by hand on purpose: this one is a <i>format</i>, that one is a
     * <i>protocol</i> (see {@link #serializeState()}).
     *
     * <p>Left overridable on purpose. Every component that ships here is annotation-driven, but
     * "declare the fields and stop" is meant to be the easy path, not the only one — a component
     * whose state genuinely is not a set of fields should write the tag itself rather than have the
     * shape bent until an annotation fits it.
     */
    public CompoundTag serialize() {
        return serializeNBT(ESRegistries.lookup());
    }

    public void deserialize(CompoundTag tag) {
        deserializeNBT(ESRegistries.lookup(), tag);
    }

    // ---- replicated state (design doc 17 §3'.3, D8) ----

    /**
     * Whether this component's live state should be replicated to clients.
     *
     * <p><b>Opt-in, and false by default.</b> Replicating every component's state by default is the
     * standard route to a slow server: most components are entirely derivable on the client from
     * the prefab plus the entity's own motion, and sending them buys a second source of truth that
     * can disagree with the first. A component overrides this only when the server genuinely
     * decides something a client cannot.
     */
    public boolean replicatesState() {
        return false;
    }

    /**
     * The state to replicate, when {@link #replicatesState()}. Null means "nothing changed".
     *
     * <p><b>Written by hand, deliberately — annotations do not belong here.</b> This is a
     * <i>protocol</i>, while {@link #serialize()} is a <i>format</i>, and the two disagree about the
     * same fields: the asset omits an empty layer set (absent means "no overlay"), the wire must
     * send it (absent would mean "unchanged", so taking a weapon away would say nothing). One set of
     * field annotations cannot hold two meanings of absent. It is also called every frame, where
     * reflecting over the class each time is the wrong cost model.
     */
    @Nullable
    public CompoundTag serializeState() {
        return null;
    }

    /** Applies replicated state on the receiving side. */
    public void deserializeState(CompoundTag tag) {
    }
}
