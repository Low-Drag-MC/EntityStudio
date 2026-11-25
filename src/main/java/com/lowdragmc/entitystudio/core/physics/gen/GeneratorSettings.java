package com.lowdragmc.entitystudio.core.physics.gen;

import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.Objects;

/** How a physics asset is generated from a model — UE's {@code FPhysAssetCreateParams}, in blocks, with ours added. */
public final class GeneratorSettings {

    public enum ShapeType {
        BOX,
        CAPSULE,
        SPHERE,
        /** One hull around the bone's vertices, at most {@link #maxHullVertices} corners */
        CONVEX,
        /** Up to {@link #hullCount} hulls, split where that takes off the most empty space */
        MULTI_CONVEX,
        /** Ours: one fitted box per connected piece of the mesh — a blocky model's cuboids, each turned as it is */
        BLOCK_PARTS,
        /** UE's {@code EFG_TaperedCapsule}: fitted as the capsule is, both ends its radius, to be tapered by hand */
        TAPERED_CAPSULE
    }

    public enum VertexWeighting {
        /** A vertex counts for the bone weighing on it most */
        DOMINANT,
        /** For every bone weighing on it at all */
        ANY
    }

    /** How a new constraint's angles start — UE's angular constraint mode, and ours */
    public enum AngularLimits {
        FREE,
        LIMITED,
        LOCKED,
        /** Ours: a humanoid's bones by name get a ragdoll table, the rest {@link #LIMITED} */
        HUMANOID
    }

    /** Bones whose vertices span less (half their box's diagonal, children merged in) are merged into their parent (UE 20 cm) */
    @Configurable(name = "es.physics.gen.min_bone_size", tips = "es.physics.gen.min_bone_size.tips")
    @ConfigNumber(
            range = {0, 16},
            wheel = 0.01)
    public float minBoneSize = 0.2f;
    /** ... unless smaller than this: no vertices to speak of (UE's KINDA_SMALL_NUMBER) */
    public float minWeldSize = 1.0e-6f;

    @Configurable(name = "es.physics.gen.shape_type", tips = "es.physics.gen.shape_type.tips")
    public ShapeType shapeType = ShapeType.CAPSULE;

    @Configurable(name = "es.physics.gen.vertex_weighting", tips = "es.physics.gen.vertex_weighting.tips")
    public VertexWeighting vertexWeighting = VertexWeighting.DOMINANT;
    /** Fit to every triangle a bone's vertices touch rather than to those vertices alone (UE's bAlwaysUseVertices) */
    @Configurable(name = "es.physics.gen.use_triangles", tips = "es.physics.gen.use_triangles.tips")
    public boolean useTriangles = true;
    /** Turn each shape to the vertices' principal axes (UE's auto orient); otherwise the bone's axes */
    @Configurable(name = "es.physics.gen.orient_to_vertices", tips = "es.physics.gen.orient_to_vertices.tips")
    public boolean orientToVertices = true;
    /** A body also covers the vertices of the bones under it that have no body (UE) */
    @Configurable(name = "es.physics.gen.include_child_bones", tips = "es.physics.gen.include_child_bones.tips")
    public boolean includeChildBones = true;

    @Configurable(name = "es.physics.gen.create_constraints", tips = "es.physics.gen.create_constraints.tips")
    public boolean createConstraints = true;
    /** Every bone gets a body, however small (UE) */
    @Configurable(name = "es.physics.gen.body_for_all", tips = "es.physics.gen.body_for_all.tips")
    public boolean bodyForAll;
    /** The bodies start not colliding with each other: one collision group that misses itself (UE's table, all pairs) */
    @Configurable(name = "es.physics.gen.disable_collisions", tips = "es.physics.gen.disable_collisions.tips")
    public boolean disableCollisionsByDefault = true;

    @Configurable(name = "es.physics.gen.angular_limits", tips = "es.physics.gen.angular_limits.tips")
    public AngularLimits angularLimits = AngularLimits.HUMANOID;
    /** Degrees for {@link AngularLimits#LIMITED}: both swings and the twist either way (UE 45) */
    @Configurable(name = "es.physics.gen.default_limit", tips = "es.physics.gen.default_limit.tips")
    @ConfigNumber(
            range = {0, 180},
            wheel = 1)
    public float defaultLimit = 45;
    /** {@link ShapeType#CONVEX} and {@link ShapeType#MULTI_CONVEX}: corners per hull (UE 16) */
    @Configurable(name = "es.physics.gen.max_hull_vertices", tips = "es.physics.gen.max_hull_vertices.tips")
    @ConfigNumber(
            range = {4, 64},
            wheel = 1)
    public int maxHullVertices = 16;
    /** {@link ShapeType#MULTI_CONVEX}: hulls per bone at most (UE 4) */
    @Configurable(name = "es.physics.gen.hull_count", tips = "es.physics.gen.hull_count.tips")
    @ConfigNumber(
            range = {1, 16},
            wheel = 1)
    public int hullCount = 4;

    public static JointMotion motionOf(AngularLimits limits) {
        return switch (limits) {
            case FREE -> JointMotion.FREE;
            case LOCKED -> JointMotion.LOCKED;
            case LIMITED, HUMANOID -> JointMotion.LIMITED;
        };
    }

    public GeneratorSettings set(GeneratorSettings o) {
        minBoneSize = o.minBoneSize;
        minWeldSize = o.minWeldSize;
        shapeType = o.shapeType;
        vertexWeighting = o.vertexWeighting;
        useTriangles = o.useTriangles;
        orientToVertices = o.orientToVertices;
        includeChildBones = o.includeChildBones;
        createConstraints = o.createConstraints;
        bodyForAll = o.bodyForAll;
        disableCollisionsByDefault = o.disableCollisionsByDefault;
        angularLimits = o.angularLimits;
        defaultLimit = o.defaultLimit;
        maxHullVertices = o.maxHullVertices;
        hullCount = o.hullCount;
        return this;
    }

    public GeneratorSettings copy() {
        return new GeneratorSettings().set(this);
    }

    @Override
    public boolean equals(Object x) {
        return x instanceof GeneratorSettings o
                && Float.compare(minBoneSize, o.minBoneSize) == 0
                && Float.compare(minWeldSize, o.minWeldSize) == 0
                && shapeType == o.shapeType
                && vertexWeighting == o.vertexWeighting
                && useTriangles == o.useTriangles
                && orientToVertices == o.orientToVertices
                && includeChildBones == o.includeChildBones
                && createConstraints == o.createConstraints
                && bodyForAll == o.bodyForAll
                && disableCollisionsByDefault == o.disableCollisionsByDefault
                && angularLimits == o.angularLimits
                && Float.compare(defaultLimit, o.defaultLimit) == 0
                && maxHullVertices == o.maxHullVertices
                && hullCount == o.hullCount;
    }

    @Override
    public int hashCode() {
        return Objects.hash(minBoneSize, shapeType, vertexWeighting, angularLimits);
    }
}
