package com.lowdragmc.entitystudio.core.physics;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.physics.gen.GeneratorSettings;
import java.util.List;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * The chain presets every project has (doc 56 §17.14, beyond UE — Magica Cloth ships ten): a set of a chain's settings each,
 * loaded into a chain as a copy. The ribbon, pendant, long hair, sleeve, sleeve flap and skirt are the physics example's
 * tuning (§17.13.5), run on its model through walking, running, jumping and turning without a part flung; the rest start
 * from those.
 */
public final class ChainPresets {

    /** One preset: what it is listed as ({@code es.physics.chain.preset.<id>}, and {@code .why} what it is for) */
    public record Preset(String id, String name, Supplier<PhysicsChain> settings) {

        public String nameKey() {
            return "es.physics.chain.preset." + id;
        }

        public String whyKey() {
            return nameKey() + ".why";
        }
    }

    /** The pull back to the modelled shape a little under critical, so it settles with a sway */
    private static final float SWAY = 0.6f;

    public static final List<Preset> ALL = List.of(
            new Preset(
                    "short_hair",
                    "Short Hair",
                    () -> chain(
                            GeneratorSettings.ShapeType.CAPSULE,
                            0.03f,
                            PhysicsChain.LimitShape.CONE,
                            15,
                            20,
                            5,
                            6,
                            0.3f,
                            1.5f)),
            new Preset(
                    "long_hair",
                    "Long Hair",
                    () -> chain(
                            GeneratorSettings.ShapeType.CAPSULE,
                            0.03f,
                            PhysicsChain.LimitShape.CONE,
                            7,
                            13,
                            5,
                            6,
                            0.3f,
                            3)),
            new Preset(
                    "ponytail",
                    "Ponytail",
                    () -> chain(
                            GeneratorSettings.ShapeType.CAPSULE,
                            0.04f,
                            PhysicsChain.LimitShape.CONE,
                            25,
                            40,
                            10,
                            3,
                            0.2f,
                            1)),
            new Preset(
                    "cape",
                    "Cape",
                    () -> chain(
                            GeneratorSettings.ShapeType.BOX,
                            0.1f,
                            PhysicsChain.LimitShape.CONE,
                            10,
                            45,
                            5,
                            5,
                            0.2f,
                            1)),
            new Preset(
                    "skirt",
                    "Skirt",
                    () -> chain(
                            GeneratorSettings.ShapeType.BOX,
                            0.08f,
                            PhysicsChain.LimitShape.CONE,
                            6,
                            28,
                            5,
                            6,
                            0.2f,
                            2)),
            new Preset(
                    "sleeve",
                    "Sleeve",
                    () -> chain(
                            GeneratorSettings.ShapeType.BOX,
                            0.06f,
                            PhysicsChain.LimitShape.CONE,
                            10,
                            40,
                            5,
                            1.5f,
                            0.2f,
                            1.5f)),
            new Preset(
                    "sleeve_flap",
                    "Sleeve Flap",
                    () -> chain(
                            GeneratorSettings.ShapeType.BOX,
                            0.05f,
                            PhysicsChain.LimitShape.CONE,
                            20,
                            20,
                            5,
                            6,
                            0.2f,
                            1)),
            new Preset(
                    "ribbon",
                    "Ribbon",
                    () -> chain(
                            GeneratorSettings.ShapeType.BOX,
                            0.02f,
                            PhysicsChain.LimitShape.CONE,
                            12,
                            20,
                            8,
                            3,
                            0.1f,
                            2.5f)),
            // a quarter of gravity against strong air: at most 32 × 0.25 / 3 ≈ 2.7 blocks/s down, swinging half as fast
            new Preset(
                    "floaty_ribbon",
                    "Floaty Ribbon",
                    () -> gravity(
                            chain(
                                    GeneratorSettings.ShapeType.BOX,
                                    0.02f,
                                    PhysicsChain.LimitShape.CONE,
                                    15,
                                    30,
                                    10,
                                    1.5f,
                                    3,
                                    3),
                            0.25f)),
            new Preset(
                    "pendant",
                    "Pendant",
                    () -> chain(
                            GeneratorSettings.ShapeType.CAPSULE,
                            0.04f,
                            PhysicsChain.LimitShape.CONE,
                            25,
                            25,
                            15,
                            0,
                            0.3f,
                            2.5f)),
            new Preset(
                    "earring",
                    "Earring",
                    () -> chain(
                            GeneratorSettings.ShapeType.CAPSULE,
                            0.02f,
                            PhysicsChain.LimitShape.CONE,
                            60,
                            60,
                            30,
                            0,
                            0.3f,
                            1)),
            new Preset(
                    "tail",
                    "Tail",
                    () -> chain(
                            GeneratorSettings.ShapeType.CAPSULE,
                            0.1f,
                            PhysicsChain.LimitShape.CONE,
                            20,
                            35,
                            10,
                            3,
                            0.1f,
                            0.8f)),
            new Preset(
                    "rope",
                    "Rope",
                    () -> chain(
                            GeneratorSettings.ShapeType.CAPSULE,
                            0.05f,
                            PhysicsChain.LimitShape.CONE,
                            60,
                            60,
                            30,
                            0,
                            0.05f,
                            0.2f)));

    private ChainPresets() {}

    /** The preset the library lists by that name — a built-in's resource name — or null. */
    @Nullable
    public static Preset byName(String name) {
        for (Preset preset : ALL) {
            if (preset.name().equals(name)) {
                return preset;
            }
        }
        return null;
    }

    /** The preset of that id, or null. */
    @Nullable
    public static Preset byId(String id) {
        for (Preset preset : ALL) {
            if (preset.id().equals(id)) {
                return preset;
            }
        }
        return null;
    }

    /**
     * Settings swinging {@code swingAtRoot} degrees at the root to {@code swingAtTip} at the tip, in a straight line — the
     * tip's angle, times a curve from their ratio to 1.
     */
    private static PhysicsChain chain(
            GeneratorSettings.ShapeType shape,
            float mass,
            PhysicsChain.LimitShape limits,
            float swingAtRoot,
            float swingAtTip,
            float twist,
            float hertz,
            float linearDamping,
            float angularDamping) {
        PhysicsChain chain = new PhysicsChain();
        chain.shapeType = shape;
        chain.mass = mass;
        chain.limitShape = limits;
        chain.swing = swingAtTip;
        chain.swing2 = swingAtTip;
        RichCurve along = new RichCurve();
        along.addKey(0, swingAtTip <= 0 ? 1 : swingAtRoot / swingAtTip);
        along.addKey(1, 1);
        chain.swingAlong = along;
        chain.twist = twist;
        chain.stiffness = hertz;
        chain.stiffnessDamping = SWAY;
        chain.linearDamping = linearDamping;
        chain.angularDamping = angularDamping;
        return chain;
    }

    private static PhysicsChain gravity(PhysicsChain chain, float scale) {
        chain.gravityScale = scale;
        return chain;
    }
}
