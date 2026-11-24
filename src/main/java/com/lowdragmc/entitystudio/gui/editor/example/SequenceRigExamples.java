package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writePrefab;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SequenceResource;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigComponent;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigLayer;
import com.lowdragmc.entitystudio.runtime.controlrig.RigMapping;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.sequence.PlaySequenceTask;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayback;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceTrack.WhenFinished;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.entitystudio.runtime.sequence.track.ComponentPath;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * Two cutscenes keyed with Control Rig tracks (doc 70 §13.13), each played on its own body over and over by the body's
 * script, so that spawning it is all there is to seeing it:
 *
 * <ul>
 *   <li><b>The arm</b> ({@link #installArm}): {@link RigArmExample}'s arm, its Control Rig component's rig keyed by the
 *       sequence: how far it reaches, and where the target it reaches for is; the gold block follows the rig's target.
 *   <li><b>The wave</b> ({@link #installWave}): the mc_man character standing in its idle, a rig made from its
 *       skeleton laid over it: the right arm raised and waved (the keys replacing the animation, weighed in and out),
 *       the head nodding along (the keys added to the animation).
 * </ul>
 *
 * <p>Each sequence's stand-in is its body without the script: one with it, spawned for the editor's preview, would play
 * the sequence on itself beside the preview, and go on moving while the preview is held.
 */
public final class SequenceRigExamples {

    private SequenceRigExamples() {}

    public record Built(
            ResourceLocation prefabRef, ResourceLocation standInRef, String sequenceRef, String scriptRef) {}

    public static final String ROLE = "body";

    public static final String STAND_IN = "Body";

    // ------------------------------------------------------------------------------------------- the arm

    public static final float ARM_LENGTH = 8f;

    /**
     * The arm (no script of its own moving the target), the sequence keying its rig, and the script playing it: the
     * gold block put where the rig's target is ({@code Output}), so it shows where the sequence keys it.
     */
    public static Built installArm(String name) {
        RigArmExample.register();
        ESObject root = RigArmExample.arm(name, RigMapping.Direction.OUTPUT);
        ResourceLocation standInRef = writePrefab(name + STAND_IN, root);
        String sequenceRef = writeAsset(SequenceResource.INSTANCE, name, armSequence(standInRef.toString()));
        String scriptRef = writeAsset(ScriptResource.INSTANCE, name + "Script", playsOnItself(sequenceRef));
        ScriptComponent script = new ScriptComponent();
        script.setScriptRef(scriptRef);
        root.addComponent(script);
        return new Built(writePrefab(name, root), standInRef, sequenceRef, scriptRef);
    }

    /**
     * The arm's Control Rig component keyed: Reach out and back, and the target flown round the arm, eased through its
     * keys; the controls are given back as they were when it is over.
     */
    public static Sequence armSequence(String standIn) {
        return Sequence.builder()
                .duration(ARM_LENGTH)
                .role(
                        ROLE,
                        standIn,
                        body -> body.controlRig(rig -> {
                            rig.component(ComponentPath.of(ControlRigComponent.TYPE))
                                    .whenFinished(WhenFinished.RESTORE);
                            float[][] reach = {
                                {0f, 0.1f},
                                {1.5f, 1f},
                                {3.5f, 1f},
                                {4.2f, 0.3f},
                                {5.5f, 1f},
                                {7.2f, 1f},
                                {ARM_LENGTH, 0.1f}
                            };
                            for (float[] key : reach) {
                                rig.key(RigArmExample.REACH, RigControlType.FLOAT, 0, key[0], key[1]);
                            }
                            float[][] target = {
                                {0f, 1.6f, 1.2f, 0f},
                                {2f, 0.2f, 2.4f, 1.7f},
                                {4f, -1.8f, 0.9f, 0.3f},
                                {6f, -0.2f, 1.8f, -1.8f},
                                {ARM_LENGTH, 1.6f, 1.2f, 0f}
                            };
                            for (float[] key : target) {
                                for (int axis = 0; axis < 3; axis++) {
                                    rig.key(RigArmExample.TARGET, RigControlType.POSITION, axis, key[0], key[axis + 1]);
                                }
                            }
                            rig.smooth();
                        }))
                .build();
    }

    // ------------------------------------------------------------------------------------------- the wave

    public static final float WAVE_LENGTH = 5f;

    public static final String ARM = "Arm_R";

    public static final String SHOULDER = "Shoulder_R";
    public static final String HEAD = "Head";

    /**
     * The mc_man character (as {@code /es example} builds it), with a script playing the wave on it; the wave's keys
     * worked out from the character's skeleton.
     *
     * @throws IllegalStateException without the mc_man source imported
     */
    public static Built installWave(String name) {
        Skeleton skeleton = skeletonOf(FirstPersonExample.SOURCE);
        String sequenceRef = writeAsset(SequenceResource.INSTANCE, name, waveSequence(idOf(name + STAND_IN), skeleton));
        String scriptRef = writeAsset(ScriptResource.INSTANCE, name + "Script", playsOnItself(sequenceRef));
        ResourceLocation[] standInRef = new ResourceLocation[1];
        try {
            CharacterExample.Installed built = CharacterExample.install(
                    FirstPersonExample.SOURCE,
                    ClipSet.MC_MAN,
                    name,
                    true,
                    root -> {
                        standInRef[0] = writePrefab(name + STAND_IN, root);
                        ScriptComponent script = new ScriptComponent();
                        script.setScriptRef(scriptRef);
                        root.addComponent(script);
                    },
                    null,
                    false);
            return new Built(built.prefabRef(), standInRef[0], sequenceRef, scriptRef);
        } catch (RuntimeException e) {
            // no character to play them on: nothing of the wave is left behind
            remove(SequenceResource.INSTANCE, name);
            remove(ScriptResource.INSTANCE, name + "Script");
            if (standInRef[0] != null) {
                PrefabLoader.fileFor(standInRef[0]).delete();
            }
            throw e;
        }
    }

    private static <T> void remove(Resource<T> resource, String name) {
        IResourceProvider<T> provider = ResourceFolders.library(resource);
        IResourcePath path = provider == null ? null : provider.createSubPath(name);
        if (path != null && provider.hasResource(path)) {
            provider.removeResource(path);
        }
    }

    private static Skeleton skeletonOf(String source) {
        String ref = PrefabBuilder.skeletonRefOf(CharacterExample.findSource(source));
        Skeleton skeleton = ref == null ? null : ESAssets.installed(true).get(ESAssetKinds.SKELETON, ref);
        if (skeleton == null || skeleton.indexOf(ARM) < 0 || skeleton.indexOf(HEAD) < 0) {
            throw new IllegalStateException("the " + source + " source has no skeleton with " + ARM + " and " + HEAD);
        }
        return skeleton;
    }

    /**
     * Two rigs made from the skeleton over the body's idle: one with the right arm's turn keyed, replacing the
     * animation's and weighed in and out, the arm raised to the side and swung over the head; one adding a nod to the
     * head's. The arm's turns are said about the body's own forward axis and worked out into the arm's own, from where
     * its shoulder is in the skeleton's rest pose.
     */
    public static Sequence waveSequence(String standIn, Skeleton skeleton) {
        float[][] raised = {
            {0f, 150f},
            {1f, 172f},
            {1.5f, 128f},
            {2f, 172f},
            {2.5f, 128f},
            {3f, 172f},
            {3.5f, 128f},
            {4.2f, 150f},
            {WAVE_LENGTH, 150f}
        };
        return Sequence.builder()
                .duration(WAVE_LENGTH)
                .role(ROLE, standIn, body -> body.controlRig(arm -> {
                            arm.fk()
                                    .blend(ControlRigLayer.Blend.OVERRIDE)
                                    .weight(0f, 0f)
                                    .weight(0.6f, 1f)
                                    .weight(4.3f, 1f)
                                    .weight(WAVE_LENGTH, 0f);
                            Vector3f previous = null;
                            for (float[] key : raised) {
                                Vector3f angles = armTurned(skeleton, key[1], previous);
                                for (int axis = 0; axis < 3; axis++) {
                                    arm.key(ARM, RigControlType.EULER_TRANSFORM, 3 + axis, key[0], angles.get(axis));
                                }
                                previous = angles;
                            }
                            arm.smooth();
                        })
                        .controlRig(head -> {
                            head.fk().blend(ControlRigLayer.Blend.ADDITIVE).order(1);
                            float[][] nod = {{0f, 0f}, {0.8f, -12f}, {1.6f, 4f}, {2.4f, -12f}, {3.2f, 4f}, {4f, 0f}};
                            for (float[] key : nod) {
                                head.key(HEAD, RigControlType.EULER_TRANSFORM, 3, key[0], key[1]);
                            }
                            head.smooth();
                        }))
                .build();
    }

    /**
     * The right arm's own turn, as its control's three angles, with it swung {@code degrees} about the body's forward
     * axis (out to the side and up, the body facing −Z) from where it hangs at rest.
     */
    static Vector3f armTurned(Skeleton skeleton, float degrees, Vector3f previous) {
        LocalPose bind = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(bind);
        int arm = skeleton.indexOf(ARM);
        Quaternionf shoulder = new Quaternionf();
        for (int joint = skeleton.joint(arm).parent();
                joint >= 0;
                joint = skeleton.joint(joint).parent()) {
            shoulder.premul(new Quaternionf(bind.rx(joint), bind.ry(joint), bind.rz(joint), bind.rw(joint)));
        }
        Quaternionf own = new Quaternionf(bind.rx(arm), bind.ry(arm), bind.rz(arm), bind.rw(arm));
        // turned in the body's space, then read back in the shoulder's: P⁻¹ · Δ · P · L
        Quaternionf turned = new Quaternionf(shoulder)
                .conjugate()
                .mul(new Quaternionf().rotationZ((float) Math.toRadians(degrees)))
                .mul(shoulder)
                .mul(own);
        return previous == null
                ? EulerRotationOrder.XYZ.fromQuaternion(turned, new Vector3f())
                : EulerRotationOrder.XYZ.fromQuaternion(turned, previous, new Vector3f());
    }

    // ------------------------------------------------------------------------------------------- shared

    /** The id a prefab written under {@code name} gets: what the sequence's stand-in is, before it is written. */
    private static String idOf(String name) {
        String path = PrefabLoader.nameFrom(name);
        return path == null ? "" : PrefabLoader.defaultId(path).toString();
    }

    /**
     * {@code Begin Play → Create Sequence Playback(sequence) → Bind Sequence Role("body", this body) → Set Sequence
     * Origin → Play Sequence → On Finished → Create Sequence Playback …}: the sequence on its own body, again each time
     * it is over.
     */
    public static CompoundTag playsOnItself(String sequenceRef) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel create = addFunction(model, Sequences.class, "createSequencePlayback", new Vector2f(300, 0));
        setInputConstant(create, "sequence", sequenceRef);
        wire(model, begin, "next", create, "trigger");

        NodeModel self = addFunction(model, ScriptContext.class, "getHostEntity", new Vector2f(300, 300));
        NodeModel bind = addFunction(model, SequencePlayback.class, "bindSequenceRole", new Vector2f(600, 0));
        setInputConstant(bind, "binding", ROLE);
        wire(model, create, "next", bind, "trigger");
        wire(model, create, MemberNodes.RESULT, bind, ScriptTargets.PORT);
        wire(model, self, MemberNodes.RESULT, bind, "entity");

        // its entity pin left unwired: laid out from the script's own body
        NodeModel origin = addFunction(model, SequencePlayback.class, "setSequenceOrigin", new Vector2f(900, 0));
        wire(model, bind, "next", origin, "trigger");
        wire(model, bind, MemberNodes.RESULT, origin, ScriptTargets.PORT);

        NodeModel play = addFunction(model, PlaySequenceTask.class, "playSequence", new Vector2f(1200, 0));
        wire(model, origin, "next", play, "trigger");
        wire(model, origin, MemberNodes.RESULT, play, "playback");
        // over, it begins again
        wire(model, play, "onFinished", create, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }
}
