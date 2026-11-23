package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphExamples.endAbility;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphExamples.numbered;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphExamples.write;
import static com.lowdragmc.entitystudio.gui.editor.example.ComboGraphExamples.writeAbility;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addBlock;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.port;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyTrack;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagTable;
import com.lowdragmc.entitystudio.core.warp.OffsetDirection;
import com.lowdragmc.entitystudio.core.warp.WarpRotationMethod;
import com.lowdragmc.entitystudio.core.warp.WarpRotationType;
import com.lowdragmc.entitystudio.gui.editor.ability.AbilitySetDocument;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilitySetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.InputActionResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputContextResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SequenceResource;
import com.lowdragmc.entitystudio.gui.editor.resource.TagTableResource;
import com.lowdragmc.entitystudio.gui.editor.tags.TagTableDocument;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemLibrary;
import com.lowdragmc.entitystudio.runtime.camera.CameraShake;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.combat.CombatLibrary;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.input.PerspectiveFilter;
import com.lowdragmc.entitystudio.runtime.notify.InputLockWindowNotify;
import com.lowdragmc.entitystudio.runtime.notify.MotionWarpNotify;
import com.lowdragmc.entitystudio.runtime.notify.SteeredBy;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIFacing;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.sequence.PlaySequenceTask;
import com.lowdragmc.entitystudio.runtime.sequence.Sequence;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceBinding;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayback;
import com.lowdragmc.entitystudio.runtime.sequence.Sequences;
import com.lowdragmc.entitystudio.runtime.sequence.track.AnimationTrack;
import com.lowdragmc.entitystudio.runtime.sequence.track.AttachTrack;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.LessEqualNode;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.LessThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.NotEqualsNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.ForEachNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.AndNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.NotNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MultiplyNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntitiesInRadiusNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityInfoBlocks;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityInfoNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.entity.EntityTypeNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.optional.NotNullNode;
import com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.resource.UIResource;
import com.lowdragmc.lowdraglib2.gui.texture.SDFRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.UITemplate;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import dev.vfyjxf.taffy.style.AlignContent;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * The snow sword's execution: the snow-parting blade as {@link SnowSwordExample} builds it, worn, and one more ability
 * — anything living near it at a fifth of its health or less can be finished with one blow.
 *
 * <pre>
 * Prompt      every body the blade strikes wears {@link #PROMPT_PREFAB} (a mount, as the health bar is): a World UI,
 *             "[G] Execute", over its head — shown on a client only while that client's own player can execute it
 * Input       {@link #EXECUTE_KEY}, its own mapping context, presses input id {@link #EXECUTE_INPUT}
 * Ability     the execution: looks for the nearest living thing within {@link #RANGE} at a fifth of its health or
 *             less; none, and it is cancelled. Found: the sequence played on the two, and the ability ends with it
 * Sequence    all of the execution, so the editor's preview shows it whole: the attacker plays the lunge, its two
 *             warp targets at the victim; a camera beside the attacker, riding with it, closing in to the blow; the
 *             victim held where it stands, turned to the blade; a flash, a shake, the hit's sounds, and at the blow
 *             {@link #EXECUTE_EVENT}, whose two body parameters are the sequence's two roles
 * Montage     {@code s1}, the first war art: a lunge whose Motion Warping windows carry the body to a blade's reach
 *             of the target and turn it to face it by the blow
 * Director    {@link #EXECUTE_EVENT}(victim, attacker): Apply Damage — more than anything has — if the two are within
 *             {@link #REACH}. Not fired in the editor's preview: a stand-in is not killed there
 * </pre>
 *
 * <p>The lunge is a montage played the way every move of the blade is: on a player's body the player's own client
 * plays it ahead of the server and the server plays it under the same key (the sequence's animation track claims it),
 * so the mover carries the body as it carries an ability's lunge. A sequence's transform track on a player would fight
 * the player's own movement; an animation does not.
 */
public final class SnowSwordExecution {

    private SnowSwordExecution() {}

    /** The character with its execution: the snow sword's prefab, one ability more. */
    public static final String PREFAB = "snow_sword/snow_sword_execution";

    /** What everything struck wears: the prompt. */
    public static final String PROMPT_PREFAB = "snow_sword/snow_sword_execute_prompt";

    /** A body to practise on: the sequence example's dummy, looks only. */
    public static final String DUMMY_PREFAB = "snow_sword/snow_sword_execution_dummy";

    /** The prompt's mount id on whoever wears it. */
    public static final String PROMPT_MOUNT = "es_execute_prompt";

    public static final String EXECUTE_KEY = "key.keyboard.g";

    public static final int EXECUTE_INPUT = 3;

    /** At or under this share of its health, a body can be executed. */
    public static final float THRESHOLD = 0.2f;

    /** How near, blocks: the lunge carries the body as far as 6.5, and is bent onto a target this far. */
    public static final float RANGE = 6f;

    /** More than anything's health: one blow, whatever it wears. */
    public static final float EXECUTE_DAMAGE = 1000f;

    /** Blocks between the two at the blow within which it lands: the lunge stops a blade's reach short of the victim. */
    static final float REACH = 2.5f;

    public static final String ABILITY_TAG = "ability.snow.execute";

    /** Held while the execution runs: the prompt is taken down meanwhile. */
    public static final String EXECUTING = "state.snow.executing";

    /** The sequence's roles and camera. */
    public static final String ATTACKER = "Attacker";

    public static final String VICTIM = "Victim";
    public static final String CAMERA = "Camera";

    /** What the sequence says at the blow: the director's event, which kills. */
    public static final String EXECUTE_EVENT = "execute";

    /** The lunge: the first war art. */
    static final String LUNGE = "Skill1";

    /** Seconds into the lunge where the blade meets what it was bent onto — its contact ({@link SnowSwordMoves}). */
    public static final float BLOW = SnowSwordMoves.move(LUNGE).landsBy();

    /** The sequence's length: the blow, the fall, the camera handing back. */
    public static final float DURATION = 2.6f;

    static final float BLEND_IN = 0.25f;
    static final float BLEND_OUT = 0.6f;

    /** The warp targets the lunge's windows bend toward: carried short of it, and facing it. */
    public static final String WARP_TARGET = "ExecuteTarget";

    public static final String WARP_FACE = "ExecuteFace";

    /** How far over its wearer's standing height the prompt hangs: above the health bar. */
    static final float PROMPT_CLEARANCE = 1.25f;

    /** The prompt's object under its root, switched on and off by its script. */
    static final String PROMPT_OBJECT = "Prompt";

    /** What its assets' names start with. */
    public static final String PREFIX = SnowSwordExample.PREFIX + "Execution";

    public record Installed(
            SnowSwordExample.Installed sword,
            ResourceLocation prefabRef,
            ResourceLocation promptRef,
            ResourceLocation dummyRef,
            String montageRef,
            String abilityRef,
            String sequenceRef,
            String directorRef) {}

    /** Writes the snow sword, its execution and the prompt; the character is {@link #PREFAB}. */
    public static Installed install() {
        String folder = SnowSwordExample.FOLDER;
        SnowSwordExample.Registered registered = SnowSwordExample.source(SnowSwordExample.SOURCE);
        SourceClips clips = new SourceClips(registered.model().uuid());

        Montage lunge = montage(folder, clips);
        String montageRef = write(MontageResource.INSTANCE, folder, PREFIX, lunge);
        String characterId =
                PrefabLoader.defaultId(PrefabLoader.nameFrom(PREFAB)).toString();
        ResourceLocation dummyRef = CharacterExample.writePrefab(DUMMY_PREFAB, SequenceExample.look("ExecutionDummy"));
        String directorRef = write(ScriptResource.INSTANCE, folder, PREFIX + "Director", director());
        String sequenceRef = write(
                SequenceResource.INSTANCE,
                folder,
                PREFIX,
                sequence(characterId, dummyRef.toString(), directorRef, montageRef, lunge.length()));
        String abilityRef = writeAbility(folder, PREFIX, abilityGraph(sequenceRef), settings());
        String setRef = write(
                AbilitySetResource.INSTANCE,
                folder,
                PREFIX,
                AbilitySetDocument.of(
                        new AbilitySetDef("", List.of(new AbilitySetDef.Entry(abilityRef, EXECUTE_INPUT)))));

        String actionRef = write(
                InputActionResource.INSTANCE, folder, PREFIX, new InputActionDef().valueType(InputValueType.BOOL));
        String contextRef = write(InputContextResource.INSTANCE, folder, PREFIX + "Controls", controls(actionRef));
        String inputRef = write(ScriptResource.INSTANCE, folder, PREFIX + "Input", inputScript(actionRef));

        String uiRef = write(UIResource.INSTANCE, folder, PREFIX + "Prompt", UITemplate.of(promptPanel()));
        String promptScriptRef = write(ScriptResource.INSTANCE, folder, PREFIX + "Prompt", promptScript());
        ResourceLocation promptRef = CharacterExample.writePrefab(PROMPT_PREFAB, prompt(uiRef, promptScriptRef));
        String marksRef = write(ScriptResource.INSTANCE, folder, PREFIX + "Marks", marksScript(promptRef));

        GameplayTagTable tags = new GameplayTagTable(tagTable(), List.of());
        write(TagTableResource.INSTANCE, folder, PREFIX + "Tags", TagTableDocument.of(tags));
        tags.applyTo("example:" + PREFAB);

        SnowSwordExample.Installed sword = SnowSwordExample.install(
                SnowSwordExample.SOURCE,
                SnowSwordExample.PREFIX,
                PREFAB,
                folder,
                null,
                root -> dress(root, setRef, contextRef, inputRef, marksRef));
        AssetLookup.invalidate();
        return new Installed(
                sword, sword.prefabRef(), promptRef, dummyRef, montageRef, abilityRef, sequenceRef, directorRef);
    }

    /** The snow sword's root, given the execution: its ability set, its key's context and script, the prompt's marks. */
    private static void dress(ESObject root, String setRef, String contextRef, String inputRef, String marksRef) {
        AbilitySystemComponent abilities = root.getComponent(AbilitySystemComponent.class);
        if (abilities != null) {
            List<String> sets = new ArrayList<>(abilities.abilitySetRefs());
            sets.add(setRef);
            abilities.setAbilitySetRefs(sets);
        }
        InputContextComponent controls = new InputContextComponent();
        controls.setContextRef(contextRef);
        root.addComponent(controls);
        ScriptComponent input = new ScriptComponent();
        input.setScriptRef(inputRef);
        root.addComponent(input);
        ScriptComponent marks = new ScriptComponent();
        marks.setScriptRef(marksRef);
        root.addComponent(marks);
    }

    static List<GameplayTagTable.Entry> tagTable() {
        return List.of(
                new GameplayTagTable.Entry(ABILITY_TAG, "The execution: G, on something near at a fifth of its health"),
                new GameplayTagTable.Entry(EXECUTING, "The execution is running"));
    }

    // ---- the montage ----

    /**
     * The first war art's lunge, played out to its stance, with two Motion Warping windows up to the blow: one carrying
     * the body to {@link #WARP_TARGET} (stopped short by the target's offset), one turning it to face
     * {@link #WARP_FACE}. Moving, jumping and crouching are held back for the length of the sequence, and the turn
     * is the warp's alone (the sequence plays it Locked); after that, moving walks out of the recovery.
     */
    static Montage montage(String folder, SourceClips clips) {
        SnowSwordMoves.Move lunge = SnowSwordMoves.move(LUNGE);
        String clip = ComboGraphExamples.rooted(
                folder, PREFIX + "Clip", clips.require(lunge.clips().getFirst(), "the execution's lunge"));
        float length = Math.min(lunge.ends().getFirst(), SourceClips.durationOf(clip));
        List<NotifyEvent> notifies = new ArrayList<>();
        notifies.add(NotifyEvent.state(
                0,
                0f,
                Math.min(DURATION, length),
                0,
                new InputLockWindowNotify(
                                List.of(
                                        CharacterIntentBlock.MOVE,
                                        CharacterIntentBlock.JUMP,
                                        CharacterIntentBlock.CROUCH),
                                true)
                        .setSteeredBy(SteeredBy.ANYONE)));
        notifies.add(warpWindow(WARP_TARGET, true, null, BLOW, 1));
        notifies.add(warpWindow(WARP_FACE, false, WarpRotationType.FACING, BLOW, 2));
        return new Montage(
                PREFIX,
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        MontageSlotTrack.DEFAULT_SLOT, List.of(new MontageSegment(clip, 0f, 0f, length, 1f, 1)))),
                List.of(new MontageSection(Montage.DEFAULT_SECTION, 0f)),
                new MontageBlend(lunge.blendIn(), AlphaBlendOption.LINEAR, ""),
                new MontageBlend(SnowSwordExample.MOVE_BLEND_OUT, AlphaBlendOption.CUBIC, ""),
                -1f,
                true,
                "",
                0,
                numbered(notifies),
                new NotifyTrack[] {new NotifyTrack("Lock"), new NotifyTrack("Carry"), new NotifyTrack("Face")});
    }

    /** A window from the start to {@code end}: carrying, turning, or both — the blade's aim windows' settings. */
    private static NotifyEvent warpWindow(
            String target,
            boolean carries,
            @org.jetbrains.annotations.Nullable WarpRotationType turns,
            float end,
            int track) {
        MotionWarpNotify window = new MotionWarpNotify(target);
        window.setWarpTranslation(carries);
        window.setWarpRotation(turns != null);
        if (turns != null) {
            window.setRotationType(turns);
        }
        window.setRotationMethod(WarpRotationMethod.CONSTANT_RATE);
        window.setWarpMaxRotationRate(SnowSwordMoves.AIM_TURN_RATE);
        return NotifyEvent.state(0, 0f, end, track, window);
    }

    // ---- the ability ----

    /**
     * Started by its key, predicted as every move of the blade is; holds {@link #EXECUTING} and the blade's
     * {@link SnowSwordMoves#ACTING}; cuts the moves and the block, and keeps them from starting while it runs.
     */
    static AbilitySettings settings() {
        GameplayTagContainer others = GameplayTagContainer.ofNames(
                List.of(SnowSwordMoves.MOVES_ABILITY, SnowSwordMoves.BLOCK_ABILITY, SnowSwordMoves.BLOCK_HELD_ABILITY));
        return new AbilitySettings(
                GameplayTagContainer.ofNames(List.of(ABILITY_TAG)),
                null,
                GameplayTagContainer.ofNames(List.of(EXECUTING, SnowSwordMoves.ACTING)),
                others,
                others,
                "",
                "",
                null,
                null,
                ComboGraphExamples.net(false));
    }

    /**
     * <pre>
     * On Activate ─► target = none, nearest = range
     *   ─► For Each(Entities In Radius(here, range))
     *        body: Branch(living AND alive AND health ≤ max × threshold AND not me AND distance &lt; nearest
     *                     AND NOT Is Allied(me, it))
     *                 ─► target = it ─► nearest = distance
     *        completed: Branch(Is Valid(target))
     *          no  ─► Cancel Ability
     *          yes ─► Has Authority ─► Create Sequence Playback ─► Lay Out Sequence Between(me, target)
     *                              ─► Protect Sequence Object(attacker) ─► Add Sequence Viewer(me)
     *                              ─► Play Sequence ─► On Finished / On Stopped ─► End Ability
     * </pre>
     *
     * <p>All the execution is the sequence's: the lunge and its warp targets on the victim, the shot, the blow. The
     * ability is the key, the finding and the hold — while it runs nothing else of the blade starts. The client's copy
     * plays nothing; the server ending its copy ends the client's.
     */
    static CompoundTag abilityGraph(String sequenceRef) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        VariableDeclarationModelBase target =
                (VariableDeclarationModelBase) model.createVariable("target", Entity.class, null, VariableKind.LOCAL);
        VariableDeclarationModelBase nearest =
                (VariableDeclarationModelBase) model.createVariable("nearest", Float.class, RANGE, VariableKind.LOCAL);

        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel forget = addNode(model, SetVarNode.class, new Vector2f(240, 0));
        setOption(forget, "varName", target.getName());
        wire(model, activate, "next", forget, "trigger");
        NodeModel reach = addNode(model, SetVarNode.class, new Vector2f(480, 0));
        setOption(reach, "varName", nearest.getName());
        setInputConstant(reach, "value", RANGE);
        wire(model, forget, "next", reach, "trigger");

        NodeModel me = addFunction(model, ScriptContext.class, "getHostEntity", new Vector2f(240, 300));
        NodeModel world = addFunction(model, ScriptContext.class, "getLevel", new Vector2f(240, 400));
        NodeModel mine = addNode(model, EntityInfoNode.class, new Vector2f(480, 300));
        wire(model, me, MemberNodes.RESULT, mine, "target");
        NodeModel here = addBlock(model, mine, EntityInfoBlocks.Position.class);
        NodeModel block = addBlock(model, mine, EntityInfoBlocks.BlockPosition.class);
        NodeModel around = addNode(model, EntitiesInRadiusNode.class, new Vector2f(720, 300));
        wire(model, world, MemberNodes.RESULT, around, "level");
        wire(model, block, "value", around, "center");
        // a block's centre is up to 0.9 off the body: one more so nothing in range is missed; the distance decides
        setInputConstant(around, "radius", (double) RANGE + 1.0);

        NodeModel each = addNode(model, ForEachNode.class, new Vector2f(720, 0));
        wire(model, reach, "next", each, "in");
        wire(model, around, "out", each, "list");

        // the one looked at
        NodeModel it = addNode(model, EntityInfoNode.class, new Vector2f(960, 300));
        wire(model, each, "item", it, "target");
        NodeModel health = addBlock(model, it, EntityInfoBlocks.Health.class);
        NodeModel there = addBlock(model, it, EntityInfoBlocks.Position.class);
        NodeModel alive = addNode(model, GreaterThanNode.class, new Vector2f(1200, 400));
        wire(model, health, "value", alive, "a");
        setInputConstant(alive, "b", 0f);
        NodeModel low = addNode(model, MultiplyNode.class, new Vector2f(1200, 500));
        wire(model, health, "max", low, PortIds.in(1));
        setInputConstant(low, PortIds.in(2), THRESHOLD);
        NodeModel weak = addNode(model, LessEqualNode.class, new Vector2f(1400, 500));
        wire(model, health, "value", weak, "a");
        wire(model, low, "out", weak, "b");
        NodeModel other = addNode(model, NotEqualsNode.class, new Vector2f(1200, 600));
        wire(model, each, "item", other, "a");
        wire(model, me, MemberNodes.RESULT, other, "b");
        NodeModel apart = addNode(model, VectorNodes.Distance.class, new Vector2f(1200, 700));
        wire(model, here, "value", apart, "a");
        wire(model, there, "value", apart, "b");
        NodeModel nearer = addNode(model, LessThanNode.class, new Vector2f(1400, 700));
        wire(model, apart, "out", nearer, "a");
        model.createWire(
                port(nearer, "b", true),
                model.createVariableNode(nearest, new Vector2f(1200, 800), null, null)
                        .getOutputPort());
        // not a friend: the director's blow does not hurt one, as no blow of the blade does
        NodeModel allied = addFunction(model, CombatLibrary.class, "isAllied", new Vector2f(1200, 900));
        wire(model, me, MemberNodes.RESULT, allied, "actor");
        wire(model, each, "item", allied, "other");
        NodeModel foe = addNode(model, NotNode.class, new Vector2f(1400, 900));
        wire(model, allied, MemberNodes.RESULT, foe, "in");
        NodeModel all = addNode(model, AndNode.class, new Vector2f(1600, 400));
        setOption(all, "inputs", 6);
        wire(model, health, "living", all, PortIds.in(1));
        wire(model, alive, "out", all, PortIds.in(2));
        wire(model, weak, "out", all, PortIds.in(3));
        wire(model, other, "out", all, PortIds.in(4));
        wire(model, nearer, "out", all, PortIds.in(5));
        wire(model, foe, "out", all, PortIds.in(6));
        NodeModel take = addNode(model, BranchNode.class, new Vector2f(960, 0));
        wire(model, each, "body", take, "in");
        wire(model, all, "out", take, "cond");
        NodeModel keep = addNode(model, SetVarNode.class, new Vector2f(1200, 0));
        setOption(keep, "varName", target.getName());
        wire(model, each, "item", keep, "value");
        wire(model, take, "trueExec", keep, "trigger");
        NodeModel closer = addNode(model, SetVarNode.class, new Vector2f(1440, 0));
        setOption(closer, "varName", nearest.getName());
        wire(model, apart, "out", closer, "value");
        wire(model, keep, "next", closer, "trigger");

        // found, or not
        var victim = model.createVariableNode(target, new Vector2f(960, -400), null, null);
        NodeModel valid = addNode(model, NotNullNode.class, new Vector2f(1200, -300));
        model.createWire(port(valid, "in", true), victim.getOutputPort());
        NodeModel found = addNode(model, BranchNode.class, new Vector2f(1200, -200));
        wire(model, each, "completed", found, "in");
        wire(model, valid, "out", found, "cond");
        wire(model, found, "falseExec", ComboGraphExamples.cancelAbility(model, new Vector2f(1440, -100)), "trigger");

        // the sequence, the server's
        NodeModel server = addNode(model, EsAbilityGraphNodes.HasAuthority.class, new Vector2f(1700, -300));
        wire(model, found, "trueExec", server, "trigger");
        NodeModel create = addFunction(model, Sequences.class, "createSequencePlayback", new Vector2f(1940, -300));
        setInputConstant(create, "sequence", sequenceRef);
        wire(model, server, "trueExec", create, "trigger");
        NodeModel between =
                addFunction(model, SequencePlayback.class, "layOutSequenceBetween", new Vector2f(2200, -300));
        setInputConstant(between, "attackerRole", ATTACKER);
        setInputConstant(between, "victimRole", VICTIM);
        wire(model, create, "next", between, "trigger");
        wire(model, create, MemberNodes.RESULT, between, ScriptTargets.PORT);
        wire(model, me, MemberNodes.RESULT, between, "attacker");
        model.createWire(
                port(between, "victim", true),
                model.createVariableNode(target, new Vector2f(1940, -160), null, null)
                        .getOutputPort());
        NodeModel guard = addFunction(model, SequencePlayback.class, "protectSequenceObject", new Vector2f(2460, -300));
        setInputConstant(guard, "binding", ATTACKER);
        wire(model, between, "next", guard, "trigger");
        wire(model, between, MemberNodes.RESULT, guard, ScriptTargets.PORT);
        NodeModel viewer = addFunction(model, SequencePlayback.class, "addSequenceViewer", new Vector2f(2720, -300));
        wire(model, guard, "next", viewer, "trigger");
        wire(model, guard, MemberNodes.RESULT, viewer, ScriptTargets.PORT);
        wire(model, me, MemberNodes.RESULT, viewer, "player");
        NodeModel play = addFunction(model, PlaySequenceTask.class, "playSequence", new Vector2f(2980, -300));
        wire(model, viewer, "next", play, "trigger");
        wire(model, viewer, MemberNodes.RESULT, play, "playback");
        wire(model, play, "onFinished", endAbility(model, new Vector2f(3240, -360)), "trigger");
        wire(model, play, "onStopped", endAbility(model, new Vector2f(3240, -240)), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- the sequence ----

    /**
     * The camera rides with the attacker ({@code Attach}, turned with it), so its keys are measured from the attacker
     * and it frames the lunge wherever the victim stood. Keyed facing, not a look-at: the victim is gone a second after
     * it dies, and a look-at with nothing to look at would let the camera swing to its own facing.
     *
     * <p>The attacker plays the lunge Locked, with the victim as both its warp targets (carried to a blade's reach
     * short of it, turned to it), so it lands wherever the victim stands.
     *
     * <p>The victim is held (a transform track with nothing keyed holds a body where it is, its AI off) and turned to
     * the blade. The event names the role each of the director's body parameters takes.
     */
    static Sequence sequence(
            String attackerStandIn, String victimStandIn, String directorRef, String lungeRef, float lungeLength) {
        UUID victimId = SequenceBinding.idOf(VICTIM);
        AnimationTrack.Section lunge = AnimationTrack.Section.montage(lungeRef, 0f, Math.min(lungeLength, DURATION))
                .withMix(new RootMotionMix(SnowSwordExample.MOVE_MIX.mixMode(), RootMotionTurn.LOCKED))
                .withWarps(List.of(
                        AnimationTrack.Warp.at(WARP_TARGET, victimId)
                                .offset(
                                        OffsetDirection.TARGET_TO_OWNER,
                                        new Vector3f(SnowSwordMoves.move(LUNGE).stopShort(), 0f, 0f)),
                        AnimationTrack.Warp.at(WARP_FACE, victimId)));
        return Sequence.builder()
                .duration(DURATION)
                .role(ATTACKER, attackerStandIn, attacker -> attacker.animation("", track -> track.section(lunge)))
                .role(VICTIM, victimStandIn, victim -> {
                    victim.standIn(0f, 0f, PREVIEW_APART, 180f);
                    victim.transform(keys -> {});
                    victim.lookAt(ATTACKER);
                })
                .camera(CAMERA, camera -> camera.attach(AttachTrack.Section.of(0f, DURATION, ATTACKER))
                        .transform(keys -> {
                            for (float[] shot : SHOTS) {
                                keys.at(shot[0], shot[1], shot[2], shot[3]);
                                float[] facing = facing(shot);
                                keys.facing(shot[0], facing[0], facing[1]);
                            }
                            keys.smooth();
                        })
                        .property("camera", "fieldOfView", keys -> keys.key(0f, 66f)
                                .key(0.45f, 58f)
                                .key(BLOW, 42f)
                                .key(BLOW + 0.25f, 46f)
                                .key(DURATION, 56f))
                        .property("camera", "sensorWidth", keys -> keys.key(0f, FILM_WIDTH))
                        .property("camera", "constrainAspectRatio", keys -> keys.key(0f, 1f))
                        .shake(shakes -> shakes.shake(BLOW, CameraShake.IMPACT)))
                .fade(keys -> keys.color(0xFFFFFF)
                        .key(0f, 0f)
                        .key(BLOW - 0.02f, 0f)
                        .key(BLOW, 0.45f)
                        .key(BLOW + 0.15f, 0f))
                .postEffect("vignette", keys -> keys.weight(0f, 0f)
                        .weight(BLEND_IN, 1f)
                        .weight(DURATION - BLEND_OUT, 1f)
                        .weight(DURATION, 0f)
                        .param("Darkness", 1.2f))
                .sound(0.3f, "minecraft:entity.player.attack.sweep")
                .sound(BLOW, "minecraft:entity.player.attack.crit")
                .sound(BLOW, "minecraft:entity.player.attack.strong")
                .event(BLOW, EXECUTE_EVENT, null, Map.of("victim", VICTIM, "attacker", ATTACKER))
                .cameraCut(shots ->
                        shots.shot(CAMERA, 0f, DURATION).blendIn(BLEND_IN).blendOut(BLEND_OUT))
                .director(directorRef)
                .build();
    }

    /**
     * How far ahead of the attacker's stand-in the victim's stands in the editor: inside {@link #RANGE} and well short of
     * where the lunge would carry unbent, so the preview shows the warp pulling it up in front of the victim.
     */
    static final float PREVIEW_APART = 4.5f;

    /** Millimetres: the demo's 2.39:1, bars above and below. */
    static final float FILM_WIDTH = 33.46f;

    /**
     * {time, x, y, z, look x, look y, look z}: where the camera is, from the attacker (its left +X, ahead +Z), and the
     * point it looks at — ahead of the attacker, where the victim is once the lunge has brought it there.
     */
    static final float[][] SHOTS = {
        {0f, 2.2f, 1.9f, -1.6f, 0f, 1.2f, 2.5f},
        {0.45f, 2.0f, 1.5f, -0.2f, 0f, 1.1f, 1.6f},
        {BLOW, 1.9f, 1.25f, 0.55f, 0f, 1.1f, 0.9f},
        {1.4f, 2.4f, 1.15f, 1.3f, 0f, 0.9f, 1.0f},
        {DURATION, 2.9f, 1.6f, 1.8f, 0f, 1.0f, 0.8f}
    };

    /** {yaw, pitch}, entity degrees, of the camera at {@code shot} looking at its point. */
    static float[] facing(float[] shot) {
        double dx = shot[4] - shot[1];
        double dy = shot[5] - shot[2];
        double dz = shot[6] - shot[3];
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        return new float[] {yaw, pitch};
    }

    /**
     * The director: one runs on the server for each playing.
     *
     * <pre>
     * execute(victim, attacker) ─► Branch(Distance(victim, attacker) ≤ reach)
     *                                yes ─► Apply Damage(victim, more than anything has, from attacker, past the cooldown)
     * </pre>
     *
     * <p>Only a blow that landed kills: a lunge cut short (struck, stunned) leaves the attacker short of the victim.
     */
    static CompoundTag director() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel execute = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 0));
        setOption(execute, "name", EXECUTE_EVENT);
        setOption(
                execute,
                EventParams.OPTION,
                EventParams.write(List.of(
                        new EventParams.Param("victim", KGTypeHandles.ENTITY),
                        new EventParams.Param("attacker", KGTypeHandles.ENTITY))));
        NodeModel struck = addNode(model, EntityInfoNode.class, new Vector2f(0, 200));
        wire(model, execute, EventParams.portId(0), struck, "target");
        NodeModel striker = addNode(model, EntityInfoNode.class, new Vector2f(0, 350));
        wire(model, execute, EventParams.portId(1), striker, "target");
        NodeModel apart = addNode(model, VectorNodes.Distance.class, new Vector2f(240, 250));
        wire(model, addBlock(model, struck, EntityInfoBlocks.Position.class), "value", apart, "a");
        wire(model, addBlock(model, striker, EntityInfoBlocks.Position.class), "value", apart, "b");
        NodeModel within = addNode(model, LessEqualNode.class, new Vector2f(440, 250));
        wire(model, apart, "out", within, "a");
        setInputConstant(within, "b", REACH);
        NodeModel landed = addNode(model, BranchNode.class, new Vector2f(240, 0));
        wire(model, execute, "next", landed, "in");
        wire(model, within, "out", landed, "cond");
        NodeModel damage = addFunction(model, CombatLibrary.class, "applyDamage", new Vector2f(480, 0));
        wire(model, landed, "trueExec", damage, "trigger");
        wire(model, execute, EventParams.portId(0), damage, "damagedActor");
        wire(model, execute, EventParams.portId(1), damage, "eventInstigator");
        setInputConstant(damage, "baseDamage", EXECUTE_DAMAGE);
        setInputConstant(damage, "bypassCooldown", true);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- the key ----

    /** {@link #EXECUTE_KEY}, third person only as the blade's own keys are. */
    static InputContextDef controls(String actionRef) {
        InputContextDef context = new InputContextDef();
        context.perspective(PerspectiveFilter.THIRD_PERSON);
        context.bind(new InputBinding(KeySpec.raw(EXECUTE_KEY), new InputMappingDef(actionRef)));
        return context;
    }

    /** {@code [Execute] Started ─► Press Input ID(3)}, {@code Completed ─► Release Input ID(3)}. */
    static CompoundTag inputScript(String actionRef) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel key = InputExample.event(model, actionRef, 0);
        NodeModel press = addFunction(model, AbilitySystemComponent.class, "pressInputID", new Vector2f(320, 0));
        setInputConstant(press, "inputID", EXECUTE_INPUT);
        wire(model, key, "started", press, "trigger");
        NodeModel release = addFunction(model, AbilitySystemComponent.class, "releaseInputID", new Vector2f(320, 140));
        setInputConstant(release, "inputID", EXECUTE_INPUT);
        wire(model, key, "completed", release, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- the prompt ----

    /**
     * The blade's other marks script ({@link TargetHealthBars}'s way): each blow of its that lands puts the prompt on
     * what it landed on. Worn by a body still above a fifth of its health, it shows nothing until it is not.
     */
    static CompoundTag marksScript(ResourceLocation promptRef) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel dealt = GraphAuthoring.addEvent(model, Body.ON_INSTIGATED_ANY_DAMAGE, new Vector2f(0, 0));
        NodeModel mark = addFunction(model, ESMount.class, "mountPrefab", new Vector2f(300, 0));
        wire(model, dealt, "next", mark, "trigger");
        wire(model, dealt, "victim", mark, "wearer");
        setInputConstant(mark, "mountId", PROMPT_MOUNT);
        setInputConstant(mark, "prefab", promptRef.toString());
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** The prompt: a World UI on an object of its own ({@link #PROMPT_OBJECT}), which its script switches. */
    static ESObject prompt(String uiRef, String scriptRef) {
        ESObject root = new ESObject("ExecutePrompt");
        ESObject shown = new ESObject(PROMPT_OBJECT);
        WorldUIComponent ui = new WorldUIComponent();
        ui.setTemplate(AssetRef.of(uiRef));
        ui.setDrawSize(PROMPT_WIDTH, PROMPT_HEIGHT);
        // as wide as its word: "Execute" and "斩杀" are not one length
        ui.setDrawAtDesiredSize(true);
        ui.setPivot(0.5f, 0.5f);
        ui.setFacing(WorldUIFacing.BILLBOARD);
        ui.setDepthTest(false);
        shown.addComponent(ui);
        // off until its script finds it should be shown: a body struck and still strong shows nothing
        shown.setEnabled(false);
        root.addChild(shown);
        ScriptComponent script = new ScriptComponent();
        script.setScriptRef(scriptRef);
        root.addComponent(script);
        return root;
    }

    static final int PROMPT_WIDTH = 72;
    static final int PROMPT_HEIGHT = 20;

    /** A key cap with the key's letter, and the word; sized by what is in it (the component draws it at that size). */
    static UIElement promptPanel() {
        UIElement root = new UIElement();
        root.layout(layout -> {
            layout.flexDirection(FlexDirection.ROW);
            layout.alignItems(AlignItems.CENTER);
            layout.paddingAll(3);
            layout.gapAll(4);
        });
        root.style(
                style -> style.backgroundTexture(SDFRectTexture.of(0xA0101418).setRadius(4f)));
        UIElement cap = new UIElement();
        cap.layout(layout -> {
            layout.width(14);
            layout.height(14);
            layout.alignItems(AlignItems.CENTER);
            layout.justifyContent(AlignContent.CENTER);
        });
        cap.style(style -> style.backgroundTexture(SDFRectTexture.of(0xFFE8E8E8)
                .setBorderColor(0xFF505860)
                .setStroke(1f)
                .setRadius(3f)));
        Label letter = new Label();
        letter.setValue(Component.literal("G"));
        // its own width, centred by the cap: a label is as wide as its parent unless told otherwise
        letter.textStyle(text -> text.textColor(0xFF101418)
                .textShadow(false)
                .adaptiveWidth(true)
                .textAlignHorizontal(Horizontal.CENTER)
                .textAlignVertical(Vertical.CENTER));
        cap.addChild(letter);
        Label word = new Label();
        word.setValue(Component.translatable("es.example.snow_sword.execute"));
        word.textStyle(text -> text.textColor(0xFFFF5040).textShadow(true).adaptiveWidth(true));
        root.addChildren(cap, word);
        return root;
    }

    /**
     * The prompt's own life: over its wearer's head, and shown only to a player who can execute it — one whose body has
     * the execution, near enough, not executing already — while the wearer is alive at a fifth of its health or less.
     * Decided on each client for its own player, every tick; nothing of it is sent, and a server does nothing of it.
     *
     * <pre>
     * Begin Play ─► Set Local Position(0, standing height + clearance, 0)
     * Tick ─► Switch Has Authority ─remote─► Branch(me AND my ability system)
     *   false ─► Set Object Enabled(Prompt, false)
     *   true ─► Set Object Enabled(Prompt, living AND 0 &lt; health ≤ max × threshold
     *                                    AND Distance(me, it) ≤ range
     *                                    AND Has Any Abilities With Asset Tag(my ability system, the execution)
     *                                    AND NOT Has Matching Gameplay Tag(my ability system, executing)
     *                                    AND it ≠ me AND NOT Is Allied(me, it))
     * </pre>
     */
    static CompoundTag promptScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel wearer = addFunction(model, ScriptContext.class, "getHostEntity", new Vector2f(0, 300));
        NodeModel about = addNode(model, EntityInfoNode.class, new Vector2f(240, 300));
        wire(model, wearer, MemberNodes.RESULT, about, "target");
        NodeModel kind = addBlock(model, about, EntityInfoBlocks.Type.class);
        NodeModel props = addNode(model, EntityTypeNodes.Props.class, new Vector2f(480, 300));
        wire(model, kind, "value", props, "in");
        NodeModel over = addNode(model, AddNode.class, new Vector2f(720, 300));
        wire(model, props, "height", over, "in1");
        setInputConstant(over, "in2", PROMPT_CLEARANCE);
        NodeModel where = addNode(model, VectorNodes.Make.class, new Vector2f(960, 300));
        wire(model, over, "out", where, "y");
        NodeModel place = addFunction(model, ESTransform.class, "setLocalPosition", new Vector2f(260, 0));
        wire(model, begin, "next", place, "trigger");
        wire(model, where, "out", place, "position");

        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 600));
        NodeModel health = addBlock(model, about, EntityInfoBlocks.Health.class);
        NodeModel here = addBlock(model, about, EntityInfoBlocks.Position.class);
        NodeModel alive = addNode(model, GreaterThanNode.class, new Vector2f(480, 800));
        wire(model, health, "value", alive, "a");
        setInputConstant(alive, "b", 0f);
        NodeModel low = addNode(model, MultiplyNode.class, new Vector2f(480, 900));
        wire(model, health, "max", low, PortIds.in(1));
        setInputConstant(low, PortIds.in(2), THRESHOLD);
        NodeModel weak = addNode(model, LessEqualNode.class, new Vector2f(720, 900));
        wire(model, health, "value", weak, "a");
        wire(model, low, "out", weak, "b");

        NodeModel me = addFunction(model, ScriptContext.class, "getLocalPlayer", new Vector2f(0, 1100));
        NodeModel mine = addNode(model, EntityInfoNode.class, new Vector2f(240, 1100));
        wire(model, me, MemberNodes.RESULT, mine, "target");
        NodeModel at = addBlock(model, mine, EntityInfoBlocks.Position.class);
        NodeModel apart = addNode(model, VectorNodes.Distance.class, new Vector2f(480, 1100));
        wire(model, here, "value", apart, "a");
        wire(model, at, "value", apart, "b");
        NodeModel near = addNode(model, LessEqualNode.class, new Vector2f(720, 1100));
        wire(model, apart, "out", near, "a");
        setInputConstant(near, "b", RANGE);
        NodeModel someone = addNode(model, NotNullNode.class, new Vector2f(480, 1000));
        model.createWire(port(someone, "in", true), port(me, MemberNodes.RESULT, false));

        // the player's own ability system: a component's pin takes a component, not the body wearing it
        NodeModel theirs =
                addFunction(model, AbilitySystemLibrary.class, "getAbilitySystemComponent", new Vector2f(240, 1300));
        wire(model, me, MemberNodes.RESULT, theirs, "actor");
        NodeModel has =
                addFunction(model, AbilitySystemLibrary.class, "hasAnyAbilitiesWithAssetTag", new Vector2f(480, 1300));
        wire(model, theirs, MemberNodes.RESULT, has, "abilitySystemComponent");
        setInputConstant(has, "assetTag", ABILITY_TAG);
        NodeModel busy =
                addFunction(model, AbilitySystemComponent.class, "hasMatchingGameplayTag", new Vector2f(480, 1450));
        wire(model, theirs, MemberNodes.RESULT, busy, ScriptTargets.PORT);
        setInputConstant(busy, "tagToCheck", EXECUTING);
        NodeModel free = addNode(model, NotNode.class, new Vector2f(720, 1450));
        wire(model, busy, MemberNodes.RESULT, free, "in");

        // not the player's own body (struck down by another's blade), nor a friend of theirs — as the ability's own
        NodeModel notMe = addNode(model, NotEqualsNode.class, new Vector2f(720, 1600));
        wire(model, wearer, MemberNodes.RESULT, notMe, "a");
        wire(model, me, MemberNodes.RESULT, notMe, "b");
        NodeModel allied = addFunction(model, CombatLibrary.class, "isAllied", new Vector2f(480, 1700));
        wire(model, me, MemberNodes.RESULT, allied, "actor");
        wire(model, wearer, MemberNodes.RESULT, allied, "other");
        NodeModel foe = addNode(model, NotNode.class, new Vector2f(720, 1700));
        wire(model, allied, MemberNodes.RESULT, foe, "in");

        NodeModel show = addNode(model, AndNode.class, new Vector2f(960, 900));
        setOption(show, "inputs", 9);
        wire(model, health, "living", show, PortIds.in(1));
        wire(model, alive, "out", show, PortIds.in(2));
        wire(model, weak, "out", show, PortIds.in(3));
        wire(model, someone, "out", show, PortIds.in(4));
        wire(model, near, "out", show, PortIds.in(5));
        wire(model, has, MemberNodes.RESULT, show, PortIds.in(6));
        wire(model, free, "out", show, PortIds.in(7));
        wire(model, notMe, "out", show, PortIds.in(8));
        wire(model, foe, "out", show, PortIds.in(9));

        // a server has no player to show it to; a client asks only with a player and its ability system to ask about
        NodeModel client = addNode(model, EsScriptNodes.SwitchHasAuthority.class, new Vector2f(240, 600));
        wire(model, tick, "next", client, "trigger");
        NodeModel hasSystem = addNode(model, NotNullNode.class, new Vector2f(480, 1200));
        model.createWire(port(hasSystem, "in", true), port(theirs, MemberNodes.RESULT, false));
        NodeModel ready = addNode(model, AndNode.class, new Vector2f(720, 1200));
        wire(model, someone, "out", ready, PortIds.in(1));
        wire(model, hasSystem, "out", ready, PortIds.in(2));
        NodeModel asking = addNode(model, BranchNode.class, new Vector2f(480, 600));
        wire(model, client, "remote", asking, "in");
        wire(model, ready, "out", asking, "cond");

        NodeModel shown = addFunction(model, ESObject.class, "findObject", new Vector2f(960, 600));
        setInputConstant(shown, "path", PROMPT_OBJECT);
        NodeModel toggle = addFunction(model, ESObject.class, "setObjectEnabled", new Vector2f(1200, 600));
        wire(model, asking, "trueExec", toggle, "trigger");
        wire(model, shown, MemberNodes.RESULT, toggle, ScriptTargets.PORT);
        wire(model, show, "out", toggle, "enabled");
        NodeModel hide = addFunction(model, ESObject.class, "setObjectEnabled", new Vector2f(1200, 750));
        wire(model, asking, "falseExec", hide, "trigger");
        wire(model, shown, MemberNodes.RESULT, hide, ScriptTargets.PORT);
        setInputConstant(hide, "enabled", false);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }
}
