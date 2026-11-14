package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.entitystudio.core.physics.PhysicalAnimationSettings;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRefType;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourcePhysics;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigSetter;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;

/**
 * Pulls a pose source's bodies toward its animation while they simulate — Unreal's
 * {@code UPhysicalAnimationComponent} (doc 56 §20): a ragdoll that still tries to hold its pose, a hit that flings an
 * arm and lets it come back. Which bodies it pulls and how is its own (UE's {@code DriveData}), as settings a script
 * makes or the physics asset's physical animation profiles; the drives are on the pose source's bodies, and put on
 * again each time they are made — beyond Unreal, whose component makes its constraints once and loses them when the
 * mesh's physics is made again. A pull moves only what simulates.
 *
 * <p>Its pose source is the one dragged into its Pose Source row, or a script names (Set Skeletal Mesh Component), else
 * the nearest at or above its object — Unreal has none until a script names one. Stopped, its pulls are let go; started
 * again, they are back.
 */
@ScriptClass(category = "es_physics")
public class PhysicalAnimationComponent extends ESComponent {

    public static final String TYPE = "physical_animation";

    /**
     * The pose source it pulls, dragged in — none is the nearest at or above its object. Unreal has this only from a
     * script (Set Skeletal Mesh Component): its Details cannot point at a sibling component.
     */
    @Configurable(name = "es.physical_animation.pose_source", tips = "es.physical_animation.pose_source.tips")
    @ESComponentRefType(PoseSourceComponent.class)
    private ESComponentRef poseSourceRef = new ESComponentRef();

    /** How strong every pull is, times — Unreal's {@code StrengthMultiplyer}; 0 lets everything go limp. */
    @Configurable(
            name = "es.physical_animation.strength_multiplyer",
            tips = "es.physical_animation.strength_multiplyer.tips")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.05)
    @ScriptProperty(getter = "strengthMultiplyer", readOnly = true)
    private float strengthMultiplyer = 1;

    /** By bone, how its body is pulled — Unreal's {@code DriveData} */
    private final transient Map<String, PhysicalAnimationSettings> driveData = new LinkedHashMap<>();
    /** Named by a script — Unreal's {@code SetSkeletalMeshComponent}; over the one dragged in, while the game runs */
    @Nullable
    private transient PoseSourceComponent named;
    /** The pose source it pulls while it runs, told by it each time its bodies are made */
    @Nullable
    private transient PoseSourceComponent hooked;

    private final transient Runnable onPhysicsCreated = this::pullAll;

    @Override
    public String type() {
        return TYPE;
    }

    public float strengthMultiplyer() {
        return strengthMultiplyer;
    }

    @ConfigSetter(field = "strengthMultiplyer")
    public void setStrengthMultiplyerField(float multiplier) {
        setStrengthMultiplyer(multiplier);
    }

    /** How it pulls a bone's body; null for not at all. */
    @Nullable
    public PhysicalAnimationSettings physicalAnimation(String bone) {
        return driveData.get(bone);
    }

    public ESComponentRef poseSourceRef() {
        return poseSourceRef;
    }

    /** The pose source it pulls from now on, dragged in — none for the nearest at or above; its pulls go with it. */
    @ConfigSetter(field = "poseSourceRef")
    public void setPoseSourceRef(@Nullable ESComponentRef ref) {
        letGo();
        poseSourceRef = ref == null ? new ESComponentRef() : ref;
        hook(isActive() ? poseSource() : null);
        pullAll();
    }

    /**
     * The pose source it pulls: the one a script named, else the one dragged in — nothing when that is gone, rather
     * than another — else the nearest at or above its object.
     */
    @Nullable
    public PoseSourceComponent poseSource() {
        if (named != null && named.owner() != null) {
            return named;
        }
        ESObject object = owner();
        if (object == null) {
            return null;
        }
        if (poseSourceRef.isSet()) {
            return poseSourceRef.resolve(object.root()) instanceof PoseSourceComponent source ? source : null;
        }
        return object.getComponentInParent(PoseSourceComponent.class);
    }

    @Override
    public void onEnable() {
        hook(poseSource());
        pullAll();
    }

    @Override
    public void onDisable() {
        letGo();
        hook(null);
    }

    private void hook(@Nullable PoseSourceComponent source) {
        if (hooked == source) {
            return;
        }
        if (hooked != null) {
            hooked.physics().unregisterOnPhysicsCreated(onPhysicsCreated);
        }
        hooked = source;
        if (source != null) {
            source.physics().registerOnPhysicsCreated(onPhysicsCreated);
        }
    }

    /**
     * The bodies it pulls, of the pose source it pulls — asked again each time, so that one added after this one
     * started, or one put in place of the one it was pulling (removed, another nearer), takes its pulls over — or
     * nothing for a switched-off source, whose bodies are gone and are not to be made again for it.
     */
    @Nullable
    private PoseSourcePhysics physics() {
        PoseSourceComponent now = isActive() ? poseSource() : null;
        if (now != hooked) {
            letGo();
            hook(now);
            pullAllOn(live(now));
        }
        return live(hooked);
    }

    @Nullable
    private static PoseSourcePhysics live(@Nullable PoseSourceComponent source) {
        return source == null || !source.isActive() ? null : source.physicsInLevel();
    }

    /** Every pull of its own on the bodies as they are now: as it starts, its strength changed, the bodies made again. */
    private void pullAll() {
        pullAllOn(physics());
    }

    private void pullAllOn(@Nullable PoseSourcePhysics physics) {
        if (physics != null) {
            driveData.forEach((bone, data) -> physics.setPhysicalAnimation(this, bone, data, strengthMultiplyer));
        }
    }

    private void letGo() {
        if (hooked != null) {
            hooked.physics().releasePhysicalAnimation(this);
        }
    }

    /** A bone's body pulled as {@code data} says, or let go: kept, and put on the bodies there are. */
    private void drive(PoseSourcePhysics physics, String bone, @Nullable PhysicalAnimationSettings data) {
        if (PoseSourcePhysics.pulls(data)) {
            driveData.put(bone, data.copy());
        } else {
            driveData.remove(bone);
        }
        physics.setPhysicalAnimation(this, bone, data, strengthMultiplyer);
    }

    // ---- Unreal's functions -----------------------------------------------------------------------------------------

    /**
     * The pose source whose bodies it pulls from now on, what it pulled let go — Unreal's {@code SetSkeletalMeshComponent};
     * none goes back to the nearest at or above this one's object. As in Unreal, the settings applied so far are
     * forgotten too: apply them again afterwards.
     *
     * @param inSkeletalMeshComponent the pose source
     */
    @ScriptCallable
    public void setSkeletalMeshComponent(@Nullable PoseSourceComponent inSkeletalMeshComponent) {
        // UE's SetSkeletalMeshComponent empties its drive data and lets the old mesh go
        letGo();
        driveData.clear();
        named = inSkeletalMeshComponent;
        hook(isActive() ? poseSource() : null);
    }

    /**
     * Pulls one bone's body toward the animation as the settings say — or lets it go with settings that pull nothing.
     * Unreal's {@code ApplyPhysicalAnimationSettings}.
     *
     * @param bodyName              the bone
     * @param physicalAnimationData how it is pulled
     */
    @ScriptCallable
    public void applyPhysicalAnimationSettings(
            String bodyName, @Nullable PhysicalAnimationSettings physicalAnimationData) {
        PoseSourcePhysics physics = physics();
        PhysicsAsset asset = physics == null ? null : physics.physicsAsset();
        // UE keeps settings only for a body its asset has (UpdatePhysicalAnimationSettings)
        if (asset != null && bodyName != null && asset.bodies.stream().anyMatch(body -> body.bone.equals(bodyName))) {
            drive(physics, bodyName, physicalAnimationData);
        }
    }

    /**
     * Pulls every body at and under a bone toward the animation as the settings say — Unreal's
     * {@code ApplyPhysicalAnimationSettingsBelow}.
     *
     * @param bodyName              the bone they hang from; none, with Include Self, is every body
     * @param physicalAnimationData how they are pulled
     * @param includeSelf           the bone's own body too
     */
    @ScriptCallable
    public void applyPhysicalAnimationSettingsBelow(
            String bodyName,
            @Nullable PhysicalAnimationSettings physicalAnimationData,
            @ScriptPin(defaultValue = "true") boolean includeSelf) {
        PoseSourcePhysics physics = physics();
        if (physics != null) {
            physics.forEachBoneBelow(
                    blankIsNone(bodyName), includeSelf, bone -> drive(physics, bone, physicalAnimationData));
        }
    }

    /**
     * Pulls every body at and under a bone toward the animation as one of the physics asset's physical animation profiles
     * has it — Unreal's {@code ApplyPhysicalAnimationProfileBelow}.
     *
     * @param bodyName      the bone they hang from; none, with Include Self, is every body
     * @param profileName   the profile
     * @param includeSelf   the bone's own body too
     * @param clearNotFound let go of the bodies the profile leaves out, rather than leave them as they are
     */
    @ScriptCallable
    public void applyPhysicalAnimationProfileBelow(
            String bodyName,
            @ScriptPin(name = "Profile Name") String profileName,
            @ScriptPin(defaultValue = "true") boolean includeSelf,
            boolean clearNotFound) {
        PoseSourcePhysics physics = physics();
        if (physics == null) {
            return;
        }
        String profile = blankIsNone(profileName);
        physics.forEachBoneBelow(blankIsNone(bodyName), includeSelf, bone -> {
            PhysicalAnimationSettings data = profile == null ? null : physics.physicalAnimationProfile(bone, profile);
            if (data != null || clearNotFound) {
                drive(physics, bone, data);
            }
        });
    }

    /**
     * How strong every pull is, times — 0 lets everything go limp, 1 is as the settings say. Unreal's
     * {@code SetStrengthMultiplyer}.
     *
     * @param inStrengthMultiplyer times; not below 0
     */
    @ScriptCallable
    public void setStrengthMultiplyer(float inStrengthMultiplyer) {
        strengthMultiplyer = Math.max(0, inStrengthMultiplyer);
        pullAll();
    }

    /**
     * Where a body is pulled to, in the world — what Get Body Target Transform hands over.
     *
     * @param location where, in the world
     * @param rotation how it is turned, in the world
     */
    @ScriptStruct
    public record BodyTarget(@ScriptProperty Vector3d location, @ScriptProperty Quaternionf rotation) {}

    /**
     * Where a bone's body is pulled to, in the world — where the animation has the bone — or, for a body it does not pull,
     * where its bone is drawn; the origin for none. Unreal's {@code GetBodyTargetTransform}.
     *
     * @param bodyName the bone
     */
    @ScriptCallable
    @ScriptPin(split = true)
    public BodyTarget getBodyTargetTransform(String bodyName) {
        // the source its pulls go to, as it is now
        physics();
        PoseSourceComponent source = hooked != null ? hooked : poseSource();
        Matrix4d place = new Matrix4d();
        if (source == null || bodyName == null || !source.physics().bodyTargetTransform(this, bodyName, place)) {
            return new BodyTarget(new Vector3d(), new Quaternionf());
        }
        return new BodyTarget(
                place.getTranslation(new Vector3d()), new Matrix4f(place).getUnnormalizedRotation(new Quaternionf()));
    }

    @Nullable
    private static String blankIsNone(@Nullable String name) {
        return name == null || name.isBlank() ? null : name;
    }
}
