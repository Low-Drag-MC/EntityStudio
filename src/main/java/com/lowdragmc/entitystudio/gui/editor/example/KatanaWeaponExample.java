package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writePrefab;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.require;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.retarget.IKRetargetBake;
import com.lowdragmc.entitystudio.core.retarget.IKRetargetSolver;
import com.lowdragmc.entitystudio.core.retarget.IKRetargeter;
import com.lowdragmc.entitystudio.core.retarget.IKRig;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.IKRetargeterResource;
import com.lowdragmc.entitystudio.gui.editor.resource.IKRigResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputActionResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputContextResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityGrantComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.ability.tasks.PlayMontageAndWaitTask;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.notify.MontageNotify;
import com.lowdragmc.entitystudio.runtime.player.PlayerAnimLayers;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.AnimLayerOverlayComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AttachmentRule;
import com.lowdragmc.entitystudio.runtime.prefab.DetachmentRule;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PreMount;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * A katana worn beside the built-in player, carried sheathed, drawn and put away with one key and swung with another
 * (doc 76 §10.25). Test material, from hf_man: {@value #FILE} is its katana cut into the blade and the sheath, each in
 * its joint's frame ({@code make_test_katana.py} in dev-assets); {@value #SOURCE}'s draw, sheathe, armed stance and first
 * light attack play on the built-in player through an IK Retargeter, baked once when the example is built.
 *
 * <pre>
 * Katana                  Ability Grant (draw and sheathe on G, attack on R), Input Context, Anim Layer Overlay (off)
 * └─ katana_sheath        attached to the body's hips
 *    └─ Holster           where the blade waits while sheathed
 *       └─ Blade          sheathed: follows the holster; drawn: attached to the body's grip_r
 *          └─ katana_blade
 * </pre>
 *
 * <p>Drawn or sheathed is where the blade is and nothing else: each ability asks the blade before it starts (Unreal's
 * {@code CanActivateAbility} over the equipment's own state), so taking the katana off leaves nothing on the body.
 * The switch happens at the montage's notify, with the hand on the hilt: the blade attached to the hand or let go back
 * to the holster, the overlay, the armed stance in the player's {@code UpperBodyPose}, on or off. The blade and the
 * overlay replicate, so whoever watches sees the same.
 */
public final class KatanaWeaponExample {

    public static final String MOUNT = ComposableWeaponExample.MOUNT;
    public static final String FILE = "es_test_katana.glb";
    public static final String SOURCE = "hf_man.glb";

    public static final String DRAW_KEY = "key.keyboard.g";
    public static final String ATTACK_KEY = "key.keyboard.r";
    public static final GameplayTag DRAW_INPUT = GameplayTag.of("input.esexample.katana_draw");
    public static final GameplayTag ATTACK_INPUT = GameplayTag.of("input.esexample.katana_attack");
    /** Held while a draw, a sheathe or an attack plays, so that none starts over another. */
    public static final GameplayTag BUSY = GameplayTag.of("state.esexample.katana_busy");

    private static final String NS = "esexample:";
    public static final String DRAW_ABILITY = NS + "katana_draw";
    public static final String SHEATHE_ABILITY = NS + "katana_sheathe";
    public static final String ATTACK_ABILITY = NS + "katana_attack";

    public static final String SHEATH = "katana_sheath";
    public static final String BLADE_MESH = "katana_blade";
    public static final String HOLSTER = "Holster";
    public static final String BLADE = "Blade";
    /** The body's object the drawn blade is attached to. */
    public static final String HAND = "grip_r";
    /** The body's object the sheath is attached to. */
    public static final String HIPS = "hips";

    public static final String GRIP_NOTIFY = "Grip";
    public static final String SHEATH_NOTIFY = "Sheath";
    /** Into the draw, seconds: the hand is on the hilt and the blade still in the sheath (hf_man's frames 21–22). */
    public static final float GRIP_TIME = 0.72f;
    /** Into the sheathe, seconds: the blade is home (hf_man's frame 21). */
    public static final float SHEATH_TIME = 0.7f;

    /**
     * Tool_R in Tool_L's frame in the draw before the hand takes the blade, that is the blade in the sheath, in the
     * file's units: what {@code make_test_katana.py} prints.
     */
    private static final Vector3f IN_SHEATH_AT = new Vector3f(0.01938f, 0.08193f, -0.44607f);

    private static final Quaternionf IN_SHEATH_TURN = new Quaternionf(0.000954f, -0.990357f, -0.138536f, 0.000788f);

    /** hf_man's bones and the built-in player's each chain is between, parent first: a chain is laid over its parent. */
    private record Chain(String name, String hfStart, String hfEnd, String playerStart, String playerEnd) {}

    // one hf_man bone a chain, onto the player's bone or bones in the same place, so each elbow and knee bends whole;
    // the pelvis is the retarget root, Root onto hips
    private static final List<Chain> CHAINS = List.of(
            new Chain("Spine", "Torso", "Torso", "spine", "spine"),
            new Chain("Chest", "Chest", "Chest", "chest", "chest"),
            new Chain("Head", "Head", "Head", "neck", "head"),
            new Chain("LeftClavicle", "Shoulder_L", "Shoulder_L", "shoulder_l", "shoulder_l"),
            new Chain("LeftUpperArm", "Arm_L", "Arm_L", "upper_arm_l", "upper_arm_l"),
            new Chain("LeftForearm", "Hand_L", "Hand_L", "lower_arm_l", "hand_l"),
            new Chain("RightClavicle", "Shoulder_R", "Shoulder_R", "shoulder_r", "shoulder_r"),
            new Chain("RightUpperArm", "Arm_R", "Arm_R", "upper_arm_r", "upper_arm_r"),
            new Chain("RightForearm", "Hand_R", "Hand_R", "lower_arm_r", "hand_r"),
            // the blade's own turn in the hand: grip_r turns as Tool_R does, and the blade is fixed to grip_r
            new Chain("RightTool", "Tool_R", "Tool_R", HAND, HAND),
            new Chain("LeftThigh", "Thigh_L", "Thigh_L", "upper_leg_l", "upper_leg_l"),
            new Chain("LeftShin", "Leg_L", "Leg_L", "lower_leg_l", "foot_l"),
            new Chain("RightThigh", "Thigh_R", "Thigh_R", "upper_leg_r", "upper_leg_r"),
            new Chain("RightShin", "Leg_R", "Leg_R", "lower_leg_r", "foot_r"));

    /**
     * @param retargeter the IK Retargeter the clips were baked through, to open in the editor
     * @param stance     the overlay: the armed stance in the player's {@code UpperBodyPose}
     */
    public record Built(
            ResourceLocation prefab,
            String draw,
            String sheathe,
            String attack,
            String stance,
            String keys,
            String retargeter) {}

    private KatanaWeaponExample() {}

    /** @param name the prefab's name; every asset is named after it */
    public static Built install(String name) {
        SnowSwordExample.Registered hf = facingForward(BladeWeaponExample.source(SOURCE));
        SnowSwordExample.Registered katana = facingForward(BladeWeaponExample.source(FILE));
        String hfSkeletonRef = PrefabBuilder.skeletonRefOf(hf.model());
        Skeleton hfSkeleton = AssetLookup.findByRef(SkeletonResource.INSTANCE, hfSkeletonRef);
        if (hfSkeleton == null || hfSkeleton.jointCount() == 0) {
            throw new IllegalStateException("no skeleton " + hfSkeletonRef + " for " + SOURCE);
        }
        Skeleton player = PlayerModelAssets.INSTANCE.skeleton();

        IKRig hfRig = rig(hfSkeletonRef, true);
        IKRig playerRig = rig(PlayerModelAssets.SKELETON, false);
        String hfRigRef = writeAsset(IKRigResource.INSTANCE, name + "HfMan", hfRig);
        String playerRigRef = writeAsset(IKRigResource.INSTANCE, name + "Player", playerRig);
        List<IKRetargeter.ChainMapping> mappings = new ArrayList<>();
        for (Chain chain : CHAINS) {
            mappings.add(new IKRetargeter.ChainMapping(chain.name(), chain.name()));
        }
        IKRetargeter retargeter = new IKRetargeter(hfRigRef, playerRigRef, mappings, Map.of(), 0f, 1f);
        String retargeterRef = writeAsset(IKRetargeterResource.INSTANCE, name, retargeter);
        IKRetargetSolver solver = IKRetargetSolver.compile(retargeter, hfRig, hfSkeleton, playerRig, player);

        SourceClips clips = new SourceClips(hf.model().uuid());
        SwordSet set = SwordSet.HF_MAN;
        Clip armedIdle = clip(clips.require(set.armedIdle(), "the armed stance"));
        String stanceClip = bake(name + "Stance", armedIdle, solver);
        String drawClip = bake(name + "Draw", clip(clips.require(set.draw(), "the draw")), solver);
        String sheatheClip = bake(name + "Sheathe", clip(clips.require(set.sheathe(), "the sheathe")), solver);
        String attackClip =
                bake(name + "Attack", clip(clips.require(set.lightCombo().get(0), "the attack")), solver);

        String draw = writeAsset(
                MontageResource.INSTANCE, name + "Draw", montage(name + "Draw", drawClip, GRIP_NOTIFY, GRIP_TIME));
        String sheathe = writeAsset(
                MontageResource.INSTANCE,
                name + "Sheathe",
                montage(name + "Sheathe", sheatheClip, SHEATH_NOTIFY, SHEATH_TIME));
        String attack =
                writeAsset(MontageResource.INSTANCE, name + "Attack", montage(name + "Attack", attackClip, null, 0f));
        register(draw, sheathe, attack);
        String stance = writeAsset(
                AnimationBlueprintResource.INSTANCE,
                name + "Stance",
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(stance(stanceClip)));

        String drawAction = writeAsset(InputActionResource.INSTANCE, name + "Draw", button(DRAW_INPUT));
        String attackAction = writeAsset(InputActionResource.INSTANCE, name + "Attack", button(ATTACK_INPUT));
        InputContextDef context = new InputContextDef();
        context.bind(new InputBinding(KeySpec.raw(DRAW_KEY), new InputMappingDef(drawAction)));
        context.bind(new InputBinding(KeySpec.raw(ATTACK_KEY), new InputMappingDef(attackAction)));
        String keys = writeAsset(InputContextResource.INSTANCE, name + "Keys", context);

        ESObject root = new ESObject(name);
        build(root, katana, fit(hfSkeleton, armedIdle, player));
        AnimLayerOverlayComponent overlay = root.addComponent(new AnimLayerOverlayComponent());
        overlay.setBlueprintRef(stance);
        overlay.setReplicated(true);
        overlay.setEnabled(false);
        root.addComponent(new AbilityGrantComponent())
                .setAbilityEntries(List.of(
                        new AbilitySetDef.Entry(DRAW_ABILITY, DRAW_INPUT),
                        new AbilitySetDef.Entry(SHEATHE_ABILITY, DRAW_INPUT),
                        new AbilitySetDef.Entry(ATTACK_ABILITY, ATTACK_INPUT)));
        InputContextComponent controls = new InputContextComponent();
        controls.setContextRef(keys);
        root.addComponent(controls);
        root.setPreMounts(List.of(new PreMount(ESMount.BODY, PlayerPrefab.ID_STRING, ESMountFlags.SKIN)));
        root.setPreMountedAs(MOUNT);
        return new Built(writePrefab(name, root), draw, sheathe, attack, stance, keys, retargeterRef);
    }

    /**
     * The three abilities, each playing the montage it is given the reference of. Drawing and putting away answer to
     * the same key: whichever the blade's place allows starts, and holds {@link #BUSY} so the other does not.
     */
    public static void register(String draw, String sheathe, String attack) {
        AbilitySettings settings = new AbilitySettings(
                null,
                new GameplayTagRequirements(new GameplayTagContainer(), GameplayTagContainer.of(BUSY), null),
                GameplayTagContainer.of(BUSY),
                null,
                null,
                "",
                "",
                null,
                null);
        GameplayAbilities.register(DRAW_ABILITY, settings, () -> new Plays(draw, false, GRIP_NOTIFY));
        GameplayAbilities.register(SHEATHE_ABILITY, settings, () -> new Plays(sheathe, true, SHEATH_NOTIFY));
        GameplayAbilities.register(ATTACK_ABILITY, settings, () -> new Plays(attack, true, null));
    }

    /**
     * One montage on the body. Starts only while the blade is drawn ({@code whileDrawn}) or sheathed; at
     * {@code switchAt}, the blade goes to the other place.
     */
    private record Plays(String montage, boolean whileDrawn, @Nullable String switchAt) implements GameplayAbility {

        @Override
        public boolean canActivateAbility(AbilityActivation source, GameplayTagContainer relevantTags) {
            ESObject blade = blade(source);
            return blade != null && isDrawn(blade) == whileDrawn;
        }

        @Override
        public void onActivate(AbilityActivation run) {
            PlayMontageAndWaitTask task = PlayMontageAndWaitTask.playMontageAndWait(
                    run,
                    "",
                    montage,
                    1f,
                    "",
                    true,
                    0f,
                    false,
                    run.system().owner(),
                    true,
                    0,
                    MoveMixMode.OVERRIDE_ALL,
                    RootMotionTurn.MOVER_SETTING);
            if (switchAt != null) {
                task.onNotifyBegin.add(event -> {
                    if (switchAt.equals(event.notifyName())) {
                        setDrawn(run, !whileDrawn);
                    }
                });
            }
            task.onBlendOut.add(event -> run.end(false));
            task.onInterrupted.add(event -> run.end(true));
            task.onCancelled.add(event -> run.end(true));
            run.beginTask(task);
        }
    }

    /** The blade in the hand, or back in the sheath; the armed stance with it. */
    static void setDrawn(AbilityActivation run, boolean drawn) {
        ESObject weapon = weapon(run);
        ESObject blade = weapon == null ? null : bladeOf(weapon);
        if (blade == null) {
            return;
        }
        if (drawn) {
            blade.attachTo(
                    ESMount.BODY,
                    HAND,
                    AttachmentRule.SNAP_TO_TARGET,
                    AttachmentRule.SNAP_TO_TARGET,
                    AttachmentRule.SNAP_TO_TARGET);
        } else {
            // the snap left it at the hand's own frame, which is the holster's too
            blade.detach(DetachmentRule.KEEP_RELATIVE, DetachmentRule.KEEP_RELATIVE, DetachmentRule.KEEP_RELATIVE);
        }
        AnimLayerOverlayComponent overlay = weapon.getComponent(AnimLayerOverlayComponent.class);
        if (overlay != null) {
            overlay.setEnabled(drawn);
        }
    }

    public static boolean isDrawn(ESObject blade) {
        return !blade.attachedMount().isEmpty();
    }

    /** The katana the ability was given by: its grant's object. */
    @Nullable
    private static ESObject weapon(AbilityActivation run) {
        return run.getCurrentSourceObject() instanceof ESComponent grant ? grant.owner() : null;
    }

    @Nullable
    private static ESObject blade(AbilityActivation run) {
        ESObject weapon = weapon(run);
        return weapon == null ? null : bladeOf(weapon);
    }

    @Nullable
    public static ESObject bladeOf(ESObject weapon) {
        Map<String, ESObject> byName = new HashMap<>();
        ESObject.collectByName(weapon, byName);
        return byName.get(BLADE);
    }

    // ---- the prefab ----

    /** Where the sheath sits on the player's hips, and how the blade turns in the player's hand. */
    private record Fit(Vector3f sheathAt, Quaternionf sheathTurn, Quaternionf bladeInHand) {}

    /**
     * From the two skeletons. The blade turns in the hand as Tool_R does, and grip_r is turned by Tool_R's chain, so
     * the blade's frame on grip_r is Tool_R's bind frame seen from grip_r's. The sheath is where hf_man wears it in the
     * armed stance, in its pelvis's frame, carried over to the player's hips and scaled by the two hips' heights.
     */
    private static Fit fit(Skeleton hf, Clip armedIdle, Skeleton player) {
        ModelPose hfBind = bind(hf);
        ModelPose playerBind = bind(player);
        Quaternionf bladeInHand = turn(playerBind, player, HAND).conjugate().mul(turn(hfBind, hf, "Tool_R"));

        ModelPose standing = sampled(hf, armedIdle, 0f);
        Quaternionf pelvis = turn(standing, hf, "Root");
        Vector3f sheathAt = at(standing, hf, "Tool_L").sub(at(standing, hf, "Root"));
        new Quaternionf(pelvis).conjugate().transform(sheathAt);
        Quaternionf sheathTurn = new Quaternionf(pelvis).conjugate().mul(turn(standing, hf, "Tool_L"));
        Quaternionf toHips = turn(playerBind, player, HIPS).conjugate().mul(turn(hfBind, hf, "Root"));
        sheathAt.mul(at(playerBind, player, HIPS).y / at(hfBind, hf, "Root").y);
        toHips.transform(sheathAt);
        return new Fit(sheathAt, toHips.mul(sheathTurn), bladeInHand);
    }

    /** The katana's two meshes, re-hung as the class note draws them. */
    private static void build(ESObject root, SnowSwordExample.Registered katana, Fit fit) {
        ESObject imported = PrefabBuilder.instantiate(root, katana.model());
        if (imported == null) {
            throw new IllegalStateException(FILE + " has no mesh in its cache: re-import it and try again");
        }
        ESObject sheath = child(imported, SHEATH);
        ESObject bladeMesh = child(imported, BLADE_MESH);
        imported.setParent(null, false);

        sheath.setParent(root, false);
        sheath.transform().localPosition(fit.sheathAt());
        sheath.transform().localRotation(fit.sheathTurn());
        sheath.setAttachment(ESMount.BODY, HIPS);

        ESObject holster = new ESObject(HOLSTER);
        holster.setParent(sheath, false);
        holster.transform().localPosition(IN_SHEATH_AT);
        holster.transform()
                .localRotation(new Quaternionf(IN_SHEATH_TURN).mul(new Quaternionf(fit.bladeInHand()).conjugate()));

        ESObject blade = new ESObject(BLADE);
        blade.setParent(holster, false);
        blade.setReplicated(true);

        bladeMesh.setParent(blade, false);
        bladeMesh.transform().localRotation(fit.bladeInHand());
    }

    /** The import's object for the mesh called {@code name}: the cache may have added a suffix. */
    private static ESObject child(ESObject imported, String name) {
        for (ESObject child : imported.childObjects()) {
            if (child.name().startsWith(name)) {
                return child;
            }
        }
        throw new IllegalStateException(FILE + " has no mesh " + name + ": is it the file make_test_katana.py writes?");
    }

    /** Both exports face −Z as Minecraft's models do; the import must not turn them round. */
    private static SnowSwordExample.Registered facingForward(SnowSwordExample.Registered source) {
        var fixed = CharacterExample.authoredFacingForward(source.model());
        return fixed == source.model() ? source : new SnowSwordExample.Registered(source.ref(), fixed);
    }

    // ---- the retarget ----

    private static IKRig rig(String skeletonRef, boolean hf) {
        List<IKRig.Chain> chains = new ArrayList<>();
        for (Chain chain : CHAINS) {
            chains.add(
                    hf
                            ? new IKRig.Chain(chain.name(), chain.hfStart(), chain.hfEnd())
                            : new IKRig.Chain(chain.name(), chain.playerStart(), chain.playerEnd()));
        }
        return new IKRig(skeletonRef, hf ? "Root" : HIPS, chains);
    }

    private static Clip clip(String ref) {
        Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, ref);
        if (clip == null) {
            throw new IllegalStateException("no clip " + ref + " in " + SOURCE + "'s import");
        }
        return clip;
    }

    /** The clip retargeted onto the built-in player, written into the library. */
    private static String bake(String name, Clip source, IKRetargetSolver solver) {
        return writeAsset(ClipResource.INSTANCE, name, IKRetargetBake.bake(source, solver, PlayerModelAssets.SKELETON));
    }

    private static ModelPose bind(Skeleton skeleton) {
        LocalPose local = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(local);
        ModelPose model = new ModelPose(skeleton.jointCount());
        model.computeFrom(skeleton, local);
        return model;
    }

    private static ModelPose sampled(Skeleton skeleton, Clip clip, float time) {
        LocalPose local = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(local);
        clip.sampleWithin(time, ClipBinding.bind(clip, skeleton), local, new SampleCursors(clip));
        ModelPose model = new ModelPose(skeleton.jointCount());
        model.computeFrom(skeleton, local);
        return model;
    }

    private static Quaternionf turn(ModelPose pose, Skeleton skeleton, String joint) {
        return pose.matrix(index(skeleton, joint)).getNormalizedRotation(new Quaternionf());
    }

    private static Vector3f at(ModelPose pose, Skeleton skeleton, String joint) {
        return pose.matrix(index(skeleton, joint)).getTranslation(new Vector3f());
    }

    private static int index(Skeleton skeleton, String joint) {
        int index = skeleton.indexOf(joint);
        if (index < 0) {
            throw new IllegalStateException("no joint " + joint + " in the skeleton");
        }
        return index;
    }

    // ---- assets ----

    /** The armed stance from the spine up, standing or walking: the retargeted armed idle, looped. */
    private static AnimationBlueprint stance(String clip) {
        AnimationBlueprint blueprint = new AnimationBlueprint();
        blueprint.setPreviewSubject(PreviewSubject.prefab(PlayerPrefab.ID_STRING));
        blueprint.setTargetSkeleton(PlayerModelAssets.SKELETON);
        blueprint.setPreviewMainBlueprint(PlayerModelAssets.BLUEPRINT);
        blueprint.setLayerInterfaces(List.of(PlayerAnimLayers.INTERFACE_ID));
        CustomGraphModelImpl upper =
                blueprint.layer(PlayerAnimLayers.UPPER_BODY_POSE).graph().graphModel;
        NodeModel player = addNode(upper, SequencePlayerEditorNode.class, new Vector2f(-300f, 0f));
        setOption(player, "clip", clip);
        setOption(player, "loop", SequencePlayerEditorNode.LOOP_FORCED);
        wire(upper, player, "pose", require(upper, OutputPoseEditorNode.class), "result");
        return blueprint;
    }

    /** The clip once on the upper-body slot, the legs walking on under it; a notify where the blade changes place. */
    private static Montage montage(String name, String clip, @Nullable String notify, float notifyTime) {
        NotifyEvent[] notifies = notify == null
                ? new NotifyEvent[0]
                : new NotifyEvent[] {NotifyEvent.instant(0, notifyTime, 0, new MontageNotify(notify))};
        return new Montage(
                name,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        PlayerAnimLayers.SLOT_UPPER_BODY,
                        List.of(new MontageSegment(clip, 0f, 0f, SourceClips.durationOf(clip), 1f, 1)))),
                List.of(new MontageSection(Montage.DEFAULT_SECTION, 0f)),
                new MontageBlend(0.15f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0.25f, AlphaBlendOption.CUBIC, ""),
                -1f,
                true,
                "",
                0,
                notifies);
    }

    private static InputActionDef button(GameplayTag inputTag) {
        return new InputActionDef().valueType(InputValueType.BOOL).inputTags(inputTag);
    }
}
