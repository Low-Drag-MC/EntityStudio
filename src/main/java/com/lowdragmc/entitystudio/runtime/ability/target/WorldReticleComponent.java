package com.lowdragmc.entitystudio.runtime.ability.target;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEventLocators;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>What makes a prefab a reticle</b> — Unreal's {@code AGameplayAbilityWorldReticle}
 * ({@code GameplayAbilityWorldReticle.h/.cpp}): the thing a target actor puts up on the aiming player's client and
 * moves to where the aim lands, told whether the aim is good and whether it is on a body.
 *
 * <p>The prefab is the reticle's class — its root carries this, the rest of it is the look (a mesh on the
 * ground, an effect), and a script on it is the Blueprint: it implements the five events this declares, which
 * reach it the way every declared event reaches a script. Nothing about them is written anywhere else.
 *
 * <p>⚠️ Two of the events fire only on a <b>change</b>, as Unreal's do: a reticle starts out valid and not on a
 * body, so a first "valid" says nothing and a first "invalid" does.
 *
 * <p>From a script (doc 47), Unreal's Blueprint side of it: Face Toward Source, the two facing settings, and what
 * the target actor told it.
 */
@ScriptClass(category = "es_reticle")
public class WorldReticleComponent extends ESComponent {

    public static final String TYPE = "world_reticle";

    /** Unreal's {@code FWorldReticleParameters}: how large the area it marks is. */
    public record Parameters(Vector3f aoeScale) {}

    /** One of Unreal's {@code SetReticleMaterialParamFloat} calls. */
    public record MaterialParamFloat(String name, float value) {}

    /** One of Unreal's {@code SetReticleMaterialParamVector} calls. */
    public record MaterialParamVector(String name, Vector3f value) {}

    /**
     * Turns to face the caster about the up axis only, every frame — Unreal's {@code bFaceOwnerFlat}, on by
     * default. Off, it faces the caster fully, tipping up or down with the slope between them.
     */
    @ScriptProperty(getter = "faceOwnerFlat", setter = "setFaceOwnerFlat")
    @Configurable(name = "es.world_reticle.face_owner_flat", tips = "es.world_reticle.face_owner_flat.tips")
    private boolean faceOwnerFlat = true;

    /**
     * Sits on the body being aimed at rather than where the aim landed — Unreal's {@code bSnapToTargetedActor},
     * which the target actors that aim at bodies read.
     */
    @ScriptProperty(getter = "snapToTargetedActor", setter = "setSnapToTargetedActor")
    @Configurable(
            name = "es.world_reticle.snap_to_targeted_actor",
            tips = "es.world_reticle.snap_to_targeted_actor.tips")
    private boolean snapToTargetedActor = false;

    @Nullable
    private GameplayAbilityTargetActor targetingActor;

    @Nullable
    private Player primaryPC;

    private final Vector3f aoeScale = new Vector3f();
    private boolean targetValid = true;
    private boolean targetAnActor;

    private final transient MulticastDelegate<Boolean> validTargetChanged = new MulticastDelegate<>();
    private final transient MulticastDelegate<Boolean> targetingAnActor = new MulticastDelegate<>();
    private final transient MulticastDelegate<Parameters> parametersInitialized = new MulticastDelegate<>();
    private final transient MulticastDelegate<MaterialParamFloat> materialParamFloat = new MulticastDelegate<>();
    private final transient MulticastDelegate<MaterialParamVector> materialParamVector = new MulticastDelegate<>();

    // ---- the events a reticle's script implements (ESEvent) — or a subclass, through the hooks below ----

    /** Unreal's {@code OnValidTargetChanged}: the aim became good, or stopped being. */
    public static final ESEvent<WorldReticleComponent, Boolean> ON_VALID_TARGET_CHANGED = reticleEvent(ESEvent.builder(
                            "entitystudio:world_reticle/valid_target_changed",
                            "es.event.world_reticle.valid_target_changed",
                            WorldReticleComponent.class,
                            Boolean.class)
                    .docs("kg.node.es_on_reticle_valid_target_changed")
                    .delegate(reticle -> reticle.validTargetChanged))
            .param("valid", Boolean.class, "es.event.param.valid", valid -> valid)
            .build();

    /** Unreal's {@code OnTargetingAnActor}: the aim went onto a body, or off one. */
    public static final ESEvent<WorldReticleComponent, Boolean> ON_TARGETING_AN_ACTOR = reticleEvent(ESEvent.builder(
                            "entitystudio:world_reticle/targeting_an_actor",
                            "es.event.world_reticle.targeting_an_actor",
                            WorldReticleComponent.class,
                            Boolean.class)
                    .docs("kg.node.es_on_reticle_targeting_an_actor")
                    .delegate(reticle -> reticle.targetingAnActor))
            .param("targeting", Boolean.class, "es.event.param.targeting", targeting -> targeting)
            .build();

    /**
     * Unreal's {@code OnParametersInitialized}: the parameters have been handed over — the moment it is put up.
     * ⚠️ With them as pins: a Blueprint reads its {@code Parameters} property, and a script here has no node that
     * reads a component's field.
     */
    public static final ESEvent<WorldReticleComponent, Parameters> ON_PARAMETERS_INITIALIZED = reticleEvent(
                    ESEvent.builder(
                                    "entitystudio:world_reticle/parameters_initialized",
                                    "es.event.world_reticle.parameters_initialized",
                                    WorldReticleComponent.class,
                                    Parameters.class)
                            .docs("kg.node.es_on_reticle_parameters_initialized")
                            .delegate(reticle -> reticle.parametersInitialized))
            .param(
                    "aoeScale",
                    Vector3f.class,
                    "es.event.param.aoe_scale",
                    parameters -> new Vector3f(parameters.aoeScale()))
            .build();

    /** Unreal's {@code SetReticleMaterialParamFloat} — for whatever the reticle's look reads a number from. */
    public static final ESEvent<WorldReticleComponent, MaterialParamFloat> ON_SET_MATERIAL_PARAM_FLOAT = reticleEvent(
                    ESEvent.builder(
                                    "entitystudio:world_reticle/set_material_param_float",
                                    "es.event.world_reticle.set_material_param_float",
                                    WorldReticleComponent.class,
                                    MaterialParamFloat.class)
                            .docs("kg.node.es_on_reticle_material_param_float")
                            .delegate(reticle -> reticle.materialParamFloat))
            .param("paramName", String.class, "es.event.param.param_name", MaterialParamFloat::name)
            .param("value", Float.class, "es.event.param.value", MaterialParamFloat::value)
            .build();

    /** Unreal's {@code SetReticleMaterialParamVector}. */
    public static final ESEvent<WorldReticleComponent, MaterialParamVector> ON_SET_MATERIAL_PARAM_VECTOR = reticleEvent(
                    ESEvent.builder(
                                    "entitystudio:world_reticle/set_material_param_vector",
                                    "es.event.world_reticle.set_material_param_vector",
                                    WorldReticleComponent.class,
                                    MaterialParamVector.class)
                            .docs("kg.node.es_on_reticle_material_param_vector")
                            .delegate(reticle -> reticle.materialParamVector))
            .param("paramName", String.class, "es.event.param.param_name", MaterialParamVector::name)
            .param("value", Vector3f.class, "es.event.param.value", param -> new Vector3f(param.value()))
            .build();

    /** What every reticle event shares: heard on the reticle in the script's prefab, only where it is drawn. */
    private static <P> ESEvent.Builder<WorldReticleComponent, P> reticleEvent(
            ESEvent.Builder<WorldReticleComponent, P> builder) {
        return builder.category("es.event.category.targeting")
                .providedBy("es.event.provider.world_reticle")
                .side(ESEvent.Side.LOCAL)
                .locator(ESEventLocators.inTree(WorldReticleComponent.class));
    }

    @Override
    public String type() {
        return TYPE;
    }

    // ---- what a target actor does to it ----

    /**
     * Unreal's {@code InitializeReticle}: whose aim it shows and its parameters — then
     * {@code OnParametersInitialized}.
     */
    public void initializeReticle(
            @Nullable GameplayAbilityTargetActor targeting, @Nullable Player controller, Vector3f scale) {
        this.targetingActor = targeting;
        this.primaryPC = controller;
        this.aoeScale.set(scale);
        Parameters parameters = new Parameters(new Vector3f(scale));
        onParametersInitialized(parameters);
        parametersInitialized.broadcast(parameters);
    }

    /** Unreal's {@code SetIsTargetValid}: tells the script only when it changes. */
    public void setIsTargetValid(boolean valid) {
        if (targetValid != valid) {
            targetValid = valid;
            onValidTargetChanged(valid);
            validTargetChanged.broadcast(valid);
        }
    }

    /** Unreal's {@code SetIsTargetAnActor}: tells the script only when it changes. */
    public void setIsTargetAnActor(boolean onActor) {
        if (targetAnActor != onActor) {
            targetAnActor = onActor;
            onTargetingAnActor(onActor);
            targetingAnActor.broadcast(onActor);
        }
    }

    /** Unreal's {@code SetReticleMaterialParamFloat}: an event the reticle's script implements. */
    public void setReticleMaterialParamFloat(String name, float value) {
        onSetReticleMaterialParamFloat(name, value);
        materialParamFloat.broadcast(new MaterialParamFloat(name, value));
    }

    /** Unreal's {@code SetReticleMaterialParamVector}. */
    public void setReticleMaterialParamVector(String name, Vector3f value) {
        onSetReticleMaterialParamVector(name, new Vector3f(value));
        materialParamVector.broadcast(new MaterialParamVector(name, new Vector3f(value)));
    }

    // ---- the same five events for a reticle written in Java: override, before a script hears them ----

    /** {@link #ON_PARAMETERS_INITIALIZED}, for a subclass. */
    protected void onParametersInitialized(Parameters parameters) {}

    /** {@link #ON_VALID_TARGET_CHANGED}, for a subclass. */
    protected void onValidTargetChanged(boolean valid) {}

    /** {@link #ON_TARGETING_AN_ACTOR}, for a subclass. */
    protected void onTargetingAnActor(boolean targeting) {}

    /** {@link #ON_SET_MATERIAL_PARAM_FLOAT}, for a subclass. */
    protected void onSetReticleMaterialParamFloat(String name, float value) {}

    /** {@link #ON_SET_MATERIAL_PARAM_VECTOR}, for a subclass. */
    protected void onSetReticleMaterialParamVector(String name, Vector3f value) {}

    /**
     * Turns the reticle towards the caster — Unreal's {@code FaceTowardSource} — or towards the target actor when it
     * has no caster. A reticle already does it every frame the way Face Owner Flat says; this is for a script that
     * wants it the other way.
     *
     * @param faceIn2D about the up axis only
     * @implNote {@code GameplayAbilityWorldReticle.cpp:59-93}.
     */
    @ScriptCallable
    public void faceTowardSource(boolean faceIn2D) {
        PrefabInstance tree = tree();
        Vec3 facing = facingPoint();
        if (tree == null || facing == null) {
            return;
        }
        Vec3 here = tree.placedPosition();
        Vec3 toward = facing.subtract(here);
        if (faceIn2D) {
            toward = new Vec3(toward.x, 0, toward.z);
        }
        if (toward.lengthSqr() < 1e-8) {
            return; // Unreal's zero vector: keep the way it faces
        }
        toward = toward.normalize();
        float yaw = (float) (Mth.atan2(-toward.x, toward.z) * Mth.RAD_TO_DEG);
        float pitch = faceIn2D ? 0f : (float) (-Math.asin(Mth.clamp(toward.y, -1, 1)) * Mth.RAD_TO_DEG);
        tree.place(here, new Quaternionf().rotationYXZ(-yaw * Mth.DEG_TO_RAD, pitch * Mth.DEG_TO_RAD, 0f));
    }

    @Nullable
    private Vec3 facingPoint() {
        GameplayAbilityTargetActor targeting = targetingActor;
        if (targeting == null) {
            return null;
        }
        Entity source = targeting.sourceActor();
        return source != null ? source.position() : targeting.position();
    }

    /** Unreal's {@code Tick}: faces the caster, the way the class defaults say — every frame, where it is drawn. */
    @Override
    public void updateFrame(float deltaSeconds) {
        if (targetingActor != null) {
            faceTowardSource(faceOwnerFlat);
        }
    }

    /** Where it stands — its prefab's place in the world. */
    public Vec3 location() {
        PrefabInstance tree = tree();
        return tree == null ? Vec3.ZERO : tree.placedPosition();
    }

    public void setLocation(Vec3 location) {
        PrefabInstance tree = tree();
        if (tree != null) {
            tree.place(location, tree.placedRotation());
        }
    }

    /** Takes the reticle's prefab out of the world. */
    public void destroy() {
        LocalPrefabs.destroy(tree());
    }

    /** Whether its prefab has been taken down. */
    public boolean isDestroyed() {
        PrefabInstance tree = tree();
        return tree == null || tree.isDestroyed();
    }

    /** Whether the target actor considers where it is aiming a valid target — Unreal's {@code bIsTargetValid}. */
    @ScriptCallable(pure = true)
    public boolean isTargetValid() {
        return targetValid;
    }

    /** Whether the aim is on a body rather than on the ground — Unreal's {@code bIsTargetAnActor}. */
    @ScriptCallable(pure = true)
    public boolean isTargetAnActor() {
        return targetAnActor;
    }

    /**
     * How large the area it marks is — Unreal's {@code Parameters.AOEScale}, as the target actor put it up with.
     *
     * @implNote Read-only where Unreal's is read-write: setting it would change nothing, as it is told once, with On
     * Parameters Initialized.
     */
    @ScriptCallable(name = "getAOEScale", pure = true)
    public Vector3f aoeScale() {
        return new Vector3f(aoeScale);
    }

    /** The player it is shown to — Unreal's {@code PrimaryPC}; nothing before it is put up. */
    @Nullable
    @ScriptCallable(name = "getPrimaryPC", pure = true)
    public Player primaryPC() {
        return primaryPC;
    }

    public boolean faceOwnerFlat() {
        return faceOwnerFlat;
    }

    public void setFaceOwnerFlat(boolean faceOwnerFlat) {
        this.faceOwnerFlat = faceOwnerFlat;
    }

    public boolean snapToTargetedActor() {
        return snapToTargetedActor;
    }

    public void setSnapToTargetedActor(boolean snapToTargetedActor) {
        this.snapToTargetedActor = snapToTargetedActor;
    }
}
