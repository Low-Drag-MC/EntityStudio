package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilityNetSettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.AbilityTrigger;
import com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy;
import com.lowdragmc.entitystudio.core.ability.NetSecurityPolicy;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.gui.editor.ability.AbilitySetDocument;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraphModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateMachineNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendSpacePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.EntryEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ExprEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RuleContextEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RuleResultEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SlotEditorNode;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettings;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilityResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilitySetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.asset.AbilityCodec;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsMovementNodes;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.notify.TagWindowNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ServerPoseEvaluation;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityTaskNodes;
import com.lowdragmc.entitystudio.runtime.script.EsMontageNodes;
import com.lowdragmc.entitystudio.runtime.script.EsTagNodes;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.compare.LessThanNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SequenceNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.flow.SelectNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.NotNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AbsNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.ClampNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.DivideNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MaxNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MinNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.MultiplyNode;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector2f;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.DIRECTION;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.FACING;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.SPEED;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.port;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.require;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

/**
 * <b>The Wither Queen, worn by a player</b> — {@code ares_wither_queen.glb} built into a prefab whose
 * every attack, skill, dodge and block is a Gameplay Ability playing its montage through
 * {@code Play Montage And Wait}, and whose combo table is the abilities' own tags ({@link AresMoves}).
 *
 * <pre>
 * Blueprint   Locomotion machine → Slot → Output Pose
 *               Idle ⇄ IdleSpecial (after {@value #IDLE_SPECIAL_AFTER} s standing)
 *               Idle → WalkStart → Walk (four directions) → WalkEnd → Idle
 *               Idle → RunStart → Run;  Walk → WalkToRun → Run
 * Montage     one per move, each with a committed and a chain window on two tracks;
 *             the dodge (four sections) and the block (start → loop, end)
 * Ability     one per move, started by the event its row sends; the dodge by its own event;
 *             the block by its input id, because it has to hear the key go up
 * Ability Set every one of them, the block bound to {@link AresMoves#BLOCK_INPUT}
 * Input       see {@link AresWitherQueenInput}
 * Prefab      blueprint + mover + ability system + player input + script + context + camera
 * </pre>
 *
 * <h2>Why the starts and stops are states and not a blend space</h2>
 *
 * <p>A blend space interpolates poses; {@code walk_start} and {@code walk_end} are motions that begin
 * and end somewhere. Measured off the file, each was drawn to join its neighbour: {@code walk_start}
 * and {@code run_start} begin exactly on {@code idle}'s first frame, {@code walk_end} and
 * {@code walk_run} begin exactly on {@code walk_f}'s, {@code walk_end} ends on the idle and
 * {@code run_start} and {@code walk_run} end exactly on {@code run}'s first frame. So each is a state
 * played once, entered from the state it starts in and left, near its end, for the one it ends in.
 *
 * <p>⚠️ They are all drawn walking <b>forward</b>. The body faces the camera while it moves, so the
 * walk is four-directional; a start or stop that is not forward goes straight between idle and the
 * four-way walk and cross-fades instead ({@link #FORWARD_CONE}).
 *
 * <p>⚠️ The run is forward only as well, and that is the mover's rule rather than the art's:
 * sprinting starts only while pushing forward, as vanilla's does.
 */
public final class AresWitherQueenExample {

    private AresWitherQueenExample() {
    }

    /** The source file, in the library's {@code sources/} folder. */
    public static final String SOURCE = "ares_wither_queen.glb";
    /**
     * Her height in blocks — the withered character's, which is the same model: fitted over the bind
     * pose, whose weapon hangs below her feet, so she stands about 1.8 blocks, a player's height.
     */
    public static final float FIT_HEIGHT = 2f;
    /** The prefab's name — {@code entitystudio:ares_wither_queen}. */
    public static final String PREFAB = "ares_wither_queen";
    /** What every other asset's name starts with. */
    public static final String PREFIX = "AresWitherQueen";

    // ---- the numbers ----

    /** The walk: vanilla's, as for the withered character, which is the same body with no stride to match. */
    public static final float WALK_SPEED = WitheredExample.WALK_SPEED;
    /** What sprinting raises the walk to: vanilla's ×1.3 ({@code StanceSettings}). */
    public static final float RUN_SPEED = WALK_SPEED * 1.3f;
    /** How long she stands before she plays the long idle once. */
    public static final float IDLE_SPECIAL_AFTER = 8f;
    /**
     * How far off straight ahead a start or stop may be and still play the forward clip, in degrees.
     * Past it the clip would walk her forward while she travels sideways.
     */
    public static final float FORWARD_CONE = 50f;
    /** How far a cycle's rate may follow the body's speed, either way. */
    static final float MIN_RATE = 0.5f;
    static final float MAX_RATE = 2f;

    // ---- the blueprint's names ----

    public static final String MACHINE = "Locomotion";
    public static final String IDLE = "Idle";
    public static final String IDLE_SPECIAL = "IdleSpecial";
    public static final String WALK_START = "WalkStart";
    public static final String WALK = "Walk";
    public static final String WALK_END = "WalkEnd";
    public static final String RUN_START = "RunStart";
    public static final String WALK_TO_RUN = "WalkToRun";
    public static final String RUN = "Run";

    public static final String WALK_RATE = "WalkRate";
    public static final String RUN_RATE = "RunRate";
    /** Whether she is being asked to move — the request, not the body, which a montage also moves. */
    public static final String MOVING = "Moving";
    public static final String SPRINTING = "Sprinting";
    /** Whether the way she is asked to move is within {@link #FORWARD_CONE} of straight ahead. */
    public static final String FORWARD = "Forward";

    // ---- the montages ----

    /** The committed windows' track, and the chain windows' — two, because the two overlap. */
    static final int COMMITTED_TRACK = 0;
    static final int CHAIN_TRACK = 1;
    /** A move handing back to locomotion: slow, because every one of them ends on the ground in the idle pose. */
    static final float MOVE_BLEND_OUT = 0.3f;
    static final float DODGE_BLEND_IN = 0.05f;
    static final float DODGE_BLEND_OUT = 0.15f;
    static final float BLOCK_BLEND = 0.15f;
    public static final String DODGE = "Dodge";
    public static final String BLOCK = "Block";

    /** The ability graphs' one variable: whether this run still holds {@link AresMoves#QUEUED}. */
    static final String QUEUED_VAR = "queued";

    /** What {@link #install} wrote. */
    public record Installed(ResourceLocation prefabRef,
                            String blueprintRef,
                            String walkSpaceRef,
                            Map<String, String> montages,
                            Map<String, String> abilities,
                            String abilitySetRef,
                            AresWitherQueenInput.Built input) {
    }

    public static Installed install() {
        return install(SOURCE, PREFIX, PREFAB);
    }

    /**
     * Builds the whole character on {@code sourceName} and writes it into the project.
     *
     * @throws IllegalStateException when the source is not in the library or lacks a clip this needs —
     *                               every one is load-bearing
     */
    public static Installed install(String sourceFile, String prefix, String prefabName) {
        Registered registered = source(sourceFile);
        SourceModel source = registered.model();
        String sourceRef = registered.ref();
        WitheredExample.Clips clips = new WitheredExample.Clips(source.uuid());

        String walkRef = CharacterExample.writeBlendSpace(walkSpace(prefix, clips), prefix + WALK);
        AnimationBlueprint blueprint = buildBlueprint(sourceRef, walkRef, clips);
        String blueprintRef = writeAsset(AnimationBlueprintResource.INSTANCE, prefix + MACHINE,
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));

        Map<String, String> montages = new LinkedHashMap<>();
        Map<String, String> abilities = new LinkedHashMap<>();
        List<AbilitySetDef.Entry> rows = new ArrayList<>();
        for (AresMoves.Move move : AresMoves.MOVES) {
            String montage = writeMoveMontage(prefix, move, clips);
            montages.put(move.name(), montage);
            String ability = writeAbility(prefix + move.name(),
                    moveGraph(montage, move.committedTag(), AresMoves.COMMITTED, move.flies(), false),
                    moveSettings(move));
            abilities.put(move.name(), ability);
            rows.add(new AbilitySetDef.Entry(ability, AbilitySpec.NO_INPUT));
        }

        String dodgeMontage = writeDodgeMontage(prefix, clips);
        montages.put(DODGE, dodgeMontage);
        String dodge = writeAbility(prefix + DODGE,
                moveGraph(dodgeMontage, AresMoves.DODGE_COMMITTED, AresMoves.SKILL_COMMITTED, false, true),
                dodgeSettings());
        abilities.put(DODGE, dodge);
        rows.add(new AbilitySetDef.Entry(dodge, AbilitySpec.NO_INPUT));

        String blockMontage = writeBlockMontage(prefix, clips);
        montages.put(BLOCK, blockMontage);
        String block = writeAbility(prefix + BLOCK, blockGraph(blockMontage), blockSettings());
        abilities.put(BLOCK, block);
        rows.add(new AbilitySetDef.Entry(block, AresMoves.BLOCK_INPUT));

        String setRef = writeAsset(AbilitySetResource.INSTANCE, prefix + "Moves",
                AbilitySetDocument.of(new AbilitySetDef("", rows)));
        AresWitherQueenInput.Built input = AresWitherQueenInput.build(prefix);

        ESObject root = buildPrefab(prefabName, source, blueprintRef, setRef, input);
        ResourceLocation prefabRef = CharacterExample.writePrefab(prefabName, root);
        return new Installed(prefabRef, blueprintRef, walkRef, montages, abilities, setRef, input);
    }

    // ---- the source ----

    /** A library entry for the source: its reference and the model. */
    record Registered(String ref, SourceModel model) {
    }

    /**
     * <b>The file's import facts</b>, which the importer cannot know: authored facing −Z (so not turned
     * round — seen from behind the shoulder, she shows her back), {@link #FIT_HEIGHT} tall, and her
     * root's height taken as travel, because half her moves rise off the ground.
     */
    static ImportSettings importSettings() {
        return ImportSettings.DEFAULT.facingAuthoredForward().withFitHeight(FIT_HEIGHT).withVerticalRootMotion(true);
    }

    /**
     * The library's entry for {@code file}, registered with {@link #importSettings} if it is not there
     * and corrected to them if it is — {@code SkirtExample.source}'s rule, and for its reason: a model
     * facing backwards or at the wrong size says nothing, it is simply wrong.
     *
     * <p>⚠️ Found by <b>file name</b>, not display name — a person may have named the entry anything,
     * and a second entry for the same file would be a second uuid and a second copy of its cache. The
     * uuid is carried across a correction for the same reason.
     */
    private static Registered source(String file) {
        for (var entry : AssetLookup.listRefs(SourceModelResource.INSTANCE)) {
            SourceModel found = AssetLookup.findByRef(SourceModelResource.INSTANCE, entry.getKey());
            if (found == null || !found.fileName().equalsIgnoreCase(file)) {
                continue;
            }
            if (found.settings().equals(importSettings())) {
                return new Registered(entry.getKey(), found);
            }
            SourceModel corrected = new SourceModel(found.fileName(), found.uuid(), importSettings());
            SourceCache.ensureParsed(corrected);
            return new Registered(writeAsset(SourceModelResource.INSTANCE, entry.getValue(), corrected), corrected);
        }
        if (!new File(SourceCache.sourcesDir(), file).isFile()) {
            throw new IllegalStateException("no " + file + " in " + SourceCache.sourcesDir()
                    + " — put it there (or import it in the Resources panel) and try again");
        }
        SourceModel model = new SourceModel(file, SourceModel.create(file).uuid(), importSettings());
        SourceCache.ensureParsed(model);
        String name = file.substring(0, file.lastIndexOf('.'));
        return new Registered(writeAsset(SourceModelResource.INSTANCE, name, model), model);
    }

    // ---- the walk ----

    /**
     * <b>Four directions on one axis</b>, the body's facing to where it is asked to go: back at both
     * ends, so the seam is the same pose from either side, and the axis wraps so a stick held straight
     * back does not flicker across it ({@link CharacterExample#directionAxis}).
     *
     * <p>No speed axis, unlike the withered character's: the start and stop clips are what take her
     * from standing to walking and back, so this state is only ever entered already walking.
     */
    private static BlendSpace walkSpace(String prefix, WitheredExample.Clips clips) {
        String forward = clips.require("walk_f", "Walk forward");
        String back = clips.require("walk_b", "Walk back");
        String left = clips.require("walk_l", "Walk left");
        String right = clips.require("walk_r", "Walk right");
        return new BlendSpace(prefix + WALK, CharacterExample.directionAxis(), null, List.of(
                new BlendSpace.Sample(back, -180f, 0f),
                new BlendSpace.Sample(left, -90f, 0f),
                new BlendSpace.Sample(forward, 0f, 0f),
                new BlendSpace.Sample(right, 90f, 0f),
                new BlendSpace.Sample(back, 180f, 0f)));
    }

    // ---- the blueprint ----

    private static AnimationBlueprint buildBlueprint(String sourceRef, String walkRef, WitheredExample.Clips clips) {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        blueprint.setPreviewSource(sourceRef);
        // the montages move the body; every locomotion clip is authored in place
        blueprint.setRootMotionMode(RootMotionMode.DEFAULT);

        CharacterExample.declare(blueprint, VarType.FLOAT, SPEED);
        CharacterExample.declare(blueprint, VarType.FLOAT, FACING);
        CharacterExample.declare(blueprint, VarType.FLOAT, DIRECTION);
        CharacterExample.declare(blueprint, VarType.FLOAT, WALK_RATE, 1f);
        CharacterExample.declare(blueprint, VarType.FLOAT, RUN_RATE, 1f);
        CharacterExample.declare(blueprint, VarType.BOOL, MOVING);
        CharacterExample.declare(blueprint, VarType.BOOL, SPRINTING);
        CharacterExample.declare(blueprint, VarType.BOOL, FORWARD);
        blueprint.refreshVariableTypedNodes();

        buildEventGraph(blueprint);
        buildMainGraph(main, walkRef, clips);
        return blueprint;
    }

    /**
     * The withered character's event graph — the request leads the body, capped at the mode's own
     * ceiling and gated on there being a request at all, each for the reason {@code WitheredExample}
     * gives at length — plus the three facts the transitions read.
     */
    private static void buildEventGraph(AnimationBlueprint blueprint) {
        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel entry = require(event, EsEventNodes.Entry.class);
        NodeModel mover = addNode(event, EsMovementNodes.GetOwningMovement.class, new Vector2f(-1600, 0));
        NodeModel guard = addNode(event, BranchNode.class, new Vector2f(-1400, -420));
        wire(event, mover, "found", guard, "cond");
        wire(event, entry, "next", guard, "in");

        NodeModel speed = CharacterExample.read(event, mover, EsMovementNodes.GetSpeed.class, -1100, -240);
        NodeModel asked = CharacterExample.read(event, mover, EsMovementNodes.GetRequestedMove.class, -1100, -320);
        NodeModel askedSpeed = addNode(event, MultiplyNode.class, new Vector2f(-960, -300));
        wire(event, asked, "amount", askedSpeed, "in1");
        setInputConstant(askedSpeed, "in2", WALK_SPEED);
        NodeModel leading = addNode(event, MaxNode.class, new Vector2f(-900, -240));
        wire(event, speed, "out", leading, "in1");
        wire(event, askedSpeed, "out", leading, "in2");
        NodeModel ceiling = CharacterExample.read(event, mover, EsMovementNodes.GetMaxSpeed.class, -1100, -180);
        NodeModel locomotion = addNode(event, MinNode.class, new Vector2f(-900, -200));
        wire(event, leading, "out", locomotion, "in1");
        wire(event, ceiling, "out", locomotion, "in2");
        NodeModel gate = addNode(event, DivideNode.class, new Vector2f(-760, -140));
        wire(event, asked, "amount", gate, "a");
        setInputConstant(gate, "b", WitheredExample.STEERING_THRESHOLD);
        NodeModel gateRamp = clamp(event, gate, 0f, 1f, -700, -140);
        NodeModel gated = addNode(event, MultiplyNode.class, new Vector2f(-640, -200));
        wire(event, locomotion, "out", gated, "in1");
        wire(event, gateRamp, "out", gated, "in2");
        NodeModel last = CharacterExample.set(event, guard, "trueExec", SPEED, gated, "out", -520, -240);

        last = CharacterExample.setFrom(event, last, mover, EsMovementNodes.GetActorYaw.class, FACING, -1100, -80);
        last = CharacterExample.set(event, last, "next", WALK_RATE, rate(event, gated, WALK_SPEED, -820, 40),
                "out", -320, 40);
        last = CharacterExample.set(event, last, "next", RUN_RATE, rate(event, gated, RUN_SPEED, -820, 140),
                "out", -320, 140);

        NodeModel steering = addNode(event, GreaterThanNode.class, new Vector2f(-820, 240));
        wire(event, asked, "amount", steering, "a");
        setInputConstant(steering, "b", WitheredExample.STEERING_THRESHOLD);
        last = CharacterExample.set(event, last, "next", MOVING, steering, "out", -320, 240);
        last = CharacterExample.setFrom(event, last, mover, EsMovementNodes.IsSprinting.class, SPRINTING, -1100, 340);

        // Direction, and whether it is forward: only while she is asked to go somewhere — a request of
        // nothing has no direction, so both keep what they were and a stop plays the stop of the way
        // she was going
        NodeModel getFacing = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-1020, 460));
        setOption(getFacing, "var", FACING);
        NodeModel direction = addNode(event, EsEventNodes.CalculateDirection.class, new Vector2f(-620, 460));
        wire(event, asked, "move", direction, "velocity");
        wire(event, getFacing, "out", direction, "facing");
        wire(event, CharacterExample.read(event, mover, EsMovementNodes.GetUpDirection.class, -1020, 560),
                "out", direction, "up");
        NodeModel asking = addNode(event, BranchNode.class, new Vector2f(0, 320));
        wire(event, last, "next", asking, "in");
        wire(event, steering, "out", asking, "cond");
        NodeModel setDirection = CharacterExample.set(event, asking, "trueExec", DIRECTION, direction, "out", 260, 320);
        NodeModel off = addNode(event, AbsNode.class, new Vector2f(-360, 620));
        wire(event, direction, "out", off, "in");
        NodeModel ahead = addNode(event, LessThanNode.class, new Vector2f(-160, 620));
        wire(event, off, "out", ahead, "a");
        setInputConstant(ahead, "b", FORWARD_CONE);
        CharacterExample.set(event, setDirection, "next", FORWARD, ahead, "out", 520, 320);
    }

    /** {@code clamp(speed / cycleSpeed)} — how fast a cycle authored for {@code cycleSpeed} is played. */
    private static NodeModel rate(CustomGraphModelImpl event, NodeModel speed, float cycleSpeed, float x, float y) {
        NodeModel ratio = addNode(event, DivideNode.class, new Vector2f(x, y));
        wire(event, speed, "out", ratio, "a");
        setInputConstant(ratio, "b", cycleSpeed);
        return clamp(event, ratio, MIN_RATE, MAX_RATE, x + 200, y);
    }

    private static NodeModel clamp(CustomGraphModelImpl graph, NodeModel value, float min, float max, float x, float y) {
        NodeModel clamp = addNode(graph, ClampNode.class, new Vector2f(x, y));
        wire(graph, value, "out", clamp, "in");
        setInputConstant(clamp, "min", min);
        setInputConstant(clamp, "max", max);
        return clamp;
    }

    /**
     * The machine, then the slot every montage plays through, then the output.
     *
     * <p>⚠️ Each state's transitions are made in the order they are tried — a tie in priority keeps the
     * order the wires were made in — so the first rule that holds wins, and they read top to bottom as
     * "what she does next".
     */
    private static void buildMainGraph(AnimGraph main, String walkRef, WitheredExample.Clips clips) {
        CustomGraphModelImpl model = main.graphModel;
        AnimStateMachineGraph machine = new AnimStateMachineGraph(true);
        model.addLocalSubgraph(machine.graphModel);
        NodeModel machineNode = model.createNodeWithType(StateMachineNodeModel.class, MACHINE,
                new Vector2f(-360, 0), null, node -> node.setLocalSubgraph(machine.graphModel),
                SpawnFlags.DEFAULT);
        machineNode.defineNode();
        AnimStateMachineGraphModel sm = (AnimStateMachineGraphModel) machine.graphModel;

        NodeModel idle = CharacterExample.clipState(sm, IDLE, clips.require("idle", IDLE), true, 0, 0);
        NodeModel idleSpecial = CharacterExample.clipState(sm, IDLE_SPECIAL,
                clips.require("idle_special", IDLE_SPECIAL), false, 0, -320);
        NodeModel walkStart = CharacterExample.clipState(sm, WALK_START,
                clips.require("walk_start", WALK_START), false, 340, -160);
        NodeModel walk = walkState(sm, walkRef, 700, 0);
        NodeModel walkEnd = CharacterExample.clipState(sm, WALK_END,
                clips.require("walk_end", WALK_END), false, 340, 160);
        NodeModel runStart = CharacterExample.clipState(sm, RUN_START,
                clips.require("run_start", RUN_START), false, 340, 380);
        NodeModel walkToRun = CharacterExample.clipState(sm, WALK_TO_RUN,
                clips.require("walk_run", WALK_TO_RUN), false, 700, 380);
        NodeModel run = CharacterExample.clipState(sm, RUN, clips.require("run", RUN), true, 1060, 380, RUN_RATE);
        wire(sm, require(sm, EntryEditorNode.class), "out", idle, "in");

        // standing: a sprint starts running, a forward push starts walking, any other walks at once
        transition(sm, idle, runStart, 0.15f, is(MOVING), is(SPRINTING));
        transition(sm, idle, walkStart, 0.15f, is(MOVING), not(SPRINTING), is(FORWARD));
        transition(sm, idle, walk, 0.25f, is(MOVING), not(SPRINTING));
        transition(sm, idle, idleSpecial, 0.4f, stayed(IDLE_SPECIAL_AFTER));

        transition(sm, idleSpecial, runStart, 0.2f, is(MOVING), is(SPRINTING));
        transition(sm, idleSpecial, walkStart, 0.2f, is(MOVING), not(SPRINTING), is(FORWARD));
        transition(sm, idleSpecial, walk, 0.25f, is(MOVING), not(SPRINTING));
        transition(sm, idleSpecial, idle, 0.4f, played(0.96f));

        // ⚠️ walk_start ends on walk_f at 63% of its cycle, where the blend space begins at its start —
        // 0.08 of a block apart over the body, well inside a quarter-second fade
        transition(sm, walkStart, walkEnd, 0.2f, not(MOVING));
        transition(sm, walkStart, walkToRun, 0.2f, is(SPRINTING));
        transition(sm, walkStart, walk, 0.25f, either(not(FORWARD), played(0.85f)));

        transition(sm, walk, walkToRun, 0.2f, is(SPRINTING));
        transition(sm, walk, walkEnd, 0.2f, not(MOVING), is(FORWARD));
        transition(sm, walk, idle, 0.3f, not(MOVING));

        transition(sm, walkEnd, walkToRun, 0.25f, is(MOVING), is(SPRINTING));
        transition(sm, walkEnd, walk, 0.25f, is(MOVING));
        transition(sm, walkEnd, idle, 0.3f, played(0.9f));

        // run_start and walk_run both end exactly on run's first frame: a short fade is all the hand-off needs
        transition(sm, runStart, walkEnd, 0.25f, not(MOVING));
        transition(sm, runStart, walk, 0.3f, not(SPRINTING));
        transition(sm, runStart, run, 0.15f, played(0.9f));

        transition(sm, walkToRun, walkEnd, 0.25f, not(MOVING));
        transition(sm, walkToRun, walk, 0.3f, not(SPRINTING));
        transition(sm, walkToRun, run, 0.15f, played(0.9f));

        // there is no run stop in the file: the walk's stop, from the run, is the nearest thing to one
        transition(sm, run, walkEnd, 0.25f, not(MOVING));
        transition(sm, run, walk, 0.3f, not(SPRINTING));

        // ⚠️ The slot is not decoration: every move plays through it
        NodeModel slot = addNode(model, SlotEditorNode.class, new Vector2f(40, 0));
        wire(model, machineNode, "pose", slot, "source");
        wire(model, slot, "pose", require(model, OutputPoseEditorNode.class), "result");
    }

    /** The four-way walk, positioned by Direction and played at WalkRate. */
    private static NodeModel walkState(AnimStateMachineGraphModel sm, String spaceRef, float x, float y) {
        AnimGraph body = new AnimGraph(true);
        sm.addLocalSubgraph(body.graphModel);
        NodeModel state = sm.createNodeWithType(StateNodeModel.class, WALK, new Vector2f(x, y), null,
                node -> node.setLocalSubgraph(body.graphModel), SpawnFlags.DEFAULT);
        state.defineNode();

        CustomGraphModelImpl inner = body.graphModel;
        NodeModel player = addNode(inner, BlendSpacePlayerEditorNode.class, new Vector2f(-260, 0));
        setOption(player, "blendSpace", spaceRef);
        NodeModel direction = addNode(inner, GetVariableEditorNodes.GetFloat.class, new Vector2f(-560, -40));
        setOption(direction, "var", DIRECTION);
        wire(inner, direction, "out", player, "x");
        NodeModel rate = addNode(inner, GetVariableEditorNodes.GetFloat.class, new Vector2f(-560, 80));
        setOption(rate, "var", WALK_RATE);
        wire(inner, rate, "out", player, "playRate");
        wire(inner, player, "pose", require(inner, OutputPoseEditorNode.class), "result");
        return state;
    }

    // ---- transitions ----

    /** One condition of a rule, built into the rule's graph; its output is {@code out}. */
    @FunctionalInterface
    private interface Check {
        NodeModel build(CustomGraphModelImpl rule, float x, float y);
    }

    private static Check is(String variable) {
        return (rule, x, y) -> CharacterExample.readBool(rule, variable, true, x, y);
    }

    private static Check not(String variable) {
        return (rule, x, y) -> CharacterExample.readBool(rule, variable, false, x, y);
    }

    /** The state's most relevant player is at least {@code fraction} of the way through. */
    private static Check played(float fraction) {
        return (rule, x, y) -> atLeast(rule, RuleContextEditorNodes.PlaybackRatio.class, fraction, x, y);
    }

    /** The state has been running at least {@code seconds}. */
    private static Check stayed(float seconds) {
        return (rule, x, y) -> atLeast(rule, RuleContextEditorNodes.StateTime.class, seconds, x, y);
    }

    private static Check either(Check a, Check b) {
        return (rule, x, y) -> {
            NodeModel or = addNode(rule, ExprEditorNodes.Or.class, new Vector2f(x + 360, y));
            wire(rule, a.build(rule, x, y), "out", or, "a");
            wire(rule, b.build(rule, x, y + 120), "out", or, "b");
            return or;
        };
    }

    private static NodeModel atLeast(CustomGraphModelImpl rule,
                                     Class<? extends com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node> reader,
                                     float value, float x, float y) {
        NodeModel read = addNode(rule, reader, new Vector2f(x, y));
        NodeModel ge = addNode(rule, ExprEditorNodes.Ge.class, new Vector2f(x + 200, y));
        wire(rule, read, "out", ge, "a");
        setInputConstant(ge, "b", value);
        return ge;
    }

    /** {@code from → to} when every check holds. */
    private static void transition(AnimStateMachineGraphModel sm, NodeModel from, NodeModel to,
                                   float duration, Check... checks) {
        CustomGraphModelImpl rule = CharacterExample.ruleFor(sm, from, to);
        NodeModel result = require(rule, RuleResultEditorNode.class);
        NodeModel condition = null;
        float y = -200;
        for (Check check : checks) {
            NodeModel next = check.build(rule, -900, y);
            if (condition != null) {
                NodeModel and = addNode(rule, ExprEditorNodes.And.class, new Vector2f(-240, y));
                wire(rule, condition, "out", and, "a");
                wire(rule, next, "out", and, "b");
                next = and;
            }
            condition = next;
            y += 260;
        }
        wire(rule, condition, "out", result, "in");
        setOption(result, "duration", duration);
    }

    // ---- the montages ----

    /**
     * <b>One move, one clip, two windows</b> — see {@link AresMoves} for what the windows mean and where
     * their times come from.
     */
    private static String writeMoveMontage(String prefix, AresMoves.Move move, WitheredExample.Clips clips) {
        String ref = rooted(prefix + move.name() + "Clip", clips.require(move.clip(), move.name()));
        float duration = WitheredExample.durationOf(ref);
        List<NotifyEvent> notifies = new ArrayList<>();
        notifies.add(tagWindow(0f, Math.min(move.committedUntil(), duration), move.committedTag(),
                COMMITTED_TRACK));
        if (move.chainTag() != null) {
            float until = move.chainUntil() < 0f ? duration : Math.min(duration, move.chainUntil());
            notifies.add(tagWindow(move.chainFrom(), until - move.chainFrom(), move.chainTag(), CHAIN_TRACK));
        }
        Montage montage = new Montage(prefix + move.name(), Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT,
                        List.of(new MontageSegment(ref, 0f, duration)))),
                List.of(new MontageSection(Montage.DEFAULT_SECTION, 0f)),
                new MontageBlend(move.blendIn(), AlphaBlendOption.LINEAR, ""),
                new MontageBlend(MOVE_BLEND_OUT, AlphaBlendOption.CUBIC, ""),
                -1f, true, "", 0, numbered(notifies));
        return writeAsset(MontageResource.INSTANCE, prefix + move.name(), montage);
    }

    /**
     * Four sections, one per direction, in {@link AresMoves#DODGE_SECTIONS}'s order; each committed
     * until its travel is spent, so the rest — the body standing back up — can be walked out of.
     */
    private static String writeDodgeMontage(String prefix, WitheredExample.Clips clips) {
        List<MontageSegment> segments = new ArrayList<>();
        List<MontageSection> sections = new ArrayList<>();
        List<NotifyEvent> notifies = new ArrayList<>();
        float at = 0f;
        for (int i = 0; i < AresMoves.DODGE_SECTIONS.size(); i++) {
            String section = AresMoves.DODGE_SECTIONS.get(i);
            String ref = rooted(prefix + DODGE + section,
                    clips.require(AresMoves.DODGE_CLIPS.get(i), DODGE + section));
            float duration = WitheredExample.durationOf(ref);
            segments.add(new MontageSegment(ref, at, duration));
            sections.add(new MontageSection(section, at));
            // one track is enough here: the sections follow one another, and so do their windows
            notifies.add(tagWindow(at, Math.min(AresMoves.DODGE_COMMITTED_UNTIL.get(i), duration),
                    AresMoves.DODGE_COMMITTED, COMMITTED_TRACK));
            at += duration;
        }
        Montage montage = new Montage(prefix + DODGE, Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, segments)), sections,
                new MontageBlend(DODGE_BLEND_IN, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(DODGE_BLEND_OUT, AlphaBlendOption.LINEAR, ""),
                -1f, true, "", 0, numbered(notifies));
        return writeAsset(MontageResource.INSTANCE, prefix + DODGE, montage);
    }

    /**
     * <b>Start, a loop that links to itself, and an end</b> — Unreal's way of holding a montage for
     * as long as something lasts. Releasing the key jumps to the end, which then plays out.
     */
    private static String writeBlockMontage(String prefix, WitheredExample.Clips clips) {
        String start = rooted(prefix + BLOCK + "Start", clips.require("block_start", BLOCK + " start"));
        String loop = rooted(prefix + BLOCK + "Loop", clips.require("block_loop", BLOCK + " loop"));
        String end = rooted(prefix + BLOCK + "End", clips.require("block_end", BLOCK + " end"));
        float startLength = WitheredExample.durationOf(start);
        float loopLength = WitheredExample.durationOf(loop);
        float endLength = WitheredExample.durationOf(end);
        List<MontageSegment> segments = List.of(
                new MontageSegment(start, 0f, startLength),
                new MontageSegment(loop, startLength, loopLength),
                new MontageSegment(end, startLength + loopLength, endLength));
        List<MontageSection> sections = List.of(
                new MontageSection(AresMoves.BLOCK_START, 0f, AresMoves.BLOCK_LOOP),
                new MontageSection(AresMoves.BLOCK_LOOP, startLength, AresMoves.BLOCK_LOOP),
                new MontageSection(AresMoves.BLOCK_END, startLength + loopLength));
        List<NotifyEvent> notifies = List.of(tagWindow(0f, Math.min(AresMoves.PARRY_SECONDS, startLength),
                AresMoves.PARRY, COMMITTED_TRACK));
        Montage montage = new Montage(prefix + BLOCK, Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, segments)), sections,
                new MontageBlend(BLOCK_BLEND, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(BLOCK_BLEND, AlphaBlendOption.LINEAR, ""),
                -1f, true, "", 0, numbered(notifies));
        return writeAsset(MontageResource.INSTANCE, prefix + BLOCK, montage);
    }

    /**
     * <b>The clip as an editable copy that offers root motion</b> — whether or not its root travels.
     *
     * <p>{@link CharacterExample#offeringRootMotion} leaves a clip with no travel where it is; this one
     * does not, because every move here should <b>own the body</b> while it plays: a lunge carries it,
     * and a stance that goes nowhere — the block, the small laser — holds it where it stands against the
     * keys, as Unreal's root-motion montage of an in-place sequence does.
     */
    private static String rooted(String assetName, String ref) {
        Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, ref);
        if (clip == null || clip.enableRootMotion()) {
            return ref;
        }
        return writeAsset(ClipResource.INSTANCE, assetName, clip.withRootMotionEnabled(true));
    }

    private static NotifyEvent tagWindow(float start, float length, String tag, int track) {
        return NotifyEvent.state(0, start, Math.max(0.05f, length), track, new TagWindowNotify(GameplayTag.of(tag)));
    }

    /** Ids 1..n in list order — unique within the montage, which is all a notify's id promises. */
    private static NotifyEvent[] numbered(List<NotifyEvent> notifies) {
        NotifyEvent[] out = new NotifyEvent[notifies.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = notifies.get(i).withId(i + 1);
        }
        return out;
    }

    // ---- the abilities ----

    private static String writeAbility(String name, CompoundTag graph, AbilitySettings settings) {
        // ⚠️ Through AbilityCodec: an es_ability's payload wraps its graph so the gates sit beside it
        return writeAsset(AbilityResource.INSTANCE, name, AbilityCodec.write(AbilityDef.of("", graph, settings)));
    }

    /**
     * <b>A row of the table as an ability's gates</b>: started by its event; refused while another move
     * waits ({@link AresMoves#QUEUED}) and while its own committed part plays, so pressing it again
     * restarts it only once the swing is spent; and whatever the row requires or refuses on top.
     */
    private static AbilitySettings moveSettings(AresMoves.Move move) {
        List<String> refuses = new ArrayList<>(List.of(AresMoves.QUEUED, move.committedTag()));
        refuses.addAll(move.refuses());
        List<String> owned = new ArrayList<>(List.of(AresMoves.ACTING));
        if (move.flies()) {
            owned.add(AresMoves.FLYING);
        }
        return new AbilitySettings(
                GameplayTagContainer.ofNames(List.of(move.abilityTag())),
                new GameplayTagRequirements(GameplayTagContainer.ofNames(move.requires()),
                        GameplayTagContainer.ofNames(refuses), null),
                GameplayTagContainer.ofNames(owned),
                null, null, "", "", null,
                List.of(AbilityTrigger.onEvent(move.event())),
                net(move.restarts()));
    }

    /**
     * The dodge cuts an attack — its activation cancels every attack ability, waiting or playing — and
     * waits for a skill ({@link AresMoves#SKILL_COMMITTED}). It is not refused by a waiting move: it is
     * how a player takes back a press they regret.
     */
    private static AbilitySettings dodgeSettings() {
        return new AbilitySettings(
                GameplayTagContainer.ofNames(List.of(AresMoves.DODGE_ABILITY)),
                new GameplayTagRequirements(new GameplayTagContainer(),
                        GameplayTagContainer.ofNames(List.of(AresMoves.DODGE_COMMITTED)), null),
                GameplayTagContainer.ofNames(List.of(AresMoves.ACTING)),
                GameplayTagContainer.ofNames(List.of(AresMoves.ATTACK_ABILITY)),
                null, "", "", null,
                List.of(AbilityTrigger.onEvent(AresMoves.DODGE)),
                net(true));
    }

    /** The block cuts an attack as the dodge does, and holds {@link AresMoves#BLOCKING} for as long as it is up. */
    private static AbilitySettings blockSettings() {
        return new AbilitySettings(
                GameplayTagContainer.ofNames(List.of(AresMoves.BLOCK_ABILITY)),
                null,
                GameplayTagContainer.ofNames(List.of(AresMoves.ACTING, AresMoves.BLOCKING)),
                GameplayTagContainer.ofNames(List.of(AresMoves.ATTACK_ABILITY)),
                null, "", "", null, null, net(false));
    }

    /** Unreal's defaults — predicted on the owner's client — with only the retrigger switch chosen. */
    private static AbilityNetSettings net(boolean restarts) {
        return new AbilityNetSettings(NetExecutionPolicy.LOCAL_PREDICTED, NetSecurityPolicy.CLIENT_OR_SERVER,
                true, restarts, false);
    }

    /**
     * <b>What every move does</b> — the same graph for all of them; what makes each one itself is the
     * montage it names and the gates beside it.
     *
     * <pre>
     * Activate ─► Sequence
     *   ├─► Add Loose Tag(queued) ─► queued = true ─► Wait Tag Removed(committed)
     *   │     ─► Remove Loose Tag(queued) ─► queued = false ─► Commit ─► [Queue Next Mode(flying)]
     *   │     ─► Play Montage And Wait ─► On Completed / On Interrupted ─► End Ability
     *   └─► Wait Tag Added(my committed) ─► Wait Tag Removed(my committed)
     *         ─► Wait Gameplay Event(move) ─► Branch(my montage playing) ─► End Ability
     * On End ─► Sequence
     *   ├─► Branch(queued) ─► Remove Loose Tag(queued)
     *   └─► [Branch(flying count &lt; 2) ─► Queue Next Mode(falling)]
     * </pre>
     *
     * <p>⚠️ <b>End on Completed, not on Blend Out.</b> Ending on the blend-out stops the montage as the
     * ability ends — which counts as cutting it, and a cut montage closes its windows at once — so a
     * heavy's window for the third attack would shut the moment its fade began.
     *
     * <p>⚠️ <b>The flight is landed by the last flier out</b>: a move that follows a flying one starts
     * before the first one ends (its play is what interrupts it), so the first one's end sees two
     * holders of {@link AresMoves#FLYING} and leaves the mode alone.
     *
     * @param waitFor the committed tag this move waits behind — {@link AresMoves#COMMITTED} for a move,
     *                {@link AresMoves#SKILL_COMMITTED} for the dodge, which cuts attacks instead
     * @param dodge   whether the section comes from the triggering event's magnitude
     */
    private static CompoundTag moveGraph(String montageRef, String committedTag, String waitFor,
                                         boolean flies, boolean dodge) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        var queued = (VariableDeclarationModelBase) model.createVariable(QUEUED_VAR, Boolean.class, false,
                VariableKind.LOCAL);

        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel fork = sequence(model, activate, "next", 240, 0);

        NodeModel play = InputExample.montageNode(model, EsAbilityTaskNodes.PlayMontageAndWait.class,
                montageRef, 2640, 0);
        NodeModel ready = waitBehind(model, fork, waitFor, 480, 0);
        if (flies) {
            NodeModel fly = addNode(model, com.lowdragmc.entitystudio.runtime.script.EsMovementNodes.QueueNextMode.class,
                    new Vector2f(2400, 0));
            setInputConstant(fly, "mode", MovementModes.FLYING);
            wire(model, ready, "trueExec", fly, "trigger");
            wire(model, fly, "next", play, "trigger");
        } else {
            wire(model, ready, "trueExec", play, "trigger");
        }
        if (dodge) {
            wire(model, dodgeSection(model, 2160, 360), "out", play, "startingSection");
        }
        wire(model, play, "onCompleted", addNode(model, EsAbilityGraphNodes.EndSelf.class,
                new Vector2f(2960, -120)), "trigger");
        wire(model, play, "onInterrupted", addNode(model, EsAbilityGraphNodes.EndSelf.class,
                new Vector2f(2960, 120)), "trigger");

        // Moving walks out of the recovery: the event comes every frame the move keys are held.
        // ⚠️ Armed only once this move's own committed window has OPENED AND CLOSED. Asking "playing and
        // not committed" instead is true for the one frame between the play and its first step, when
        // the window has not opened yet — and a dodge is pressed with a direction held, so it ended
        // itself on that frame, every time
        NodeModel opened = addNode(model, EsAbilityTaskNodes.WaitTagAdded.class, new Vector2f(480, 600));
        setInputConstant(opened, EsAbilityTaskNodes.WaitTagAdded.TAG_PIN, committedTag);
        wire(model, fork, PortIds.out(2), opened, "trigger");
        NodeModel spent = addNode(model, EsAbilityTaskNodes.WaitTagRemoved.class, new Vector2f(720, 600));
        setInputConstant(spent, EsAbilityTaskNodes.WaitTagRemoved.TAG_PIN, committedTag);
        wire(model, opened, "added", spent, "trigger");
        NodeModel asked = addNode(model, EsAbilityTaskNodes.WaitGameplayEvent.class, new Vector2f(960, 600));
        setInputConstant(asked, EsAbilityTaskNodes.WaitGameplayEvent.TAG_PIN, AresMoves.MOVE);
        setInputConstant(asked, "onlyTriggerOnce", true);
        wire(model, spent, "removed", asked, "trigger");
        NodeModel playing = InputExample.montageNode(model, EsMontageNodes.MontageIsPlaying.class,
                montageRef, 960, 780);
        NodeModel walkOut = addNode(model, BranchNode.class, new Vector2f(1200, 600));
        wire(model, asked, "received", walkOut, "in");
        wire(model, playing, "playing", walkOut, "cond");
        wire(model, walkOut, "trueExec", addNode(model, EsAbilityGraphNodes.EndSelf.class,
                new Vector2f(1440, 600)), "trigger");

        onEnd(model, queued, flies, 1200);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>The block</b>: up while the key is held, down when it is let go.
     *
     * <pre>
     * Activate ─► Sequence
     *   ├─► (wait behind a skill, as the dodge does) ─► Play Montage And Wait(start → loop …) ─► End
     *   └─► Wait Input Release ─► Branch(block playing) ─► Jump To Section(end)
     *                                             └ no ─► Cancel Ability
     * </pre>
     *
     * <p>⭐ Why this one is started by its input id and not by an event: {@code Wait Input Release} is
     * told on the server as well, so the server's copy jumps to the end at the same moment and everybody
     * watching sees her lower it. An event is heard only where it is sent.
     */
    private static CompoundTag blockGraph(String montageRef) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        var queued = (VariableDeclarationModelBase) model.createVariable(QUEUED_VAR, Boolean.class, false,
                VariableKind.LOCAL);

        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel fork = sequence(model, activate, "next", 240, 0);
        NodeModel ready = waitBehind(model, fork, AresMoves.SKILL_COMMITTED, 480, 0);
        NodeModel play = InputExample.montageNode(model, EsAbilityTaskNodes.PlayMontageAndWait.class,
                montageRef, 2400, 0);
        wire(model, ready, "trueExec", play, "trigger");
        wire(model, play, "onCompleted", addNode(model, EsAbilityGraphNodes.EndSelf.class,
                new Vector2f(2720, -120)), "trigger");
        wire(model, play, "onInterrupted", addNode(model, EsAbilityGraphNodes.EndSelf.class,
                new Vector2f(2720, 120)), "trigger");

        NodeModel released = addNode(model, EsAbilityTaskNodes.WaitInputRelease.class, new Vector2f(480, 600));
        setInputConstant(released, "testAlreadyReleased", true);
        wire(model, fork, PortIds.out(2), released, "trigger");
        NodeModel up = InputExample.montageNode(model, EsMontageNodes.MontageIsPlaying.class, montageRef, 480, 780);
        NodeModel lowering = addNode(model, BranchNode.class, new Vector2f(760, 600));
        wire(model, released, "onRelease", lowering, "in");
        wire(model, up, "playing", lowering, "cond");
        NodeModel lower = InputExample.montageNode(model, EsMontageNodes.MontageJumpToSection.class,
                montageRef, 1040, 560);
        setInputConstant(lower, "section", AresMoves.BLOCK_END);
        wire(model, lowering, "trueExec", lower, "trigger");
        // let go before it was ever raised — still waiting behind a skill: there is nothing to lower
        wire(model, lowering, "falseExec", addNode(model, EsAbilityGraphNodes.CancelSelf.class,
                new Vector2f(1040, 720)), "trigger");

        onEnd(model, queued, false, 1200);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * {@code Add Loose Tag(queued) → queued = true → Wait Tag Removed(waitFor) → Remove Loose Tag(queued)
     * → queued = false → Commit → Branch(committed)} — the returned branch's true side goes on to play,
     * its false side cancels: a cost or a cooldown that has gone since the press refuses it here.
     */
    private static NodeModel waitBehind(CustomGraphModelImpl model, NodeModel fork, String waitFor, float x, float y) {
        NodeModel hold = looseTag(model, EsTagNodes.AddLooseTag.class, AresMoves.QUEUED, x, y);
        wire(model, fork, PortIds.out(1), hold, "trigger");
        NodeModel mark = setQueued(model, hold, true, x + 240, y);
        NodeModel wait = addNode(model, EsAbilityTaskNodes.WaitTagRemoved.class, new Vector2f(x + 480, y));
        setInputConstant(wait, EsAbilityTaskNodes.WaitTagRemoved.TAG_PIN, waitFor);
        wire(model, mark, "next", wait, "trigger");
        NodeModel release = looseTag(model, EsTagNodes.RemoveLooseTag.class, AresMoves.QUEUED, x + 720, y);
        wire(model, wait, "removed", release, "trigger");
        NodeModel unmark = setQueued(model, release, false, x + 960, y);
        NodeModel commit = addNode(model, EsAbilityGraphNodes.Commit.class, new Vector2f(x + 1200, y));
        wire(model, unmark, "next", commit, "trigger");
        NodeModel paid = addNode(model, BranchNode.class, new Vector2f(x + 1440, y));
        wire(model, commit, "next", paid, "in");
        wire(model, commit, "committed", paid, "cond");
        wire(model, paid, "falseExec", addNode(model, EsAbilityGraphNodes.CancelSelf.class,
                new Vector2f(x + 1680, y + 160)), "trigger");
        return paid;
    }

    /**
     * {@code On End}: hand back {@link AresMoves#QUEUED} if the run still held it — cancelled while it
     * waited — and, for a flier, land unless another flier is still up.
     */
    private static void onEnd(CustomGraphModelImpl model, VariableDeclarationModelBase queued,
                              boolean flies, float y) {
        NodeModel ended = addNode(model, EsAbilityGraphNodes.OnEnd.class, new Vector2f(0, y));
        NodeModel after = sequence(model, ended, "next", 240, y);
        NodeModel stillHeld = addNode(model, BranchNode.class, new Vector2f(480, y));
        wire(model, after, PortIds.out(1), stillHeld, "in");
        var held = model.createVariableNode(queued, new Vector2f(240, y + 160), null, null);
        model.createWire(port(stillHeld, "cond", true), held.getOutputPort());
        wire(model, stillHeld, "trueExec", looseTag(model, EsTagNodes.RemoveLooseTag.class, AresMoves.QUEUED,
                720, y), "trigger");
        if (flies) {
            NodeModel fliers = addNode(model, EsTagNodes.GetTagCount.class, new Vector2f(240, y + 320));
            setInputConstant(fliers, EsTagNodes.TAG_PIN, AresMoves.FLYING);
            NodeModel alone = addNode(model, LessThanNode.class, new Vector2f(480, y + 320));
            wire(model, fliers, "count", alone, "a");
            // fewer than two: this run's own is the only one left
            setInputConstant(alone, "b", 1.5f);
            NodeModel last = addNode(model, BranchNode.class, new Vector2f(720, y + 240));
            wire(model, after, PortIds.out(2), last, "in");
            wire(model, alone, "out", last, "cond");
            NodeModel land = addNode(model, com.lowdragmc.entitystudio.runtime.script.EsMovementNodes.QueueNextMode.class,
                    new Vector2f(960, y + 240));
            setInputConstant(land, "mode", MovementModes.FALLING);
            wire(model, last, "trueExec", land, "trigger");
        }
    }

    /**
     * The dodge's section from its event's magnitude — 0 forward, 1 back, 2 left, 3 right — as three
     * {@code Select}s: {@code m < 0.5 ? F : m < 1.5 ? B : m < 2.5 ? L : R}.
     */
    private static NodeModel dodgeSection(CustomGraphModelImpl model, float x, float y) {
        NodeModel event = addNode(model, EsAbilityGraphNodes.GetTriggeringEvent.class, new Vector2f(x - 480, y));
        NodeModel chosen = null;
        for (int i = AresMoves.DODGE_SECTIONS.size() - 2; i >= 0; i--) {
            NodeModel below = addNode(model, LessThanNode.class, new Vector2f(x - 240, y + i * 120));
            wire(model, event, "magnitude", below, "a");
            setInputConstant(below, "b", i + 0.5f);
            NodeModel select = addNode(model, SelectNode.class, new Vector2f(x, y + i * 120));
            setOption(select, "type", TypeHandles.STRING.getIdentification());
            wire(model, below, "out", select, "cond");
            setInputConstant(select, "ifTrue", AresMoves.DODGE_SECTIONS.get(i));
            if (chosen == null) {
                setInputConstant(select, "ifFalse", AresMoves.DODGE_SECTIONS.get(i + 1));
            } else {
                wire(model, chosen, "out", select, "ifFalse");
            }
            chosen = select;
        }
        return chosen;
    }

    private static NodeModel sequence(CustomGraphModelImpl model, NodeModel from, String port, float x, float y) {
        NodeModel sequence = addNode(model, SequenceNode.class, new Vector2f(x, y));
        setOption(sequence, "outputs", 2);
        wire(model, from, port, sequence, "in");
        return sequence;
    }

    private static NodeModel looseTag(CustomGraphModelImpl model,
                                      Class<? extends com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node> type,
                                      String tag, float x, float y) {
        NodeModel node = addNode(model, type, new Vector2f(x, y));
        setInputConstant(node, EsTagNodes.TAG_PIN, tag);
        return node;
    }

    /** {@code queued = value}, with the value a {@code Not} of its opposite — the graph's way of writing a bool literal. */
    private static NodeModel setQueued(CustomGraphModelImpl model, NodeModel from, boolean value, float x, float y) {
        NodeModel literal = addNode(model, NotNode.class, new Vector2f(x, y + 140));
        setInputConstant(literal, "in", !value);
        NodeModel set = addNode(model, SetVarNode.class, new Vector2f(x, y));
        setOption(set, "varName", QUEUED_VAR);
        wire(model, literal, "out", set, "value");
        wire(model, from, "next", set, "trigger");
        return set;
    }

    // ---- the prefab ----

    private static ESObject buildPrefab(String name, SourceModel source, String blueprintRef, String setRef,
                                        AresWitherQueenInput.Built input) {
        ESObject root = PrefabBuilder.instantiate(new ESObject(name), source);
        if (root == null) {
            throw new IllegalStateException("the importer produced nothing for " + source.fileName());
        }
        root.setParent(null, false);

        AnimationComponent imported = root.getComponent(AnimationComponent.class);
        AnimationBlueprintComponent graph = new AnimationBlueprintComponent();
        if (imported != null) {
            graph.setSkeletonRef(imported.skeletonRef());
            graph.copyRigFrom(imported);
            root.removeComponent(imported);
        }
        graph.setBlueprintRef(blueprintRef);
        // the server poses the body while a move plays, so that the blows can be given volumes on
        // the rig's joints later and find them where the animation put them
        graph.setServerPoseEvaluation(ServerPoseEvaluation.WHILE_MONTAGE_PLAYING);
        root.addComponent(graph);

        AbilitySystemComponent abilities = new AbilitySystemComponent();
        abilities.setAbilitySetRefs(List.of(setRef));
        root.addComponent(abilities);

        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.settings().characterMovement().maxSpeed = WALK_SPEED;
        mover.settings().characterMovement().jumpUpwardsSpeed = WitheredExample.JUMP_VELOCITY;
        // the withered character's reason: a chain started facing the wrong way can still be turned
        // toward the camera while its swings carry the body
        mover.settings().characterMovement().allowTurnDuringRootMotion = true;
        root.addComponent(mover);

        PlayerInputComponent playerInput = new PlayerInputComponent();
        // the body faces the camera, so the angle between that and where she walks is the four-way axis
        playerInput.setOrientRotationToMovement(false);
        root.addComponent(playerInput);
        root.addComponent(new ControllerComponent());
        // ⚠️ Also what Play Montage And Wait's pins are delivered through: without a script on the body a
        // move would play and never hear that it ended
        ScriptComponent script = new ScriptComponent();
        script.setScriptRef(input.scriptRef());
        root.addComponent(script);
        InputContextComponent controls = new InputContextComponent();
        controls.setContextRef(input.contextRef());
        root.addComponent(controls);

        ESObject boom = new ESObject("CameraBoom");
        SpringArmComponent arm = new SpringArmComponent();
        arm.targetArmLength = WitheredExample.CAMERA_DISTANCE;
        arm.socketOffset.set(WitheredExample.CAMERA_SIDE, WitheredExample.CAMERA_HEIGHT, 0f);
        arm.positionLagSpeed = WitheredExample.CAMERA_POSITION_LAG;
        boom.addComponent(arm);
        ESObject lens = new ESObject("FollowCamera");
        lens.addComponent(new CameraComponent());
        boom.addChild(lens);
        root.addChild(boom);
        return root;
    }
}
