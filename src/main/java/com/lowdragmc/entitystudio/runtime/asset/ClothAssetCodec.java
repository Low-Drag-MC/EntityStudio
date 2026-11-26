package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothConfig;
import com.lowdragmc.entitystudio.core.cloth.ClothMask;
import com.lowdragmc.entitystudio.core.cloth.ClothTarget;
import com.lowdragmc.entitystudio.core.cloth.ClothWeightedValue;
import com.lowdragmc.entitystudio.core.io.FloatPacking;
import java.util.Locale;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A cloth on disk — {@code <name>.es_cloth.nbt} (design doc 72 §4.1). Enums by name; a missing value reads as its
 * default. Only what is authored: everything a {@code ClothBuild} works out is made again on load.
 */
public final class ClothAssetCodec {

    public static final String TYPE = "es_cloth";

    private ClothAssetCodec() {}

    public static CompoundTag write(ClothAsset asset) {
        CompoundTag tag = new CompoundTag();
        tag.putString("mesh", asset.mesh);
        tag.putInt("renderSubmesh", asset.renderSubmesh);
        tag.putInt("simSubmesh", asset.simSubmesh);
        tag.putString("physicsAsset", asset.physicsAsset);
        tag.putBoolean("hideSimMesh", asset.hideSimMesh);
        tag.put("config", writeConfig(asset.config));
        ListTag masks = new ListTag();
        for (ClothMask mask : asset.masks) {
            CompoundTag maskTag = new CompoundTag();
            maskTag.putString("name", mask.name);
            maskTag.putString("target", mask.target.name());
            maskTag.putBoolean("enabled", mask.enabled);
            maskTag.putIntArray("values", FloatPacking.pack(mask.values));
            masks.add(maskTag);
        }
        tag.put("masks", masks);
        tag.putBoolean("multipleInfluences", asset.useMultipleInfluences);
        tag.putFloat("kernelRadius", asset.skinningKernelRadius);
        tag.putBoolean("smoothTransition", asset.smoothTransition);
        tag.putIntArray("skinBlend", FloatPacking.pack(asset.skinBlend));
        tag.putInt("simVertexCount", asset.simVertexCount);
        tag.putLong("simPositionHash", asset.simPositionHash);
        tag.putInt("renderVertexCount", asset.renderVertexCount);
        tag.putLong("renderPositionHash", asset.renderPositionHash);
        tag.putIntArray("particlePositions", FloatPacking.pack(asset.particlePositions));
        tag.putIntArray("renderPositions", FloatPacking.pack(asset.renderPositions));
        return tag;
    }

    public static ClothAsset read(@Nullable CompoundTag tag) {
        ClothAsset asset = new ClothAsset();
        if (tag == null) {
            return asset;
        }
        asset.mesh = tag.getString("mesh");
        asset.renderSubmesh = tag.getInt("renderSubmesh");
        asset.simSubmesh = tag.contains("simSubmesh") ? tag.getInt("simSubmesh") : -1;
        asset.physicsAsset = tag.getString("physicsAsset");
        asset.hideSimMesh = !tag.contains("hideSimMesh") || tag.getBoolean("hideSimMesh");
        readConfig(tag.getCompound("config"), asset.config);
        ListTag masks = tag.getList("masks", Tag.TAG_COMPOUND);
        for (int i = 0; i < masks.size(); i++) {
            CompoundTag maskTag = masks.getCompound(i);
            asset.masks.add(new ClothMask(
                    maskTag.getString("name"),
                    ClothTarget.byName(maskTag.getString("target"), ClothTarget.MAX_DISTANCE),
                    maskTag.getBoolean("enabled"),
                    FloatPacking.unpack(maskTag.getIntArray("values"))));
        }
        asset.useMultipleInfluences = tag.getBoolean("multipleInfluences");
        asset.skinningKernelRadius =
                tag.contains("kernelRadius") ? tag.getFloat("kernelRadius") : asset.skinningKernelRadius;
        asset.smoothTransition = tag.getBoolean("smoothTransition");
        asset.skinBlend = FloatPacking.unpack(tag.getIntArray("skinBlend"));
        asset.simVertexCount = tag.getInt("simVertexCount");
        asset.simPositionHash = tag.getLong("simPositionHash");
        asset.renderVertexCount = tag.getInt("renderVertexCount");
        asset.renderPositionHash = tag.getLong("renderPositionHash");
        asset.particlePositions = FloatPacking.unpack(tag.getIntArray("particlePositions"));
        asset.renderPositions = FloatPacking.unpack(tag.getIntArray("renderPositions"));
        return asset;
    }

    static CompoundTag writeConfig(ClothConfig c) {
        CompoundTag tag = new CompoundTag();
        tag.putString("massMode", c.massMode.name());
        tag.putFloat("uniformMass", c.uniformMass);
        tag.putFloat("totalMass", c.totalMass);
        tag.putFloat("density", c.density);
        tag.putFloat("minPerParticleMass", c.minPerParticleMass);
        tag.putBoolean("useBendingElements", c.useBendingElements);
        tag.putFloat("bucklingRatio", c.bucklingRatio);
        tag.putBoolean("useGeodesicTethers", c.useGeodesicTethers);
        tag.putFloat("collisionThickness", c.collisionThickness);
        tag.putFloat("friction", c.friction);
        tag.putBoolean("useCcd", c.useCcd);
        tag.putBoolean("useSelfCollisions", c.useSelfCollisions);
        tag.putFloat("selfCollisionThickness", c.selfCollisionThickness);
        tag.putFloat("selfCollisionFriction", c.selfCollisionFriction);
        tag.putBoolean("useSelfIntersections", c.useSelfIntersections);
        tag.putBoolean("useSelfCollisionSpheres", c.useSelfCollisionSpheres);
        tag.putFloat("selfCollisionSphereRadius", c.selfCollisionSphereRadius);
        tag.putFloat("selfCollisionSphereStiffness", c.selfCollisionSphereStiffness);
        tag.putFloat("selfCollisionSphereRadiusCullMultiplier", c.selfCollisionSphereRadiusCullMultiplier);
        tag.putBoolean("useLegacyBackstop", c.useLegacyBackstop);
        tag.putFloat("damping", c.damping);
        tag.putFloat("localDamping", c.localDamping);
        tag.putBoolean("enableOuterDrag", c.enableOuterDrag);
        tag.putBoolean("enableOuterLift", c.enableOuterLift);
        tag.putBoolean("useGravityOverride", c.useGravityOverride);
        tag.putFloat("gravityScale", c.gravityScale);
        putVector(tag, "gravity", c.gravity);
        tag.putString("velocityScaleSpace", c.velocityScaleSpace.name());
        putVector(tag, "linearVelocityScale", c.linearVelocityScale);
        tag.putBoolean("enableLinearVelocityClamping", c.enableLinearVelocityClamping);
        putVector(tag, "maxLinearVelocity", c.maxLinearVelocity);
        tag.putBoolean("enableLinearAccelerationClamping", c.enableLinearAccelerationClamping);
        putVector(tag, "maxLinearAcceleration", c.maxLinearAcceleration);
        tag.putFloat("angularVelocityScale", c.angularVelocityScale);
        tag.putBoolean("enableAngularVelocityClamping", c.enableAngularVelocityClamping);
        tag.putFloat("maxAngularVelocity", c.maxAngularVelocity);
        tag.putBoolean("enableAngularAccelerationClamping", c.enableAngularAccelerationClamping);
        tag.putFloat("maxAngularAcceleration", c.maxAngularAcceleration);
        tag.putString("fictitiousForces", c.fictitiousForces.name());
        tag.putFloat("fictitiousAngularScale", c.fictitiousAngularScale);
        tag.putInt("iterationCount", c.iterationCount);
        tag.putInt("maxIterationCount", c.maxIterationCount);
        tag.putInt("subdivisionCount", c.subdivisionCount);
        CompoundTag weighted = new CompoundTag();
        for (ClothTarget target : ClothTarget.values()) {
            ClothWeightedValue value = c.weighted(target);
            if (value != null) {
                CompoundTag pair = new CompoundTag();
                pair.putFloat("low", value.low);
                pair.putFloat("high", value.high);
                weighted.put(key(target), pair);
            }
        }
        tag.put("weighted", weighted);
        return tag;
    }

    static void readConfig(CompoundTag tag, ClothConfig c) {
        c.massMode = enumOf(tag, "massMode", c.massMode);
        c.uniformMass = floatOr(tag, "uniformMass", c.uniformMass);
        c.totalMass = floatOr(tag, "totalMass", c.totalMass);
        c.density = floatOr(tag, "density", c.density);
        c.minPerParticleMass = floatOr(tag, "minPerParticleMass", c.minPerParticleMass);
        c.useBendingElements = booleanOr(tag, "useBendingElements", c.useBendingElements);
        c.bucklingRatio = floatOr(tag, "bucklingRatio", c.bucklingRatio);
        c.useGeodesicTethers = booleanOr(tag, "useGeodesicTethers", c.useGeodesicTethers);
        c.collisionThickness = floatOr(tag, "collisionThickness", c.collisionThickness);
        c.friction = floatOr(tag, "friction", c.friction);
        c.useCcd = booleanOr(tag, "useCcd", c.useCcd);
        c.useSelfCollisions = booleanOr(tag, "useSelfCollisions", c.useSelfCollisions);
        c.selfCollisionThickness = floatOr(tag, "selfCollisionThickness", c.selfCollisionThickness);
        c.selfCollisionFriction = floatOr(tag, "selfCollisionFriction", c.selfCollisionFriction);
        c.useSelfIntersections = booleanOr(tag, "useSelfIntersections", c.useSelfIntersections);
        c.useSelfCollisionSpheres = booleanOr(tag, "useSelfCollisionSpheres", c.useSelfCollisionSpheres);
        c.selfCollisionSphereRadius = floatOr(tag, "selfCollisionSphereRadius", c.selfCollisionSphereRadius);
        c.selfCollisionSphereStiffness = floatOr(tag, "selfCollisionSphereStiffness", c.selfCollisionSphereStiffness);
        c.selfCollisionSphereRadiusCullMultiplier =
                floatOr(tag, "selfCollisionSphereRadiusCullMultiplier", c.selfCollisionSphereRadiusCullMultiplier);
        c.useLegacyBackstop = booleanOr(tag, "useLegacyBackstop", c.useLegacyBackstop);
        c.damping = floatOr(tag, "damping", c.damping);
        c.localDamping = floatOr(tag, "localDamping", c.localDamping);
        c.enableOuterDrag = booleanOr(tag, "enableOuterDrag", c.enableOuterDrag);
        c.enableOuterLift = booleanOr(tag, "enableOuterLift", c.enableOuterLift);
        c.useGravityOverride = booleanOr(tag, "useGravityOverride", c.useGravityOverride);
        c.gravityScale = floatOr(tag, "gravityScale", c.gravityScale);
        readVector(tag, "gravity", c.gravity);
        c.velocityScaleSpace = enumOf(tag, "velocityScaleSpace", c.velocityScaleSpace);
        readVector(tag, "linearVelocityScale", c.linearVelocityScale);
        c.enableLinearVelocityClamping = booleanOr(tag, "enableLinearVelocityClamping", c.enableLinearVelocityClamping);
        readVector(tag, "maxLinearVelocity", c.maxLinearVelocity);
        c.enableLinearAccelerationClamping =
                booleanOr(tag, "enableLinearAccelerationClamping", c.enableLinearAccelerationClamping);
        readVector(tag, "maxLinearAcceleration", c.maxLinearAcceleration);
        c.angularVelocityScale = floatOr(tag, "angularVelocityScale", c.angularVelocityScale);
        c.enableAngularVelocityClamping =
                booleanOr(tag, "enableAngularVelocityClamping", c.enableAngularVelocityClamping);
        c.maxAngularVelocity = floatOr(tag, "maxAngularVelocity", c.maxAngularVelocity);
        c.enableAngularAccelerationClamping =
                booleanOr(tag, "enableAngularAccelerationClamping", c.enableAngularAccelerationClamping);
        c.maxAngularAcceleration = floatOr(tag, "maxAngularAcceleration", c.maxAngularAcceleration);
        c.fictitiousForces = enumOf(tag, "fictitiousForces", c.fictitiousForces);
        c.fictitiousAngularScale = floatOr(tag, "fictitiousAngularScale", c.fictitiousAngularScale);
        c.iterationCount = tag.contains("iterationCount") ? tag.getInt("iterationCount") : c.iterationCount;
        c.maxIterationCount = tag.contains("maxIterationCount") ? tag.getInt("maxIterationCount") : c.maxIterationCount;
        c.subdivisionCount = tag.contains("subdivisionCount") ? tag.getInt("subdivisionCount") : c.subdivisionCount;
        CompoundTag weighted = tag.getCompound("weighted");
        for (ClothTarget target : ClothTarget.values()) {
            ClothWeightedValue value = c.weighted(target);
            if (value != null && weighted.contains(key(target), Tag.TAG_COMPOUND)) {
                CompoundTag pair = weighted.getCompound(key(target));
                value.set(floatOr(pair, "low", value.low), floatOr(pair, "high", value.high));
            }
        }
    }

    private static String key(ClothTarget target) {
        return target.name().toLowerCase(Locale.ROOT);
    }

    private static void putVector(CompoundTag tag, String key, Vector3f vector) {
        tag.putIntArray(key, FloatPacking.pack(new float[] {vector.x, vector.y, vector.z}));
    }

    private static void readVector(CompoundTag tag, String key, Vector3f into) {
        if (tag.contains(key)) {
            float[] values = FloatPacking.unpack(tag.getIntArray(key));
            if (values.length == 3) {
                into.set(values[0], values[1], values[2]);
            }
        }
    }

    private static float floatOr(CompoundTag tag, String key, float fallback) {
        return tag.contains(key) ? tag.getFloat(key) : fallback;
    }

    private static boolean booleanOr(CompoundTag tag, String key, boolean fallback) {
        return tag.contains(key) ? tag.getBoolean(key) : fallback;
    }

    private static <E extends Enum<E>> E enumOf(CompoundTag tag, String key, E fallback) {
        String name = tag.getString(key);
        for (E value : fallback.getDeclaringClass().getEnumConstants()) {
            if (value.name().equals(name)) {
                return value;
            }
        }
        return fallback;
    }
}
