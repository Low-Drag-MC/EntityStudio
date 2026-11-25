package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.AngularDriveMode;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsAssetSolverType;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.physics.ShapeOverlap;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.ToDoubleFunction;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * What may shake or fly apart (doc 56 §17.14.4, beyond UE): the ways of setting an asset up that make it jitter, stretch
 * or blow apart when simulated — each kind one line on the Physics Asset page, a click selecting what it is about.
 * Only what simulates counts: a joint between two bodies following the animation does nothing either way.
 */
final class PhysicsWarnings {

    /** Ten times: a joint holding up ten times its own weight stretches (the example's belt chain, §17.13.5) */
    static final double MASS_RATIO = 10;
    /** A limit under this is a lock that jitters */
    static final float SMALL_LIMIT = 5;

    private static final int NAMES_SHOWN = 4;

    enum Kind {
        MASS_RATIO("es.physics.warn.mass_ratio"),
        SMALL_LIMIT("es.physics.warn.small_limit"),
        OVERLAP("es.physics.warn.overlap"),
        BOTH_KINEMATIC("es.physics.warn.both_kinematic"),
        NO_SHAPES("es.physics.warn.no_shapes"),
        UNJOINED("es.physics.warn.unjoined"),
        /** A chain's start or what it leaves out is not a bone of the model shown: it makes nothing there */
        CHAIN_MISSING("es.physics.warn.chain_missing"),
        /** A SLERP drive on a joint with an angle locked: the solver drives nothing (UE the same, and greys it out) */
        SLERP_LOCKED("es.physics.warn.slerp_locked");

        final String key;

        Kind(String key) {
            this.key = key;
        }
    }

    /**
     * One kind of trouble: what it is about, by name, and what a click on it selects; for overlaps the pairs, so their
     * collision can be turned off and no other pair's ({@code ]} on the selection would turn off every pair in it)
     */
    record Warning(Kind kind, List<String> names, List<PhysicsSelection> select, List<String[]> pairs) {

        Component text() {
            List<String> shown = names.size() <= NAMES_SHOWN ? names : new ArrayList<>(names.subList(0, NAMES_SHOWN));
            String listed = String.join(", ", shown) + (names.size() > NAMES_SHOWN ? ", …" : "");
            return PhysicsText.counted(kind.key, names.size(), listed);
        }
    }

    private PhysicsWarnings() {}

    /**
     * What may go wrong with {@code asset}, each kind once; overlaps only with a rig to place the bodies in.
     *
     * @param mass each body's kilograms, as the simulation weighs it
     */
    static List<Warning> of(PhysicsAsset asset, @Nullable Skeleton skeleton, ToDoubleFunction<PhysicsBody> mass) {
        Map<Kind, List<String>> names = new EnumMap<>(Kind.class);
        Map<Kind, Set<PhysicsSelection>> select = new EnumMap<>(Kind.class);
        Set<String> joined = new HashSet<>();
        for (PhysicsConstraint joint : asset.constraints) {
            joined.add(joint.childBone);
            joined.add(joint.parentBone);
            PhysicsBody child = asset.body(joint.childBone), parent = asset.body(joint.parentBone);
            if (child == null || parent == null) {
                continue;
            }
            boolean childMoves = simulates(child, asset), parentMoves = simulates(parent, asset);
            if (childMoves && parentMoves) {
                double a = mass.applyAsDouble(child), b = mass.applyAsDouble(parent);
                double ratio = Math.max(a, b) / Math.max(1.0e-6, Math.min(a, b));
                if (ratio >= MASS_RATIO) {
                    add(
                            names,
                            select,
                            Kind.MASS_RATIO,
                            String.format(Locale.ROOT, "%s ×%.0f", joint.name, ratio),
                            new PhysicsSelection.Body(child.bone),
                            new PhysicsSelection.Body(parent.bone));
                }
            }
            if ((childMoves || parentMoves) && small(joint.profile)) {
                add(names, select, Kind.SMALL_LIMIT, joint.name, new PhysicsSelection.Constraint(joint.name));
            }
            if ((childMoves || parentMoves) && slerpLocked(joint.profile)) {
                add(names, select, Kind.SLERP_LOCKED, joint.name, new PhysicsSelection.Constraint(joint.name));
            }
            if (child.physicsType == PhysicsType.KINEMATIC && parent.physicsType == PhysicsType.KINEMATIC) {
                add(names, select, Kind.BOTH_KINEMATIC, joint.name, new PhysicsSelection.Constraint(joint.name));
            }
        }
        for (PhysicsBody body : asset.bodies) {
            if (body.shapes.isEmpty()) {
                add(names, select, Kind.NO_SHAPES, body.bone, new PhysicsSelection.Body(body.bone));
            }
            if (simulates(body, asset) && !joined.contains(body.bone) && asset.bodies.size() > 1) {
                add(names, select, Kind.UNJOINED, body.bone, new PhysicsSelection.Body(body.bone));
            }
        }
        List<String[]> pairs = new ArrayList<>();
        if (skeleton != null) {
            overlaps(asset, skeleton, names, select, pairs);
            for (var chain : asset.chains) {
                List<String> missing = new ArrayList<>();
                for (String bone : chain.roots) {
                    if (skeleton.indexOf(bone) < 0) {
                        missing.add(bone);
                    }
                }
                for (String bone : chain.excluded) {
                    if (skeleton.indexOf(bone) < 0) {
                        missing.add(bone);
                    }
                }
                if (!missing.isEmpty()) {
                    names.computeIfAbsent(Kind.CHAIN_MISSING, k -> new ArrayList<>())
                            .add(chain.name + " (" + String.join(", ", missing) + ")");
                    select.computeIfAbsent(Kind.CHAIN_MISSING, k -> new LinkedHashSet<>());
                }
            }
        }
        List<Warning> warnings = new ArrayList<>();
        names.forEach((kind, listed) -> warnings.add(
                new Warning(kind, listed, List.copyOf(select.get(kind)), kind == Kind.OVERLAP ? pairs : List.of())));
        return warnings;
    }

    /** Whether it moves by itself under the asset's solver: Simulated, or Default as a ragdoll (World) */
    private static boolean simulates(PhysicsBody body, PhysicsAsset asset) {
        // a body only cloth collides with never simulates, whatever its type says
        return body.hasRigidShapes()
                && (body.physicsType == PhysicsType.SIMULATED
                        || body.physicsType == PhysicsType.DEFAULT && asset.solverType == PhysicsAssetSolverType.WORLD);
    }

    private static boolean small(ConstraintProfile p) {
        return p.swing1Motion == JointMotion.LIMITED && p.swing1Limit < SMALL_LIMIT
                || p.swing2Motion == JointMotion.LIMITED && p.swing2Limit < SMALL_LIMIT
                || p.twistMotion == JointMotion.LIMITED && p.upperTwistLimit - p.lowerTwistLimit < SMALL_LIMIT;
    }

    private static boolean slerpLocked(ConstraintProfile p) {
        return p.angularDriveMode == AngularDriveMode.SLERP
                && p.slerpDrive.isOn()
                && (p.twistMotion == JointMotion.LOCKED
                        || p.swing1Motion == JointMotion.LOCKED
                        || p.swing2Motion == JointMotion.LOCKED);
    }

    private static void add(
            Map<Kind, List<String>> names,
            Map<Kind, Set<PhysicsSelection>> select,
            Kind kind,
            String name,
            PhysicsSelection... what) {
        names.computeIfAbsent(kind, k -> new ArrayList<>()).add(name);
        select.computeIfAbsent(kind, k -> new LinkedHashSet<>()).addAll(List.of(what));
    }

    /**
     * Pairs that overlap where they rest and still collide: pushed apart the moment it starts. Each body's shapes bounded by
     * a sphere first — most pairs are far apart.
     */
    private static void overlaps(
            PhysicsAsset asset,
            Skeleton skeleton,
            Map<Kind, List<String>> names,
            Map<Kind, Set<PhysicsSelection>> select,
            List<String[]> pairs) {
        List<PhysicsBody> bodies = asset.bodies;
        int n = bodies.size();
        Matrix4f[] model = new Matrix4f[n];
        Vector3f[] centre = new Vector3f[n];
        float[] radius = new float[n];
        Matrix4f scratch = new Matrix4f();
        for (int i = 0; i < n; i++) {
            int joint = skeleton.indexOf(bodies.get(i).bone);
            if (joint < 0 || bodies.get(i).shapes.isEmpty()) {
                continue;
            }
            model[i] = skeleton.bindComponentTransform(joint, new Matrix4f(), scratch);
            centre[i] =
                    model[i].transformPosition(new Vector3f(bodies.get(i).shapes.getFirst().center));
            for (PhysicsShape shape : bodies.get(i).shapes) {
                Vector3f at = model[i].transformPosition(new Vector3f(shape.center));
                radius[i] = Math.max(radius[i], at.distance(centre[i]) + reach(shape));
            }
        }
        BiPredicate<String, String> collide = asset.collisionsUnder(constraint -> constraint.profile(null));
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                PhysicsBody a = bodies.get(i), b = bodies.get(j);
                if (model[i] == null
                        || model[j] == null
                        || centre[i].distance(centre[j]) > radius[i] + radius[j]
                        || !a.collisionEnabled
                        || !b.collisionEnabled
                        || !simulates(a, asset) && !simulates(b, asset)
                        || !collide.test(a.bone, b.bone)
                        || !touch(a, model[i], b, model[j])) {
                    continue;
                }
                add(
                        names,
                        select,
                        Kind.OVERLAP,
                        a.bone + " ↔ " + b.bone,
                        new PhysicsSelection.Body(a.bone),
                        new PhysicsSelection.Body(b.bone));
                pairs.add(new String[] {a.bone, b.bone});
            }
        }
    }

    /** How far from its centre a shape reaches. */
    private static float reach(PhysicsShape shape) {
        return switch (shape.kind) {
            case SPHERE -> shape.radius;
            case CAPSULE -> shape.radius + shape.halfHeight;
            case TAPERED_CAPSULE -> Math.max(shape.radius, shape.bottomRadius) + shape.halfHeight + shape.halfWidth;
            case BOX -> shape.halfExtents.length();
            case CONVEX -> {
                float far = 0;
                for (int i = 0; i + 2 < shape.convexPoints.length; i += 3) {
                    far = Math.max(
                            far,
                            new Vector3f(shape.convexPoints[i], shape.convexPoints[i + 1], shape.convexPoints[i + 2])
                                    .length());
                }
                yield far;
            }
        };
    }

    private static boolean touch(PhysicsBody a, Matrix4f aToModel, PhysicsBody b, Matrix4f bToModel) {
        for (PhysicsShape sa : a.shapes) {
            if (!sa.collisionEnabled || sa.clothOnly()) {
                continue;
            }
            for (PhysicsShape sb : b.shapes) {
                if (sb.collisionEnabled && !sb.clothOnly() && ShapeOverlap.overlaps(sa, aToModel, sb, bToModel)) {
                    return true;
                }
            }
        }
        return false;
    }
}
