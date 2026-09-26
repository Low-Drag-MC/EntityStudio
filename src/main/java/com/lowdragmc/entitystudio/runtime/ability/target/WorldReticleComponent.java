package com.lowdragmc.entitystudio.runtime.ability.target;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>What makes a prefab a reticle</b> — the class defaults of Unreal's {@code AGameplayAbilityWorldReticle}
 * ({@code GameplayAbilityWorldReticle.h:68–77}), put on the root of the prefab a target actor shows where it
 * is aiming.
 *
 * <p>The reticle's look is the rest of the prefab — a World UI lying on the ground, a mesh, an effect — and
 * how it reacts is its script: the events Unreal's reticle Blueprint implements arrive at every Script on the
 * prefab ({@link WorldReticle}). A prefab without this component can still be a reticle; it takes Unreal's
 * defaults.
 */
public class WorldReticleComponent extends ESComponent {

    public static final String TYPE = "world_reticle";

    /**
     * Turns to face the caster about the up axis only, every frame — Unreal's {@code bFaceOwnerFlat}, on by
     * default. Off, it faces the caster fully, tipping up or down with the slope between them.
     */
    @Configurable(name = "es.world_reticle.face_owner_flat", tips = "es.world_reticle.face_owner_flat.tips")
    private boolean faceOwnerFlat = true;

    /**
     * Sits on the body being aimed at rather than where the aim landed — Unreal's {@code bSnapToTargetedActor},
     * which the target actors that aim at bodies read.
     */
    @Configurable(name = "es.world_reticle.snap_to_targeted_actor", tips = "es.world_reticle.snap_to_targeted_actor.tips")
    private boolean snapToTargetedActor = false;

    @Override
    public String type() {
        return TYPE;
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
