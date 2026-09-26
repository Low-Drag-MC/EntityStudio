package com.lowdragmc.entitystudio.runtime.ability.target;

import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * <b>What a target actor shows where it aims</b> — Unreal's {@code AGameplayAbilityWorldReticle}
 * ({@code GameplayAbilityWorldReticle.cpp}): a prefab standing in the world on the aiming player's client
 * ({@link LocalPrefabs}), told whether the aim is good and turned to face the caster.
 *
 * <p>Unreal's reticle has no look of its own; its Blueprint implements five events, and so does the prefab's
 * script here — {@link EventKind}. ⚠️ Two of them fire only on a <b>change</b>, as Unreal's do: a reticle
 * starts out valid and not on a body, so a first "valid" says nothing and a first "invalid" does.
 */
public final class WorldReticle {

    /** The events Unreal's reticle Blueprint implements. */
    public enum EventKind {
        /** Unreal's {@code OnValidTargetChanged}. */
        VALID_TARGET_CHANGED,
        /** Unreal's {@code OnTargetingAnActor}. */
        TARGETING_AN_ACTOR,
        /** Unreal's {@code OnParametersInitialized}: the parameters (its area scale) have been handed over. */
        PARAMETERS_INITIALIZED,
        /** Unreal's {@code SetReticleMaterialParamFloat}. */
        MATERIAL_PARAM_FLOAT,
        /** Unreal's {@code SetReticleMaterialParamVector}. */
        MATERIAL_PARAM_VECTOR
    }

    /** One event, as its script entry reads it. */
    public record ReticleEvent(WorldReticle reticle, EventKind kind, boolean flag, String name, float value,
                               Vector3f vector) {
    }

    private final LocalPrefabs.LocalPrefab prefab;
    private final boolean faceOwnerFlat;
    private final boolean snapToTargetedActor;
    @Nullable
    private GameplayAbilityTargetActor targetingActor;
    @Nullable
    private Player primaryPC;
    private final Vector3f aoeScale = new Vector3f();
    private boolean targetValid = true;
    private boolean targetAnActor;

    /** Which reticle a tree is — what a node on the reticle's own script reaches it by. Weak: a tree outlives nothing. */
    private static final Map<PrefabInstance, WorldReticle> BY_TREE = Collections.synchronizedMap(new WeakHashMap<>());

    private WorldReticle(LocalPrefabs.LocalPrefab prefab) {
        this.prefab = prefab;
        WorldReticleComponent settings = prefab.instance().root().getComponentInChildren(WorldReticleComponent.class);
        this.faceOwnerFlat = settings == null || settings.faceOwnerFlat();
        this.snapToTargetedActor = settings != null && settings.snapToTargetedActor();
        BY_TREE.put(prefab.instance(), this);
    }

    /** The reticle whose prefab {@code tree} is, or null. */
    @Nullable
    public static WorldReticle of(@Nullable PrefabInstance tree) {
        return tree == null ? null : BY_TREE.get(tree);
    }

    /** The prefab {@code reticle} standing at {@code at} on this client, or null anywhere nothing is drawn. */
    @Nullable
    public static WorldReticle spawn(Level level, ResourceLocation reticle, Vec3 at) {
        LocalPrefabs.LocalPrefab prefab = LocalPrefabs.spawn(level, reticle, at, new Quaternionf());
        return prefab == null ? null : new WorldReticle(prefab);
    }

    /** Unreal's {@code InitializeReticle}: who it belongs to, and its parameters — then {@code OnParametersInitialized}. */
    public void initializeReticle(GameplayAbilityTargetActor targeting, @Nullable Player controller, Vector3f scale) {
        this.targetingActor = targeting;
        this.primaryPC = controller;
        this.aoeScale.set(scale);
        fire(EventKind.PARAMETERS_INITIALIZED, false, "", 0f, new Vector3f(scale));
    }

    /** Unreal's {@code SetIsTargetValid}: tells the script only when it changes. */
    public void setIsTargetValid(boolean valid) {
        if (targetValid != valid) {
            targetValid = valid;
            fire(EventKind.VALID_TARGET_CHANGED, valid, "", 0f, new Vector3f());
        }
    }

    /** Unreal's {@code SetIsTargetAnActor}: tells the script only when it changes. */
    public void setIsTargetAnActor(boolean onActor) {
        if (targetAnActor != onActor) {
            targetAnActor = onActor;
            fire(EventKind.TARGETING_AN_ACTOR, onActor, "", 0f, new Vector3f());
        }
    }

    /** Unreal's {@code SetReticleMaterialParamFloat} — an event the reticle's script implements. */
    public void setMaterialParamFloat(String name, float value) {
        fire(EventKind.MATERIAL_PARAM_FLOAT, false, name, value, new Vector3f());
    }

    /** Unreal's {@code SetReticleMaterialParamVector}. */
    public void setMaterialParamVector(String name, Vector3f value) {
        fire(EventKind.MATERIAL_PARAM_VECTOR, false, name, 0f, new Vector3f(value));
    }

    /**
     * Unreal's {@code FaceTowardSource} ({@code GameplayAbilityWorldReticle.cpp:59–93}): turned towards the
     * caster — about the up axis alone when {@code flat} — or towards the target actor when it has no caster.
     */
    public void faceTowardSource(boolean flat) {
        Vec3 facing = facingPoint();
        if (facing == null) {
            return;
        }
        Vec3 here = prefab.position();
        Vec3 toward = facing.subtract(here);
        if (flat) {
            toward = new Vec3(toward.x, 0, toward.z);
        }
        if (toward.lengthSqr() < 1e-8) {
            return;   // Unreal's zero vector: keep the way it faces
        }
        toward = toward.normalize();
        float yaw = (float) (Mth.atan2(-toward.x, toward.z) * Mth.RAD_TO_DEG);
        float pitch = flat ? 0f : (float) (-Math.asin(Mth.clamp(toward.y, -1, 1)) * Mth.RAD_TO_DEG);
        Quaternionf rotation = new Quaternionf().rotationYXZ(-yaw * Mth.DEG_TO_RAD, pitch * Mth.DEG_TO_RAD, 0f);
        prefab.setTransform(here, rotation);
    }

    @Nullable
    private Vec3 facingPoint() {
        if (targetingActor == null) {
            return null;
        }
        Entity source = targetingActor.sourceActor();
        return source != null ? source.position() : targetingActor.position();
    }

    /** Unreal's {@code Tick}: faces the caster, the way the class defaults say. */
    public void tick(float deltaSeconds) {
        faceTowardSource(faceOwnerFlat);
    }

    public void setLocation(Vec3 location) {
        prefab.setTransform(location, prefab.rotation());
    }

    public Vec3 location() {
        return prefab.position();
    }

    public boolean isTargetValid() {
        return targetValid;
    }

    public boolean isTargetAnActor() {
        return targetAnActor;
    }

    public Vector3f aoeScale() {
        return new Vector3f(aoeScale);
    }

    public boolean faceOwnerFlat() {
        return faceOwnerFlat;
    }

    public boolean snapToTargetedActor() {
        return snapToTargetedActor;
    }

    @Nullable
    public Player primaryPC() {
        return primaryPC;
    }

    /** The prefab standing in the world — its tree, for a test or a script that wants to reach into it. */
    public LocalPrefabs.LocalPrefab prefab() {
        return prefab;
    }

    public void destroy() {
        BY_TREE.remove(prefab.instance());
        prefab.destroy();
    }

    public boolean isDestroyed() {
        return prefab.isDestroyed();
    }

    private void fire(EventKind kind, boolean flag, String name, float value, Vector3f vector) {
        if (prefab.isDestroyed()) {
            return;
        }
        ReticleEvent event = new ReticleEvent(this, kind, flag, name, value, vector);
        List<ScriptComponent> scripts = prefab.instance().root()
                .getComponentsInChildren(ScriptComponent.class, new ArrayList<>());
        for (ScriptComponent script : scripts) {
            script.fireReticle(event);
        }
    }
}
