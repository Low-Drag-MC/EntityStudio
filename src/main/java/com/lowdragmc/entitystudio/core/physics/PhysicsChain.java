package com.lowdragmc.entitystudio.core.physics;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.physics.gen.GeneratorSettings;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * <b>A chain</b> (doc 56 §17.14, beyond UE — VRChat PhysBones, Magica Cloth): a root bone and everything below it but what is
 * left out, a body on each bone joined to the one above, all made from one set of settings. A setting is a value, shaped
 * along the chain by a curve that multiplies it — 0 at the root, 1 at the deepest tip below it. The live source of what it
 * makes ({@link Provenance#chain}): a setting changed makes them again, all but what was edited by hand.
 */
public final class PhysicsChain {

    /** A joint's two swing angles: one cone, a hinge (the second locked), or two of their own */
    public enum LimitShape {
        CONE,
        HINGE,
        ELLIPSE
    }

    /** What its bodies' and joints' provenance names: kept when it is renamed */
    public String id = "";

    @Configurable(name = "es.physics.chain.name", tips = "es.physics.chain.name.tips")
    public String name = "Chain";
    /** Where it starts, each with every bone below it */
    public final List<String> roots = new ArrayList<>();
    /** Left out, with everything below them */
    public final List<String> excluded = new ArrayList<>();
    /** The preset it was loaded from, to say so: nothing is linked */
    public String preset = "";
    /**
     * The collision group its bodies are kept in, made when there is none: chains in one group pass through each other (as
     * VRChat's PhysBones do by default) and all meet the body; one in a group of its own meets the other chains too
     */
    @Configurable(name = "es.physics.chain.group", tips = "es.physics.chain.group.tips")
    public String group = DEFAULT_GROUP;
    /** The pair rules it wrote last, {@code a|b}: what it takes back before writing them again */
    public final List<String> rules = new ArrayList<>();

    /** The group new chains share */
    public static final String DEFAULT_GROUP = "Chains";

    @Configurable(name = "es.physics.chain.shape_type", tips = "es.physics.chain.shape_type.tips")
    public GeneratorSettings.ShapeType shapeType = GeneratorSettings.ShapeType.CAPSULE;
    /** Times the fitted shape's width: a capsule's or sphere's radius, a box's two shorter sides */
    @Configurable(name = "es.physics.chain.thickness", tips = "es.physics.chain.thickness.tips")
    @ConfigNumber(
            range = {0.05, 4},
            wheel = 0.05)
    public float thickness = 1;

    @Configurable(name = "es.physics.chain.thickness_along", tips = "es.physics.chain.along.tips")
    public RichCurve thicknessAlong = flat();
    /**
     * kg a body — each body's Mass Override. ⚠️ Every link alike, not weighed by its shape: so weighed, the example's belt
     * chain hung a 383 g bead off a 26 g link — its joint stretched by centimetres and the link spun (§17.13.5)
     */
    @Configurable(name = "es.physics.chain.mass", tips = "es.physics.chain.mass.tips")
    @ConfigNumber(
            range = {0.001, 1000},
            wheel = 0.01)
    public float mass = 0.05f;

    @Configurable(name = "es.physics.chain.mass_along", tips = "es.physics.chain.along.tips")
    public RichCurve massAlong = flat();

    @Configurable(name = "es.physics.chain.limit_shape", tips = "es.physics.chain.limit_shape.tips")
    public LimitShape limitShape = LimitShape.CONE;
    /** Degrees each joint bends from its modelled pose: 0 locks, 180 frees */
    @Configurable(name = "es.physics.chain.swing", tips = "es.physics.chain.swing.tips")
    @ConfigNumber(
            range = {0, 180},
            wheel = 1)
    public float swing = 30;
    /** The second swing angle, for {@link LimitShape#ELLIPSE} */
    @Configurable(name = "es.physics.chain.swing2", tips = "es.physics.chain.swing2.tips")
    @ConfigNumber(
            range = {0, 180},
            wheel = 1)
    public float swing2 = 30;

    @Configurable(name = "es.physics.chain.swing_along", tips = "es.physics.chain.along.tips")
    public RichCurve swingAlong = flat();
    /** Degrees each joint twists about its bone either way: 0 locks */
    @Configurable(name = "es.physics.chain.twist", tips = "es.physics.chain.twist.tips")
    @ConfigNumber(
            range = {0, 180},
            wheel = 1)
    public float twist = 10;

    @Configurable(name = "es.physics.chain.twist_along", tips = "es.physics.chain.along.tips")
    public RichCurve twistAlong = flat();
    /** Hz of each joint's pull back to its modelled pose (a slerp drive): 0 lets it hang */
    @Configurable(name = "es.physics.chain.stiffness", tips = "es.physics.chain.stiffness.tips")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.5)
    public float stiffness = 4;

    @Configurable(name = "es.physics.chain.stiffness_along", tips = "es.physics.chain.along.tips")
    public RichCurve stiffnessAlong = flat();
    /** The pull's damping ratio: 1 settles without overshoot, less sways */
    @Configurable(name = "es.physics.chain.stiffness_damping", tips = "es.physics.chain.stiffness_damping.tips")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.05)
    public float stiffnessDamping = 0.6f;
    /** Each body's Gravity Scale */
    @Configurable(name = "es.physics.chain.gravity_scale", tips = "es.physics.chain.gravity_scale.tips")
    @ConfigNumber(
            range = {-10, 10},
            wheel = 0.05)
    public float gravityScale = 1;

    @Configurable(name = "es.physics.chain.linear_damping", tips = "es.physics.chain.linear_damping.tips")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.01)
    public float linearDamping = 0.2f;

    @Configurable(name = "es.physics.chain.angular_damping", tips = "es.physics.chain.angular_damping.tips")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.05)
    public float angularDamping = 1;

    /**
     * Its bodies against the bodies outside its group — the body it hangs off, chains in other groups; those touching it as
     * modelled never
     */
    @Configurable(name = "es.physics.chain.collides_with_others", tips = "es.physics.chain.collides_with_others.tips")
    public boolean collidesWithOthers = true;

    /** The flat curve every setting starts with: the value all along the chain. */
    public static RichCurve flat() {
        RichCurve curve = new RichCurve();
        curve.addKey(0, 1);
        curve.addKey(1, 1);
        return curve;
    }

    /** {@code value} at {@code along} the chain: times its curve there, or as it is with a curve of no keys. */
    public static float at(float value, RichCurve along, float t) {
        return along.isEmpty() ? value : value * along.eval(t);
    }

    public PhysicsChain set(PhysicsChain o) {
        id = o.id;
        name = o.name;
        roots.clear();
        roots.addAll(o.roots);
        excluded.clear();
        excluded.addAll(o.excluded);
        preset = o.preset;
        group = o.group;
        rules.clear();
        rules.addAll(o.rules);
        setSettings(o);
        return this;
    }

    /** What a preset carries: everything but which chain it is, where it is and what it made. */
    public PhysicsChain setSettings(PhysicsChain o) {
        shapeType = o.shapeType;
        thickness = o.thickness;
        thicknessAlong = o.thicknessAlong.copy();
        mass = o.mass;
        massAlong = o.massAlong.copy();
        limitShape = o.limitShape;
        swing = o.swing;
        swing2 = o.swing2;
        swingAlong = o.swingAlong.copy();
        twist = o.twist;
        twistAlong = o.twistAlong.copy();
        stiffness = o.stiffness;
        stiffnessAlong = o.stiffnessAlong.copy();
        stiffnessDamping = o.stiffnessDamping;
        gravityScale = o.gravityScale;
        linearDamping = o.linearDamping;
        angularDamping = o.angularDamping;
        collidesWithOthers = o.collidesWithOthers;
        return this;
    }

    public PhysicsChain copy() {
        return new PhysicsChain().set(this);
    }

    /** The same settings, whichever chain they are. */
    public boolean settingsEqual(PhysicsChain o) {
        return shapeType == o.shapeType
                && thickness == o.thickness
                && thicknessAlong.equals(o.thicknessAlong)
                && mass == o.mass
                && massAlong.equals(o.massAlong)
                && limitShape == o.limitShape
                && swing == o.swing
                && swing2 == o.swing2
                && swingAlong.equals(o.swingAlong)
                && twist == o.twist
                && twistAlong.equals(o.twistAlong)
                && stiffness == o.stiffness
                && stiffnessAlong.equals(o.stiffnessAlong)
                && stiffnessDamping == o.stiffnessDamping
                && gravityScale == o.gravityScale
                && linearDamping == o.linearDamping
                && angularDamping == o.angularDamping
                && collidesWithOthers == o.collidesWithOthers;
    }

    @Override
    public boolean equals(Object x) {
        return x instanceof PhysicsChain o
                && id.equals(o.id)
                && name.equals(o.name)
                && roots.equals(o.roots)
                && excluded.equals(o.excluded)
                && preset.equals(o.preset)
                && group.equals(o.group)
                && rules.equals(o.rules)
                && settingsEqual(o);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, name, roots);
    }
}
