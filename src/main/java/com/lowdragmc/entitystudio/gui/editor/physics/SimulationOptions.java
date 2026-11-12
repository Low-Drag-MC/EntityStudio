package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import net.minecraft.nbt.CompoundTag;

/**
 * How the editor simulates — UE's {@code UPhysicsAssetEditorOptions}, its Anim, Simulation, Mouse Spring and Poking
 * categories ({@code PhysicsAssetEditorOptions.h}), the same for every tab and kept for the next session as UE keeps them in
 * its config. Distances in blocks: UE's centimetre defaults over a hundred; the handle's are per unit of mass, so UE's.
 */
public final class SimulationOptions {

    private static final String PREF = "physics.simulation.options";

    /** UE's Physics Blend: how much of the simulated bodies the pose takes */
    @Configurable(name = "es.physics.sim.physics_blend", tips = "es.physics.sim.physics_blend.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    public float physicsBlend = 1;

    @Configurable(
            name = "es.physics.sim.update_joints_from_animation",
            tips = "es.physics.sim.update_joints_from_animation.tips")
    public boolean updateJointsFromAnimation;

    @Configurable(name = "es.physics.sim.gravity_scale", tips = "es.physics.sim.gravity_scale.tips")
    @ConfigNumber(
            range = {-100, 100},
            wheel = 0.1)
    public float gravityScale = 1;

    @Configurable(name = "es.physics.sim.use_gravity_override", tips = "es.physics.sim.use_gravity_override.tips")
    public boolean useGravityOverride;
    /** Blocks/s², up positive */
    @Configurable(name = "es.physics.sim.gravity_override", tips = "es.physics.sim.gravity_override.tips")
    @ConfigNumber(
            range = {-1000, 1000},
            wheel = 1)
    public float gravityOverride = LevelPhysics.GRAVITY;

    @Configurable(name = "es.physics.sim.handle_linear_stiffness", tips = "es.physics.sim.handle_linear_stiffness.tips")
    @ConfigNumber(
            range = {0, 100000},
            wheel = 10)
    public float handleLinearStiffness = 750;

    @Configurable(name = "es.physics.sim.handle_linear_damping", tips = "es.physics.sim.handle_linear_damping.tips")
    @ConfigNumber(
            range = {0, 100000},
            wheel = 10)
    public float handleLinearDamping = 200;

    @Configurable(
            name = "es.physics.sim.handle_angular_stiffness",
            tips = "es.physics.sim.handle_angular_stiffness.tips")
    @ConfigNumber(
            range = {0, 100000},
            wheel = 10)
    public float handleAngularStiffness = 1500;

    @Configurable(name = "es.physics.sim.handle_angular_damping", tips = "es.physics.sim.handle_angular_damping.tips")
    @ConfigNumber(
            range = {0, 100000},
            wheel = 10)
    public float handleAngularDamping = 500;

    @Configurable(name = "es.physics.sim.interpolation_speed", tips = "es.physics.sim.interpolation_speed.tips")
    @ConfigNumber(
            range = {0, 1000},
            wheel = 1)
    public float interpolationSpeed = 50;
    /** N·s (kg·blocks/s): UE's 100 kg·cm/s */
    @Configurable(name = "es.physics.sim.poke_strength", tips = "es.physics.sim.poke_strength.tips")
    @ConfigNumber(
            range = {0, 10000},
            wheel = 0.1)
    public float pokeStrength = 1;
    /** How far a grab or a poke reaches from the eye; UE's 50 m */
    @Configurable(name = "es.physics.sim.interaction_distance", tips = "es.physics.sim.interaction_distance.tips")
    @ConfigNumber(
            range = {0, 1000},
            wheel = 1)
    public float interactionDistance = 50;

    static final String[] ROWS = {
        "physicsBlend",
        "updateJointsFromAnimation",
        "gravityScale",
        "useGravityOverride",
        "gravityOverride",
        "handleLinearStiffness",
        "handleLinearDamping",
        "handleAngularStiffness",
        "handleAngularDamping",
        "interpolationSpeed",
        "pokeStrength",
        "interactionDistance"
    };

    /** Gravity as these options and the No Gravity switch make it: blocks/s², up positive. */
    public float gravity(boolean on) {
        return !on ? 0 : useGravityOverride ? gravityOverride : LevelPhysics.GRAVITY * gravityScale;
    }

    static SimulationOptions load() {
        SimulationOptions options = new SimulationOptions();
        CompoundTag tag = EditorPrefs.compound(PREF);
        if (tag.isEmpty()) {
            return options;
        }
        options.physicsBlend = Math.max(0, Math.min(1, tag.getFloat("physicsBlend")));
        options.updateJointsFromAnimation = tag.getBoolean("updateJointsFromAnimation");
        options.gravityScale = tag.getFloat("gravityScale");
        options.useGravityOverride = tag.getBoolean("useGravityOverride");
        options.gravityOverride = tag.getFloat("gravityOverride");
        options.handleLinearStiffness = tag.getFloat("handleLinearStiffness");
        options.handleLinearDamping = tag.getFloat("handleLinearDamping");
        options.handleAngularStiffness = tag.getFloat("handleAngularStiffness");
        options.handleAngularDamping = tag.getFloat("handleAngularDamping");
        options.interpolationSpeed = tag.getFloat("interpolationSpeed");
        options.pokeStrength = tag.getFloat("pokeStrength");
        options.interactionDistance = tag.getFloat("interactionDistance");
        return options;
    }

    void save() {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("physicsBlend", physicsBlend);
        tag.putBoolean("updateJointsFromAnimation", updateJointsFromAnimation);
        tag.putFloat("gravityScale", gravityScale);
        tag.putBoolean("useGravityOverride", useGravityOverride);
        tag.putFloat("gravityOverride", gravityOverride);
        tag.putFloat("handleLinearStiffness", handleLinearStiffness);
        tag.putFloat("handleLinearDamping", handleLinearDamping);
        tag.putFloat("handleAngularStiffness", handleAngularStiffness);
        tag.putFloat("handleAngularDamping", handleAngularDamping);
        tag.putFloat("interpolationSpeed", interpolationSpeed);
        tag.putFloat("pokeStrength", pokeStrength);
        tag.putFloat("interactionDistance", interactionDistance);
        EditorPrefs.setCompound(PREF, tag);
    }
}
