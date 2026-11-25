package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveCodec;
import com.lowdragmc.entitystudio.core.io.FloatPacking;
import com.lowdragmc.entitystudio.core.physics.AngularDriveMode;
import com.lowdragmc.entitystudio.core.physics.BodyPairRule;
import com.lowdragmc.entitystudio.core.physics.CollisionGroup;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.DriveSettings;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.LimitSettings;
import com.lowdragmc.entitystudio.core.physics.PhysicalAnimationSettings;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsAssetSolverType;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsChain;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.physics.Provenance;
import com.lowdragmc.entitystudio.core.physics.SpringSetting;
import com.lowdragmc.entitystudio.core.physics.SwingShape;
import com.lowdragmc.entitystudio.core.physics.gen.GeneratorSettings;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A physics asset on disk — {@code <name>.es_physics_asset.nbt} (doc 56 §17.2). Enums by name, so reordering one
 * never reinterprets a file; a missing value reads as its default.
 */
public final class PhysicsAssetCodec {

    public static final String TYPE = "es_physics_asset";

    private PhysicsAssetCodec() {}

    public static CompoundTag write(@Nullable PhysicsAsset asset) {
        CompoundTag tag = new CompoundTag();
        if (asset == null) {
            return tag;
        }
        ListTag bodies = new ListTag();
        asset.bodies.forEach(body -> bodies.add(writeBody(body)));
        tag.put("bodies", bodies);
        ListTag constraints = new ListTag();
        asset.constraints.forEach(constraint -> constraints.add(writeConstraint(constraint)));
        tag.put("constraints", constraints);
        ListTag groups = new ListTag();
        for (CollisionGroup group : asset.collisionGroups) {
            CompoundTag groupTag = new CompoundTag();
            groupTag.putString("name", group.name);
            groupTag.putInt("color", group.color);
            groupTag.put("bones", strings(group.bones));
            groupTag.putBoolean("selfCollide", group.selfCollide);
            groups.add(groupTag);
        }
        tag.put("groups", groups);
        ListTag pairs = new ListTag();
        for (BodyPairRule rule : asset.pairRules) {
            CompoundTag pair = new CompoundTag();
            pair.putString("a", rule.boneA());
            pair.putString("b", rule.boneB());
            pair.putBoolean("collide", rule.collide());
            pairs.add(pair);
        }
        tag.put("pairs", pairs);
        ListTag chains = new ListTag();
        asset.chains.forEach(chain -> chains.add(writeChain(chain)));
        tag.put("chains", chains);
        tag.put("constraintProfiles", strings(asset.constraintProfiles));
        tag.put("physicalAnimationProfiles", strings(asset.physicalAnimationProfiles));
        tag.putBoolean("notForDedicatedServer", asset.notForDedicatedServer);
        tag.putString("solverType", asset.solverType.name());
        return tag;
    }

    public static PhysicsAsset read(@Nullable CompoundTag tag) {
        PhysicsAsset asset = new PhysicsAsset();
        if (tag == null) {
            return asset;
        }
        for (CompoundTag body : compounds(tag, "bodies")) {
            PhysicsBody read = readBody(body);
            if (!read.bone.isEmpty() && asset.body(read.bone) == null) {
                asset.bodies.add(read);
            }
        }
        for (CompoundTag constraint : compounds(tag, "constraints")) {
            asset.constraints.add(readConstraint(constraint));
        }
        for (CompoundTag groupTag : compounds(tag, "groups")) {
            CollisionGroup group = new CollisionGroup();
            group.name = groupTag.getString("name");
            group.color = groupTag.contains("color") ? groupTag.getInt("color") : group.color;
            group.bones.addAll(strings(groupTag, "bones"));
            group.selfCollide = groupTag.getBoolean("selfCollide");
            asset.collisionGroups.add(group);
        }
        for (CompoundTag pair : compounds(tag, "pairs")) {
            String a = pair.getString("a"), b = pair.getString("b");
            if (!a.isEmpty() && !b.isEmpty()) {
                asset.setPairRule(a, b, pair.getBoolean("collide"));
            }
        }
        for (CompoundTag chain : compounds(tag, "chains")) {
            PhysicsChain read = readChain(chain);
            if (!read.id.isEmpty() && asset.chain(read.id) == null) {
                asset.chains.add(read);
            }
        }
        asset.constraintProfiles.addAll(strings(tag, "constraintProfiles"));
        asset.physicalAnimationProfiles.addAll(strings(tag, "physicalAnimationProfiles"));
        asset.notForDedicatedServer = tag.getBoolean("notForDedicatedServer");
        asset.solverType = enumOf(PhysicsAssetSolverType.class, tag.getString("solverType"), asset.solverType);
        return asset;
    }

    // ---- chains --------------------------------------------------------------------------------

    private static CompoundTag writeChain(PhysicsChain chain) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", chain.id);
        tag.putString("name", chain.name);
        tag.put("roots", strings(chain.roots));
        tag.put("excluded", strings(chain.excluded));
        tag.putString("preset", chain.preset);
        tag.putString("group", chain.group);
        tag.put("rules", strings(chain.rules));
        tag.put("settings", writeChainSettings(chain));
        return tag;
    }

    private static PhysicsChain readChain(CompoundTag tag) {
        PhysicsChain chain = new PhysicsChain();
        chain.id = tag.getString("id");
        chain.name = tag.contains("name") ? tag.getString("name") : chain.name;
        chain.roots.addAll(strings(tag, "roots"));
        chain.excluded.addAll(strings(tag, "excluded"));
        chain.preset = tag.getString("preset");
        chain.group = tag.contains("group") ? tag.getString("group") : chain.group;
        chain.rules.addAll(strings(tag, "rules"));
        readChainSettings(tag.getCompound("settings"), chain);
        return chain;
    }

    /** A chain's settings alone — what a chain preset is (doc 56 §17.14). */
    public static CompoundTag writeChainSettings(PhysicsChain chain) {
        CompoundTag tag = new CompoundTag();
        tag.putString("shapeType", chain.shapeType.name());
        tag.putFloat("thickness", chain.thickness);
        tag.put("thicknessAlong", RichCurveCodec.writeCurve(chain.thicknessAlong));
        tag.putFloat("mass", chain.mass);
        tag.put("massAlong", RichCurveCodec.writeCurve(chain.massAlong));
        tag.putString("limitShape", chain.limitShape.name());
        tag.putFloat("swing", chain.swing);
        tag.putFloat("swing2", chain.swing2);
        tag.put("swingAlong", RichCurveCodec.writeCurve(chain.swingAlong));
        tag.putFloat("twist", chain.twist);
        tag.put("twistAlong", RichCurveCodec.writeCurve(chain.twistAlong));
        tag.putFloat("stiffness", chain.stiffness);
        tag.put("stiffnessAlong", RichCurveCodec.writeCurve(chain.stiffnessAlong));
        tag.putFloat("stiffnessDamping", chain.stiffnessDamping);
        tag.putFloat("gravityScale", chain.gravityScale);
        tag.putFloat("linearDamping", chain.linearDamping);
        tag.putFloat("angularDamping", chain.angularDamping);
        tag.putBoolean("collidesWithOthers", chain.collidesWithOthers);
        return tag;
    }

    /** Into {@code chain}'s settings: what the tag has, each missing one as it was. */
    public static void readChainSettings(CompoundTag tag, PhysicsChain chain) {
        chain.shapeType = enumOf(GeneratorSettings.ShapeType.class, tag.getString("shapeType"), chain.shapeType);
        chain.thickness = number(tag, "thickness", chain.thickness);
        readAlong(tag, "thicknessAlong", chain.thicknessAlong);
        chain.mass = number(tag, "mass", chain.mass);
        readAlong(tag, "massAlong", chain.massAlong);
        chain.limitShape = enumOf(PhysicsChain.LimitShape.class, tag.getString("limitShape"), chain.limitShape);
        chain.swing = number(tag, "swing", chain.swing);
        chain.swing2 = number(tag, "swing2", chain.swing2);
        readAlong(tag, "swingAlong", chain.swingAlong);
        chain.twist = number(tag, "twist", chain.twist);
        readAlong(tag, "twistAlong", chain.twistAlong);
        chain.stiffness = number(tag, "stiffness", chain.stiffness);
        readAlong(tag, "stiffnessAlong", chain.stiffnessAlong);
        chain.stiffnessDamping = number(tag, "stiffnessDamping", chain.stiffnessDamping);
        chain.gravityScale = number(tag, "gravityScale", chain.gravityScale);
        chain.linearDamping = number(tag, "linearDamping", chain.linearDamping);
        chain.angularDamping = number(tag, "angularDamping", chain.angularDamping);
        chain.collidesWithOthers = bool(tag, "collidesWithOthers", chain.collidesWithOthers);
    }

    private static void readAlong(CompoundTag tag, String key, RichCurve into) {
        if (tag.contains(key)) {
            RichCurveCodec.readCurve(tag.getCompound(key), into);
        }
    }

    // ---- bodies --------------------------------------------------------------------------------

    private static CompoundTag writeBody(PhysicsBody body) {
        CompoundTag tag = new CompoundTag();
        tag.putString("bone", body.bone);
        tag.putString("type", body.physicsType.name());
        tag.putBoolean("collision", body.collisionEnabled);
        ListTag shapes = new ListTag();
        body.shapes.forEach(shape -> shapes.add(writeShape(shape)));
        tag.put("shapes", shapes);
        tag.putBoolean("bounds", body.considerForBounds);
        if (body.physicalMaterial != null) {
            tag.putString("material", body.physicalMaterial);
        }
        tag.putBoolean("overrideMass", body.overrideMass);
        tag.putFloat("mass", body.massKg);
        tag.putFloat("massScale", body.massScale);
        tag.putIntArray("comNudge", vector(body.centerOfMassNudge));
        tag.putIntArray("inertiaScale", vector(body.inertiaScale));
        tag.putBoolean("inertiaConditioning", body.inertiaConditioning);
        tag.putFloat("linearDamping", body.linearDamping);
        tag.putFloat("angularDamping", body.angularDamping);
        tag.putBoolean("gravity", body.enableGravity);
        tag.putFloat("gravityScale", body.gravityScale);
        tag.putFloat("gravityFalloff", body.gravityFalloff);
        tag.putBoolean("ccd", body.useCcd);
        tag.putBoolean("blocks", body.collideBlocks);
        tag.putBoolean("rigidBodies", body.collideRigidBodies);
        tag.putBoolean("entities", body.collideEntities);
        tag.putString("sleep", body.sleepFamily.name());
        tag.putFloat("sleepScale", body.sleepThresholdMultiplier);
        tag.putBoolean("skipScale", body.skipScaleFromAnimation);
        ListTag animation = new ListTag();
        body.physicalAnimation.forEach((profile, settings) -> {
            CompoundTag entry = new CompoundTag();
            entry.putString("profile", profile);
            entry.putBoolean("local", settings.local);
            entry.put("orientation", writeSpring(settings.orientation));
            entry.put("position", writeSpring(settings.position));
            entry.putFloat("maxLinearForce", settings.maxLinearForce);
            entry.putFloat("maxAngularForce", settings.maxAngularForce);
            animation.add(entry);
        });
        tag.put("physicalAnimation", animation);
        tag.put("provenance", writeProvenance(body.provenance));
        return tag;
    }

    private static PhysicsBody readBody(CompoundTag tag) {
        PhysicsBody body = new PhysicsBody(tag.getString("bone"));
        body.physicsType = enumOf(PhysicsType.class, tag.getString("type"), body.physicsType);
        body.collisionEnabled = bool(tag, "collision", body.collisionEnabled);
        for (CompoundTag shape : compounds(tag, "shapes")) {
            body.shapes.add(readShape(shape));
        }
        body.considerForBounds = bool(tag, "bounds", body.considerForBounds);
        body.physicalMaterial = tag.contains("material", Tag.TAG_STRING) ? tag.getString("material") : null;
        body.overrideMass = tag.getBoolean("overrideMass");
        body.massKg = number(tag, "mass", body.massKg);
        body.massScale = number(tag, "massScale", body.massScale);
        readVector(tag, "comNudge", body.centerOfMassNudge);
        readVector(tag, "inertiaScale", body.inertiaScale);
        body.inertiaConditioning = bool(tag, "inertiaConditioning", body.inertiaConditioning);
        body.linearDamping = number(tag, "linearDamping", body.linearDamping);
        body.angularDamping = number(tag, "angularDamping", body.angularDamping);
        body.enableGravity = bool(tag, "gravity", body.enableGravity);
        body.gravityScale = number(tag, "gravityScale", body.gravityScale);
        body.gravityFalloff = number(tag, "gravityFalloff", body.gravityFalloff);
        body.useCcd = tag.getBoolean("ccd");
        body.collideBlocks = bool(tag, "blocks", body.collideBlocks);
        body.collideRigidBodies = bool(tag, "rigidBodies", body.collideRigidBodies);
        body.collideEntities = bool(tag, "entities", body.collideEntities);
        body.sleepFamily = enumOf(PhysicsBody.SleepFamily.class, tag.getString("sleep"), body.sleepFamily);
        body.sleepThresholdMultiplier = number(tag, "sleepScale", body.sleepThresholdMultiplier);
        body.skipScaleFromAnimation = tag.getBoolean("skipScale");
        for (CompoundTag entry : compounds(tag, "physicalAnimation")) {
            String profile = entry.getString("profile");
            if (profile.isEmpty()) {
                continue;
            }
            PhysicalAnimationSettings settings = new PhysicalAnimationSettings();
            settings.local = bool(entry, "local", settings.local);
            readSpring(entry, "orientation", settings.orientation);
            readSpring(entry, "position", settings.position);
            settings.maxLinearForce = entry.getFloat("maxLinearForce");
            settings.maxAngularForce = entry.getFloat("maxAngularForce");
            body.physicalAnimation.put(profile, settings);
        }
        readProvenance(tag, body.provenance);
        return body;
    }

    private static CompoundTag writeShape(PhysicsShape shape) {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", shape.name);
        tag.putString("kind", shape.kind.name());
        tag.putIntArray("center", vector(shape.center));
        tag.putIntArray("rotation", rotation(shape.rotation));
        switch (shape.kind) {
            case SPHERE -> tag.putFloat("radius", shape.radius);
            case BOX -> tag.putIntArray("halfExtents", vector(shape.halfExtents));
            case CAPSULE -> {
                tag.putFloat("radius", shape.radius);
                tag.putFloat("halfHeight", shape.halfHeight);
            }
            case CONVEX -> {
                tag.putIntArray("points", FloatPacking.pack(shape.convexPoints));
                tag.putIntArray("triangles", shape.convexTriangles);
            }
            case TAPERED_CAPSULE -> {
                tag.putFloat("radius", shape.radius);
                tag.putFloat("bottomRadius", shape.bottomRadius);
                tag.putFloat("halfHeight", shape.halfHeight);
                tag.putFloat("halfWidth", shape.halfWidth);
                tag.putBoolean("oneSided", shape.oneSided);
            }
        }
        tag.putBoolean("mass", shape.contributeToMass);
        tag.putBoolean("collision", shape.collisionEnabled);
        return tag;
    }

    private static PhysicsShape readShape(CompoundTag tag) {
        PhysicsShape shape = new PhysicsShape();
        shape.name = tag.getString("name");
        shape.kind = enumOf(PhysicsShape.Kind.class, tag.getString("kind"), shape.kind);
        readVector(tag, "center", shape.center);
        readRotation(tag, "rotation", shape.rotation);
        shape.radius = number(tag, "radius", shape.radius);
        shape.halfHeight = number(tag, "halfHeight", shape.halfHeight);
        shape.bottomRadius = number(tag, "bottomRadius", shape.bottomRadius);
        shape.halfWidth = number(tag, "halfWidth", shape.halfWidth);
        shape.oneSided = bool(tag, "oneSided", shape.oneSided);
        readVector(tag, "halfExtents", shape.halfExtents);
        if (shape.kind == PhysicsShape.Kind.CONVEX) {
            float[] points = FloatPacking.unpack(tag.getIntArray("points"));
            int[] triangles = tag.getIntArray("triangles");
            boolean valid = points.length % 3 == 0 && triangles.length % 3 == 0;
            for (int index : triangles) {
                valid &= index >= 0 && 3 * index < points.length;
            }
            if (valid) {
                shape.convexPoints = points;
                shape.convexTriangles = triangles;
            }
        }
        shape.contributeToMass = bool(tag, "mass", shape.contributeToMass);
        shape.collisionEnabled = bool(tag, "collision", shape.collisionEnabled);
        return shape;
    }

    // ---- constraints ---------------------------------------------------------------------------

    private static CompoundTag writeConstraint(PhysicsConstraint constraint) {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", constraint.name);
        tag.putString("child", constraint.childBone);
        tag.putString("parent", constraint.parentBone);
        tag.putIntArray("childPosition", vector(constraint.childPosition));
        tag.putIntArray("childRotation", rotation(constraint.childRotation));
        tag.putIntArray("parentPosition", vector(constraint.parentPosition));
        tag.putIntArray("parentRotation", rotation(constraint.parentRotation));
        tag.putBoolean("scaleLinearLimits", constraint.scaleLinearLimits);
        tag.put("profile", writeProfile(constraint.profile));
        ListTag profiles = new ListTag();
        constraint.profiles.forEach((name, profile) -> {
            CompoundTag entry = writeProfile(profile);
            entry.putString("profileName", name);
            profiles.add(entry);
        });
        tag.put("profiles", profiles);
        tag.put("provenance", writeProvenance(constraint.provenance));
        return tag;
    }

    private static PhysicsConstraint readConstraint(CompoundTag tag) {
        PhysicsConstraint constraint = new PhysicsConstraint();
        constraint.name = tag.getString("name");
        constraint.childBone = tag.getString("child");
        constraint.parentBone = tag.getString("parent");
        readVector(tag, "childPosition", constraint.childPosition);
        readRotation(tag, "childRotation", constraint.childRotation);
        readVector(tag, "parentPosition", constraint.parentPosition);
        readRotation(tag, "parentRotation", constraint.parentRotation);
        constraint.scaleLinearLimits = bool(tag, "scaleLinearLimits", constraint.scaleLinearLimits);
        readProfile(tag.getCompound("profile"), constraint.profile);
        for (CompoundTag entry : compounds(tag, "profiles")) {
            String name = entry.getString("profileName");
            if (!name.isEmpty()) {
                constraint.profiles.put(name, readProfile(entry, new ConstraintProfile()));
            }
        }
        readProvenance(tag, constraint.provenance);
        return constraint;
    }

    /** A constraint profile whole — a physics asset's joint's, and a Physics Constraint component's (doc 56 §21.11). */
    public static CompoundTag writeProfile(ConstraintProfile p) {
        CompoundTag tag = new CompoundTag();
        tag.putString("linearX", p.linearXMotion.name());
        tag.putString("linearY", p.linearYMotion.name());
        tag.putString("linearZ", p.linearZMotion.name());
        tag.putFloat("linearLimit", p.linearLimit);
        tag.put("linearLimitSettings", writeLimit(p.linearLimitSettings));
        tag.putString("twist", p.twistMotion.name());
        tag.putString("swing1", p.swing1Motion.name());
        tag.putString("swing2", p.swing2Motion.name());
        tag.putFloat("lowerTwist", p.lowerTwistLimit);
        tag.putFloat("upperTwist", p.upperTwistLimit);
        tag.putFloat("swing1Limit", p.swing1Limit);
        tag.putFloat("swing2Limit", p.swing2Limit);
        tag.putString("swingShape", p.swingShape.name());
        tag.put("twistLimitSettings", writeLimit(p.twistLimitSettings));
        tag.put("swingLimitSettings", writeLimit(p.swingLimitSettings));
        tag.put("linearDriveX", writeDrive(p.linearDriveX));
        tag.put("linearDriveY", writeDrive(p.linearDriveY));
        tag.put("linearDriveZ", writeDrive(p.linearDriveZ));
        tag.putIntArray("linearPositionTarget", vector(p.linearPositionTarget));
        tag.putIntArray("linearVelocityTarget", vector(p.linearVelocityTarget));
        tag.putString("angularDriveMode", p.angularDriveMode.name());
        tag.put("slerpDrive", writeDrive(p.slerpDrive));
        tag.put("twistDrive", writeDrive(p.twistDrive));
        tag.put("swingDrive", writeDrive(p.swingDrive));
        tag.putIntArray("orientationTarget", rotation(p.orientationTarget));
        tag.putIntArray("angularVelocityTarget", vector(p.angularVelocityTarget));
        tag.putBoolean("disableCollision", p.disableCollision);
        tag.putBoolean("parentDominates", p.parentDominates);
        tag.putBoolean("massConditioning", p.massConditioning);
        tag.putBoolean("projection", p.projection);
        tag.putFloat("projectionLinearTolerance", p.projectionLinearTolerance);
        tag.putFloat("projectionAngularTolerance", p.projectionAngularTolerance);
        tag.putFloat("projectionLinearAlpha", p.projectionLinearAlpha);
        tag.putFloat("projectionAngularAlpha", p.projectionAngularAlpha);
        tag.putBoolean("linearBreakable", p.linearBreakable);
        tag.putFloat("linearBreakThreshold", p.linearBreakThreshold);
        tag.putBoolean("angularBreakable", p.angularBreakable);
        tag.putFloat("angularBreakThreshold", p.angularBreakThreshold);
        tag.putBoolean("linearPlasticity", p.linearPlasticity);
        tag.putFloat("linearPlasticityThreshold", p.linearPlasticityThreshold);
        tag.putString("linearPlasticityType", p.linearPlasticityType.name().toLowerCase(Locale.ROOT));
        tag.putBoolean("angularPlasticity", p.angularPlasticity);
        tag.putFloat("angularPlasticityThreshold", p.angularPlasticityThreshold);
        return tag;
    }

    public static ConstraintProfile readProfile(CompoundTag tag, ConstraintProfile p) {
        p.linearXMotion = enumOf(JointMotion.class, tag.getString("linearX"), p.linearXMotion);
        p.linearYMotion = enumOf(JointMotion.class, tag.getString("linearY"), p.linearYMotion);
        p.linearZMotion = enumOf(JointMotion.class, tag.getString("linearZ"), p.linearZMotion);
        p.linearLimit = number(tag, "linearLimit", p.linearLimit);
        readLimit(tag, "linearLimitSettings", p.linearLimitSettings);
        p.twistMotion = enumOf(JointMotion.class, tag.getString("twist"), p.twistMotion);
        p.swing1Motion = enumOf(JointMotion.class, tag.getString("swing1"), p.swing1Motion);
        p.swing2Motion = enumOf(JointMotion.class, tag.getString("swing2"), p.swing2Motion);
        p.lowerTwistLimit = number(tag, "lowerTwist", p.lowerTwistLimit);
        p.upperTwistLimit = number(tag, "upperTwist", p.upperTwistLimit);
        p.swing1Limit = number(tag, "swing1Limit", p.swing1Limit);
        p.swing2Limit = number(tag, "swing2Limit", p.swing2Limit);
        p.swingShape = enumOf(SwingShape.class, tag.getString("swingShape"), p.swingShape);
        readLimit(tag, "twistLimitSettings", p.twistLimitSettings);
        readLimit(tag, "swingLimitSettings", p.swingLimitSettings);
        readDrive(tag, "linearDriveX", p.linearDriveX);
        readDrive(tag, "linearDriveY", p.linearDriveY);
        readDrive(tag, "linearDriveZ", p.linearDriveZ);
        readVector(tag, "linearPositionTarget", p.linearPositionTarget);
        readVector(tag, "linearVelocityTarget", p.linearVelocityTarget);
        p.angularDriveMode = enumOf(AngularDriveMode.class, tag.getString("angularDriveMode"), p.angularDriveMode);
        readDrive(tag, "slerpDrive", p.slerpDrive);
        readDrive(tag, "twistDrive", p.twistDrive);
        readDrive(tag, "swingDrive", p.swingDrive);
        readRotation(tag, "orientationTarget", p.orientationTarget);
        readVector(tag, "angularVelocityTarget", p.angularVelocityTarget);
        p.disableCollision = tag.getBoolean("disableCollision");
        p.parentDominates = tag.getBoolean("parentDominates");
        p.massConditioning = bool(tag, "massConditioning", p.massConditioning);
        p.projection = bool(tag, "projection", p.projection);
        p.projectionLinearTolerance = number(tag, "projectionLinearTolerance", p.projectionLinearTolerance);
        p.projectionAngularTolerance = number(tag, "projectionAngularTolerance", p.projectionAngularTolerance);
        p.projectionLinearAlpha = number(tag, "projectionLinearAlpha", p.projectionLinearAlpha);
        p.projectionAngularAlpha = number(tag, "projectionAngularAlpha", p.projectionAngularAlpha);
        p.linearBreakable = tag.getBoolean("linearBreakable");
        p.linearBreakThreshold = number(tag, "linearBreakThreshold", p.linearBreakThreshold);
        p.angularBreakable = tag.getBoolean("angularBreakable");
        p.angularBreakThreshold = number(tag, "angularBreakThreshold", p.angularBreakThreshold);
        p.linearPlasticity = tag.getBoolean("linearPlasticity");
        p.linearPlasticityThreshold = number(tag, "linearPlasticityThreshold", p.linearPlasticityThreshold);
        p.linearPlasticityType = enumOf(
                ConstraintProfile.PlasticityType.class, tag.getString("linearPlasticityType"), p.linearPlasticityType);
        p.angularPlasticity = tag.getBoolean("angularPlasticity");
        p.angularPlasticityThreshold = number(tag, "angularPlasticityThreshold", p.angularPlasticityThreshold);
        return p;
    }

    private static CompoundTag writeLimit(LimitSettings limit) {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("soft", limit.soft);
        tag.put("spring", writeSpring(limit.spring));
        tag.putFloat("restitution", limit.restitution);
        return tag;
    }

    private static void readLimit(CompoundTag parent, String key, LimitSettings limit) {
        if (!parent.contains(key, Tag.TAG_COMPOUND)) {
            return;
        }
        CompoundTag tag = parent.getCompound(key);
        limit.soft = tag.getBoolean("soft");
        readSpring(tag, "spring", limit.spring);
        limit.restitution = tag.getFloat("restitution");
    }

    private static CompoundTag writeDrive(DriveSettings drive) {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("position", drive.positionDrive);
        tag.putBoolean("velocity", drive.velocityDrive);
        tag.put("spring", writeSpring(drive.spring));
        tag.putFloat("maxForce", drive.maxForce);
        return tag;
    }

    private static void readDrive(CompoundTag parent, String key, DriveSettings drive) {
        if (!parent.contains(key, Tag.TAG_COMPOUND)) {
            return;
        }
        CompoundTag tag = parent.getCompound(key);
        drive.positionDrive = tag.getBoolean("position");
        drive.velocityDrive = tag.getBoolean("velocity");
        readSpring(tag, "spring", drive.spring);
        drive.maxForce = tag.getFloat("maxForce");
    }

    static CompoundTag writeSpring(SpringSetting spring) {
        CompoundTag tag = new CompoundTag();
        tag.putString("mode", spring.mode.name());
        tag.putFloat("frequency", spring.frequency);
        tag.putFloat("dampingRatio", spring.dampingRatio);
        tag.putFloat("stiffness", spring.stiffness);
        tag.putFloat("damping", spring.damping);
        return tag;
    }

    static void readSpring(CompoundTag parent, String key, SpringSetting spring) {
        if (!parent.contains(key, Tag.TAG_COMPOUND)) {
            return;
        }
        CompoundTag tag = parent.getCompound(key);
        spring.mode = enumOf(SpringSetting.Mode.class, tag.getString("mode"), spring.mode);
        spring.frequency = number(tag, "frequency", spring.frequency);
        spring.dampingRatio = number(tag, "dampingRatio", spring.dampingRatio);
        spring.stiffness = number(tag, "stiffness", spring.stiffness);
        spring.damping = number(tag, "damping", spring.damping);
    }

    private static CompoundTag writeProvenance(Provenance provenance) {
        CompoundTag tag = new CompoundTag();
        if (provenance.source != null) {
            tag.putString("source", provenance.source);
        }
        tag.put("overrides", strings(List.copyOf(provenance.overrides())));
        return tag;
    }

    private static void readProvenance(CompoundTag parent, Provenance provenance) {
        CompoundTag tag = parent.getCompound("provenance");
        provenance.source = tag.contains("source", Tag.TAG_STRING) ? tag.getString("source") : null;
        strings(tag, "overrides").forEach(provenance::override);
    }

    // ---- helpers -------------------------------------------------------------------------------

    private static List<CompoundTag> compounds(CompoundTag tag, String key) {
        ListTag list = tag.getList(key, Tag.TAG_COMPOUND);
        List<CompoundTag> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            out.add(list.getCompound(i));
        }
        return out;
    }

    private static ListTag strings(List<String> values) {
        ListTag list = new ListTag();
        values.forEach(value -> list.add(StringTag.valueOf(value)));
        return list;
    }

    private static List<String> strings(CompoundTag tag, String key) {
        ListTag list = tag.getList(key, Tag.TAG_STRING);
        List<String> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            String value = list.getString(i);
            if (!value.isEmpty()) {
                out.add(value);
            }
        }
        return out;
    }

    private static int[] vector(Vector3f v) {
        return FloatPacking.pack(new float[] {v.x, v.y, v.z});
    }

    private static void readVector(CompoundTag tag, String key, Vector3f into) {
        float[] v = FloatPacking.unpack(tag.getIntArray(key));
        if (v.length == 3 && Float.isFinite(v[0]) && Float.isFinite(v[1]) && Float.isFinite(v[2])) {
            into.set(v[0], v[1], v[2]);
        }
    }

    private static int[] rotation(Quaternionf q) {
        return FloatPacking.pack(new float[] {q.x, q.y, q.z, q.w});
    }

    private static void readRotation(CompoundTag tag, String key, Quaternionf into) {
        float[] q = FloatPacking.unpack(tag.getIntArray(key));
        if (q.length == 4) {
            float length = (float) Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]);
            if (!(length > 1e-6f) || !Float.isFinite(length)) {
                return;
            }
            // one written here is unit already, and comes back bit for bit; only an edited file is made unit
            float k = Math.abs(length - 1) > 1e-4f ? 1 / length : 1;
            into.set(q[0] * k, q[1] * k, q[2] * k, q[3] * k);
        }
    }

    static float number(CompoundTag tag, String key, float fallback) {
        if (!tag.contains(key, Tag.TAG_ANY_NUMERIC)) {
            return fallback;
        }
        float value = tag.getFloat(key);
        return Float.isFinite(value) ? value : fallback;
    }

    static boolean bool(CompoundTag tag, String key, boolean fallback) {
        return tag.contains(key, Tag.TAG_ANY_NUMERIC) ? tag.getBoolean(key) : fallback;
    }

    static <E extends Enum<E>> E enumOf(Class<E> type, String name, E fallback) {
        if (name == null || name.isEmpty()) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, name.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            return fallback;
        }
    }
}
