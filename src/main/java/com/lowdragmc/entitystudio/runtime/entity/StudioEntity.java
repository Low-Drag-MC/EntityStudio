package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.runtime.animation.AnimContext;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAttachment;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * An entity that <b>is a prefab instance</b> (design doc 17 D1): it carries one prefab reference,
 * and the client instantiates that tree and renders it. Everything an entity can look like — which
 * meshes, which bone a sword hangs off, which blueprint drives it — is a property of the prefab,
 * not of this class.
 *
 * <p>Replication is graded exactly as doc 17 §3'.3 prescribes, cheapest tier first:
 * <ol>
 *   <li><b>baseline</b> — {@link #prefabRef()}. The overwhelming majority of entities are exactly
 *       their prefab, and for them one string is the whole appearance.</li>
 *   <li><b>structural deltas</b> — {@link PrefabAttachment}s: "additionally, a sword on hand.R".
 *       A small idempotent set, re-sent whole, not a stream of edits.</li>
 *   <li><b>component state</b> — <b>opt-in</b>, and only what a client genuinely cannot derive
 *       ({@code ESComponent.replicatesState}). Replicating everything by default is the standard
 *       route to a slow server.</li>
 * </ol>
 *
 * <p>Assets are still never replicated and never touched by the server (doc 16 §4.1): all four
 * synched fields are strings and small tags, and every mesh, clip and graph lives on the client
 * that draws it.
 *
 * <p>Authored context values ride in one {@code CompoundTag}. Derived values (speed, grounded) are
 * deliberately <b>not</b> in there: each client recomputes them from entity state it already
 * receives (doc 16 §2.2).
 */
public class StudioEntity extends Entity {

    private static final EntityDataAccessor<String> PREFAB_REF =
            SynchedEntityData.defineId(StudioEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<CompoundTag> STRUCTURE =
            SynchedEntityData.defineId(StudioEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> COMPONENT_STATE =
            SynchedEntityData.defineId(StudioEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> AUTHORED =
            SynchedEntityData.defineId(StudioEntity.class, EntityDataSerializers.COMPOUND_TAG);

    /** Authored float that makes the server walk this entity forward, in blocks per second. */
    public static final String WALK_SPEED = "WalkSpeed";
    /** Component type whose replicated state carries the blueprint an entity plays. */
    public static final String ANIMATION_BLUEPRINT = "animation_blueprint";

    /** Client-side interpolation target — see {@link #lerpTo}. */
    private double lerpX, lerpY, lerpZ;
    private float lerpYRot;
    private int lerpSteps;

    public StudioEntity(EntityType<? extends StudioEntity> type, Level level) {
        super(type, level);
        this.noPhysics = false;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(PREFAB_REF, "");
        builder.define(STRUCTURE, new CompoundTag());
        builder.define(COMPONENT_STATE, new CompoundTag());
        builder.define(AUTHORED, new CompoundTag());
    }

    // ---- tier 1: the prefab (a path only; resolution is the client's problem)

    public String prefabRef() {
        return entityData.get(PREFAB_REF);
    }

    public void setPrefabRef(String prefabRef) {
        entityData.set(PREFAB_REF, prefabRef);
    }

    // ---- tier 2: structural attachments

    public CompoundTag structure() {
        return entityData.get(STRUCTURE);
    }

    /** Adds or replaces an attachment. Re-sending an identical one changes nothing on the client. */
    public void attach(PrefabAttachment attachment) {
        CompoundTag tag = structure().copy();
        tag.put(attachment.id(), attachment.serialize());
        entityData.set(STRUCTURE, tag);
    }

    public boolean detach(String id) {
        CompoundTag tag = structure().copy();
        if (!tag.contains(id)) {
            return false;
        }
        tag.remove(id);
        entityData.set(STRUCTURE, tag);
        return true;
    }

    // ---- tier 3: opt-in component state

    public CompoundTag componentState() {
        return entityData.get(COMPONENT_STATE);
    }

    /**
     * Overrides one component's state on one object of the instantiated tree.
     *
     * @param objectName name of the object in the prefab, or empty for the root
     * @param type       the component's registry type
     */
    public void setComponentState(String objectName, String type, CompoundTag state) {
        CompoundTag all = componentState().copy();
        CompoundTag perObject = all.getCompound(objectName);
        perObject.put(type, state);
        all.put(objectName, perObject);
        entityData.set(COMPONENT_STATE, all);
    }

    /** Convenience for the common case: play this blueprint instead of the prefab's own. */
    public void setBlueprintOverride(String blueprintRef) {
        if (blueprintRef == null || blueprintRef.isEmpty()) {
            return;
        }
        CompoundTag state = new CompoundTag();
        state.putString("blueprint", blueprintRef);
        setComponentState("", ANIMATION_BLUEPRINT, state);
    }

    public String blueprintOverride() {
        return componentState().getCompound("").getCompound(ANIMATION_BLUEPRINT).getString("blueprint");
    }

    // ---- authored context slots

    public CompoundTag authored() {
        return entityData.get(AUTHORED);
    }

    public void setAuthoredFloat(String name, float value) {
        CompoundTag tag = authored().copy();
        tag.putFloat(name, value);
        entityData.set(AUTHORED, tag);
    }

    public void setAuthoredBool(String name, boolean value) {
        CompoundTag tag = authored().copy();
        tag.putBoolean(name, value);
        entityData.set(AUTHORED, tag);
    }

    public float authoredFloat(String name, float fallback) {
        CompoundTag tag = authored();
        return tag.contains(name, Tag.TAG_FLOAT) ? tag.getFloat(name) : fallback;
    }

    /**
     * Merges every authored slot into {@code context}.
     *
     * <p>Types come from the tag's own ids rather than from a schema, because the slice has no
     * schema yet (doc 16 Q1 — deliberately deferred until there is something to design against).
     */
    public void mergeAuthoredInto(AnimContext context) {
        CompoundTag tag = authored();
        for (String key : tag.getAllKeys()) {
            byte id = tag.getTagType(key);
            if (id == Tag.TAG_FLOAT || id == Tag.TAG_DOUBLE) {
                context.setFloat(key, tag.getFloat(key));
            } else if (id == Tag.TAG_BYTE) {
                context.setBool(key, tag.getBoolean(key));
            } else if (id == Tag.TAG_INT) {
                context.setInt(key, tag.getInt(key));
            }
        }
    }

    // ---- client-side smoothing

    /**
     * Vanilla sends an entity's position every {@code updateInterval} ticks and {@link Entity}'s
     * own {@code lerpTo} applies it in one jump — which is visible as stutter the moment the
     * entity moves fast, and is why a fall looked like a slideshow. {@code LivingEntity} and the
     * vehicles override this for the same reason; a rendered entity has to as well.
     *
     * <p>It also repairs the input the animation reads: a teleporting position makes per-frame
     * deltas meaningless, which had the client deriving 0.5 blocks/s for an entity genuinely
     * moving at 4 (doc 16 §7.1).
     */
    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps) {
        lerpX = x;
        lerpY = y;
        lerpZ = z;
        lerpYRot = yRot;
        lerpSteps = Math.max(1, steps);
    }

    /**
     * One step of the interpolation. Public so it can be exercised without a client: the caller in
     * {@link #tick()} is behind an {@code isClientSide} guard, and a GameTest server never takes
     * that branch.
     */
    public void clientLerpStep() {
        if (lerpSteps <= 0) {
            return;
        }
        double x = getX() + (lerpX - getX()) / lerpSteps;
        double y = getY() + (lerpY - getY()) / lerpSteps;
        double z = getZ() + (lerpZ - getZ()) / lerpSteps;
        setYRot(getYRot() + net.minecraft.util.Mth.wrapDegrees(lerpYRot - getYRot()) / lerpSteps);
        lerpSteps--;
        setPos(x, y, z);
    }

    // ---- server-side behaviour

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            clientLerpStep();
            return;
        }
        // walking is authored, but the SPEED the animation reads is derived from the motion this
        // produces — so one command exercises both halves of the context (doc 16 §2.1)
        float walk = authoredFloat(WALK_SPEED, 0f);
        if (walk > 0f) {
            Vec3 forward = Vec3.directionFromRotation(0f, getYRot()).scale(walk / 20.0);
            setDeltaMovement(forward.x, getDeltaMovement().y, forward.z);
        } else {
            setDeltaMovement(0, getDeltaMovement().y, 0);
        }
        if (!onGround() && !isNoGravity()) {
            // vanilla's own numbers: without the drag term the fall accelerates without limit and
            // the entity tunnels past its landing in a single tick
            setDeltaMovement(getDeltaMovement().subtract(0, 0.08, 0).multiply(1, 0.98, 1));
        } else if (onGround()) {
            setDeltaMovement(getDeltaMovement().x, 0, getDeltaMovement().z);
        }
        move(net.minecraft.world.entity.MoverType.SELF, getDeltaMovement());
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        entityData.set(PREFAB_REF, tag.getString("prefabRef"));
        entityData.set(STRUCTURE, tag.getCompound("structure"));
        entityData.set(COMPONENT_STATE, tag.getCompound("componentState"));
        entityData.set(AUTHORED, tag.getCompound("authored"));
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putString("prefabRef", prefabRef());
        tag.put("structure", structure());
        tag.put("componentState", componentState());
        tag.put("authored", authored());
    }
}
