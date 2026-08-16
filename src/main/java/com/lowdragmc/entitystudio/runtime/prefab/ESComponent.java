package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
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
 * <p>{@link IConfigurable}: fields annotated {@code @Configurable} appear in the inspector
 * automatically when the owning object is selected.
 */
public abstract class ESComponent implements IConfigurable {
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

    /** Called once the component is on an object; the owner is set by then. */
    public void onAttach() {
    }

    public void onDetach() {
    }

    public void updateFrame(float partialTicks) {
    }

    public void updateTick() {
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

    public abstract CompoundTag serialize();

    public abstract void deserialize(CompoundTag tag);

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

    /** The state to replicate, when {@link #replicatesState()}. Null means "nothing changed". */
    @Nullable
    public CompoundTag serializeState() {
        return null;
    }

    /** Applies replicated state on the receiving side. */
    public void deserializeState(CompoundTag tag) {
    }
}
