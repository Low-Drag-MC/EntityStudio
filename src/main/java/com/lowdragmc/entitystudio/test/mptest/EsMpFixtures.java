package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.uitest.mp.MpInputAssets;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.*;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.montage.*;
import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.navigation.NavCapabilities;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.gui.editor.example.InputExample;
import com.lowdragmc.entitystudio.gui.editor.example.PerceptionExample;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.ai.AIMoveToTask;
import com.lowdragmc.entitystudio.runtime.animation.MontageEvents;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.asset.ClipCodec;
import com.lowdragmc.entitystudio.runtime.asset.MontageCodec;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.input.BuiltinInputs;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.RigidBodyInteraction;
import com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import com.lowdragmc.entitystudio.runtime.notify.MontageNotifyWindow;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabBaker;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceRecord;
import com.lowdragmc.entitystudio.runtime.script.*;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers;
import com.lowdragmc.entitystudio.test.gametest.SaddleComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.blueprint.nodes.string.TrimNode;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.LDLib2;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableScope;
import java.io.File;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.neoforged.fml.loading.FMLEnvironment;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * The prefabs the multi-process scenarios run against, authored into whichever process asks.
 *
 * <p>Each of the three processes in a {@code runMpTest} gets its own {@code runs/<name>} directory, and they all
 * start empty: no asset library, no prefabs, no editor layout. Two ways to give them the prefab:
 *
 * <ol>
 *   <li>Copy this machine's library into the run directories. Rejected: the solo suite already leans on
 *       {@code runs/client/ldlib2}, a folder in nobody else's clone, and eight scenarios were once green only because
 *       of an editor layout file that was not in the repository. A second suite built that way would be a second
 *       thing that passes here and nowhere else.</li>
 *   <li>Author it, in code, in every process: this class. The tree is a handful of components and no geometry, so
 *       it comes out byte-identical on all three sides. It goes through {@link PrefabLoader#write}, so each side loads
 *       a real {@code .esprefab} file resolved through the real mapping, not an in-memory library like the one the
 *       GameTests install, which would route around the distribution question a dedicated server exists to ask.</li>
 * </ol>
 *
 * <p>Deliberately no mesh, no skeleton and no animation graph. Those need a {@code .glb}, a binary nobody has checked
 * in and a second, much larger distribution problem ({@code ESAssets.forServer}: geometry is client-only by design,
 * prefab files are not). What is under test is where a body points, and a player's vanilla model is turned by
 * {@code yBodyRot}, which our mover writes, so the visible evidence needs no assets at all.
 *
 * <p>The facing rule is authored, not set at runtime: {@code player_input}'s {@code orientRotationToMovement} is
 * persisted with the component, so two prefabs that differ only in that flag is how a scenario switches control
 * schemes, and every process reads the same prefab rather than trusting a runtime write to have reached each of them.
 */
public final class EsMpFixtures {

    /**
     * Welded to the camera: the body never lags the look, so pressing A is a pure sideways step and
     * the strafe axis of a 2D blend space is fully reachable.
     */
    public static final ResourceLocation STRAFE_LOCKED = PrefabLoader.defaultId("mp_strafe_locked");

    /** Free: the body always turns to face where it is travelling, so pressing A turns the body. */
    public static final ResourceLocation STRAFE_FREE = PrefabLoader.defaultId("mp_strafe_free");

    /**
     * {@link #STRAFE_LOCKED} with one jump in the air — written into the prefab, so both ends
     * predict the same double jump, for the reason the class note gives.
     */
    public static final ResourceLocation DOUBLE_JUMP = PrefabLoader.defaultId("mp_double_jump");

    /** {@link #STRAFE_LOCKED} with its mover's physics backend on (doc 61). */
    public static final ResourceLocation PHYSICS_BODY = PrefabLoader.defaultId("mp_physics_body");

    /** The mount id the scenarios attach under. */
    public static final String MOUNT = "control";

    private EsMpFixtures() {}

    /**
     * Writes every fixture prefab into this process's library, replacing what is there. Unconditionally, not "if
     * absent": a run inherits the previous run's {@code runs/mpClientA} directory, so an id that already exists is a
     * file written by an older version of this class, and keeping it is how a scenario ends up asserting against last
     * week's tree.
     */
    public static void install() {
        write(STRAFE_LOCKED, false);
        write(STRAFE_FREE, true);
        write(DOUBLE_JUMP, false, 1);
        write(PHYSICS_BODY, false, 0, true);
        writeHighCollider();
        writeLitBlade();
        writeScriptRole();
        writeScriptRpc();
        writeScriptVariables();
        writeScriptMontage();
        writeSuggestFlight();
        writeTags();
        writeNested();
        writeAbilityNet();
        writeNavFollower();
        writeWatcher();
        writeRigidCrate();
        writeRidingCar();
    }

    // ---- a body a player rides and steers (doc 80 §4.1) ----

    /**
     * A body two can ride, the first steering ({@code SaddleComponent}'s rules), moved by a mover its driver's keys
     * steer: the controls of {@link #STRAFE_LOCKED}, read from whoever steers it. It faces its driver's look.
     */
    public static final ResourceLocation RIDING_CAR = PrefabLoader.defaultId("mp_riding_car");

    private static void writeRidingCar() {
        SaddleComponent.register();
        ESObject root = new ESObject("Car");
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(new PlayerInputComponent());
        root.addComponent(new ControllerComponent());
        var input = clientInputAssets();
        var script = new ScriptComponent();
        var controls = new InputContextComponent();
        if (input != null) {
            script.setScriptRef(input.scriptRef());
            controls.setContextRef(input.contextRef());
        }
        root.addComponent(script);
        root.addComponent(controls);
        root.addComponent(new SaddleComponent());
        if (!PrefabLoader.write(RIDING_CAR, root)) {
            throw new IllegalStateException("could not write the fixture prefab " + RIDING_CAR);
        }
    }

    // ---- a crate that is a rigid body (doc 56 §21.7) ----

    /** A block-wide Physics Actor box on the root's feet, and the root's rigid body: the entity goes where it goes. */
    public static final ResourceLocation RIGID_CRATE = PrefabLoader.defaultId("mp_rigid_crate");

    private static void writeRigidCrate() {
        ESObject root = new ESObject("Crate");
        ColliderComponent box = new ColliderComponent();
        box.shape().kind = EsShape.Kind.BOX;
        box.shape().halfExtents.set(0.5f, 0.5f, 0.5f);
        box.offset().set(0f, 0.5f, 0f);
        box.setProfile(CollisionProfiles.PHYSICS_ACTOR);
        root.addComponent(box);
        root.addComponent(new RigidBodyComponent());
        if (!PrefabLoader.write(RIGID_CRATE, root)) {
            throw new IllegalStateException("could not write the fixture prefab " + RIGID_CRATE);
        }
    }

    // ---- a body that goes to what it perceives (doc 50 §6) ----

    /** The perception example's brain ({@code PerceptionExample.addBrain}) on a body with no model. */
    public static final ResourceLocation WATCHER = PrefabLoader.defaultId("mp_watcher");

    private static void writeWatcher() {
        File file = new File(LDLib2.getAssetsDir(), "ldlib2/resources/global/MpWatcherScript" + ScriptFile.EXTENSION);
        if (!ScriptFile.write(file, PerceptionExample.script())) {
            throw new IllegalStateException("could not write the watcher's script into " + file);
        }
        String ref = ScriptFile.refFor(file);
        if (ref == null) {
            throw new IllegalStateException(file + " is not under the assets directory");
        }
        String treeType = StateTreeCodec.TYPE;
        File treeFile = new File(LDLib2.getAssetsDir(), "ldlib2/resources/global/MpWatcherTree." + treeType + ".nbt");
        if (!AssetFile.write(treeFile, treeType, PerceptionExample.tree())) {
            throw new IllegalStateException("could not write the watcher's state tree into " + treeFile);
        }
        String treeRef = AssetFile.refFor(treeFile);
        if (treeRef == null) {
            throw new IllegalStateException(treeFile + " is not under the assets directory");
        }
        ESObject built = new ESObject("Watcher");
        PerceptionExample.addBrain(built, ref, treeRef);
        // ids derived from names, not random: each side writes its own copy of this prefab, and the debugger names a
        // component to the server by its object's id and its own
        CompoundTag saved = built.serialize();
        saved.remove("uuid");
        ListTag components = saved.getList("components", Tag.TAG_COMPOUND);
        for (int i = 0; i < components.size(); i++) {
            components.getCompound(i).remove("id");
        }
        ESObject root = ESObject.deserialize(saved);
        if (!PrefabLoader.write(WATCHER, root)) {
            throw new IllegalStateException("could not write the fixture prefab " + WATCHER);
        }
    }

    // ---- a body that follows somebody over the obstacle course (doc 50 §5.11) ----

    /**
     * A follower — a mover, an AI controller, path following, a nav mover that opens doors — and the script
     * {@code MpNavCourseScenario} sends it after the driver with: {@link #navFollowerScript}.
     */
    public static final ResourceLocation NAV_FOLLOWER = PrefabLoader.defaultId("mp_nav_follower");

    /** The follower's script, at the same path on every side, as {@link #roleScriptFile} is. */
    private static File navFollowerScriptFile() {
        return new File(LDLib2.getAssetsDir(), "ldlib2/resources/global/MpNavFollowerScript" + ScriptFile.EXTENSION);
    }

    private static void writeNavFollower() {
        File file = navFollowerScriptFile();
        if (!ScriptFile.write(file, navFollowerScript())) {
            throw new IllegalStateException("could not write the follower's script into " + file);
        }
        String ref = ScriptFile.refFor(file);
        if (ref == null) {
            throw new IllegalStateException(file + " is not under the assets directory");
        }
        ESObject root = new ESObject("NavFollower");
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(new AIControllerComponent());
        root.addComponent(new PathFollowingComponent());
        var navMover = new NavMoverComponent();
        navMover.setCapability(NavCapabilities.OPEN_DOORS, true);
        root.addComponent(navMover);
        var script = new ScriptComponent();
        script.setScriptRef(ref);
        root.addComponent(script);
        if (!PrefabLoader.write(NAV_FOLLOWER, root)) {
            throw new IllegalStateException("could not write the fixture prefab " + NAV_FOLLOWER);
        }
    }

    /**
     * {@code follow(leader) → AI MoveTo(Target Actor = leader) → then = "then"; On Success → success; On Fail →
     * fail}. Called on the server's copy, a move is made and its end heard; on a client's, the node is the server's
     * alone: skipped, only Then.
     */
    private static CompoundTag navFollowerScript() {
        var graph = new EsScriptGraph();
        var model = graph.graphModel;
        var follow = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 0));
        GraphAuthoring.setOption(follow, "name", "follow");
        GraphAuthoring.setOption(
                follow,
                EventParams.OPTION,
                EventParams.write(List.of(new EventParams.Param("leader", TypeHandleHelpers.fromType(Entity.class)))));
        var move = GraphAuthoring.addFunction(model, AIMoveToTask.class, "aiMoveTo", new Vector2f(300, 0));
        GraphAuthoring.wire(model, follow, EventParams.portId(0), move, "targetActor");
        GraphAuthoring.wire(model, follow, "next", move, "trigger");
        var then = setVar(model, "then", literal(model, "then", 500, 150), "out", 700, 0);
        GraphAuthoring.wire(model, move, "next", then, "trigger");
        GraphAuthoring.wire(
                model, move, "onSuccess", setVar(model, "success", move, "movementResult", 700, 200), "trigger");
        GraphAuthoring.wire(model, move, "onFail", setVar(model, "fail", move, "movementResult", 700, 400), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- an ability system whose abilities run on both sides (doc 41 §17.10) ----

    /**
     * A body whose ability system is granted {@link MpAbilityNetScenario}'s Java abilities — one per
     * execution policy that runs on the client, and one a gate can refuse on the server alone.
     */
    public static final ResourceLocation ABILITY_NET = PrefabLoader.defaultId("mp_ability_net");

    private static void writeAbilityNet() {
        ESObject root = new ESObject("AbilityNet");
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(new PlayerInputComponent());
        var system = new AbilitySystemComponent();
        system.setAbilityRefs(MpAbilityNetScenario.ABILITIES);
        root.addComponent(system);
        if (!PrefabLoader.write(ABILITY_NET, root)) {
            throw new IllegalStateException("could not write the fixture prefab " + ABILITY_NET);
        }
    }

    // ---- a client asking to be put in a mode ----

    /**
     * A body whose controls, while space is held, also suggest {@code es:flying}: Unreal's
     * {@code SuggestedMovementMode}, which the player's own client fills in and the server simulates from. The stage is
     * survival, so the body may not fly, and the suggestion has to come to nothing on the server whatever the client
     * sends.
     */
    public static final ResourceLocation SUGGEST_FLIGHT = PrefabLoader.defaultId("mp_suggest_flight");

    private static void writeSuggestFlight() {
        File file =
                new File(LDLib2.getAssetsDir(), "ldlib2/resources/global/MpSuggestFlightInput" + ScriptFile.EXTENSION);
        if (!ScriptFile.write(file, suggestFlightScript())) {
            throw new IllegalStateException("could not write the suggesting script into " + file);
        }
        String ref = ScriptFile.refFor(file);
        if (ref == null) {
            throw new IllegalStateException(file + " is not under the assets directory");
        }
        ESObject root = new ESObject("SuggestFlight");
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(new PlayerInputComponent());
        root.addComponent(new ControllerComponent());
        var script = new ScriptComponent();
        script.setScriptRef(ref);
        root.addComponent(script);
        // the built-in controls, which put Jump on space
        root.addComponent(new InputContextComponent());
        if (!PrefabLoader.write(SUGGEST_FLIGHT, root)) {
            throw new IllegalStateException("could not write the fixture prefab " + SUGGEST_FLIGHT);
        }
        EntityStudio.LOGGER.info("[mptest] wrote {} with script {} ({})", SUGGEST_FLIGHT, ref, file);
    }

    /** {@code Jump.Triggered -> Set Character Input (Jump, Suggested Movement Mode = es:flying)}. */
    private static CompoundTag suggestFlightScript() {
        var graph = new EsScriptGraph();
        var model = graph.graphModel;
        var jump = GraphAuthoring.addNode(model, EsInputNodes.InputActionEvent.class, new Vector2f(0, 0));
        GraphAuthoring.setOption(jump, EsInputNodes.ACTION_OPTION, BuiltinInputs.JUMP);
        var set = GraphAuthoring.addMovementInput(
                model, new Vector2f(320, 0), CharacterIntentBlock.JUMP, CharacterIntentBlock.SUGGESTED_MOVEMENT_MODE);
        GraphAuthoring.setInputConstant(
                set,
                EsInputNodes.SetMovementInput.pinId(CharacterIntentBlock.SUGGESTED_MOVEMENT_MODE),
                MovementModes.FLYING);
        GraphAuthoring.wire(model, jump, "triggered", set, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- a prefab nested in another (doc 42) ----

    /** The prefab that is nested: one object carrying a renderer, whose morph weights replicate. */
    public static final ResourceLocation NESTED_PART = PrefabLoader.defaultId("mp_nested_part");
    /** The prefab holding it — what the scenario mounts. */
    public static final ResourceLocation NESTED_HOLDER = PrefabLoader.defaultId("mp_nested_holder");
    /** The morph weight the scenario sets on the nested renderer; no mesh is needed to carry one. */
    public static final String NESTED_SHAPE = "Smile";

    /**
     * The part's own id, and the occurrence's. Fixed: the nested object's id derives from both, and each
     * process writes its own copy of the files.
     */
    public static final UUID NESTED_PART_ROOT = UUID.fromString("5e1f0a2b-1c3d-4e5f-8a9b-0c1d2e3f4a5b");

    public static final UUID NESTED_INSTANCE = UUID.fromString("9a8b7c6d-5e4f-4a3b-9c2d-1e0f2a3b4c5d");

    /** The id the nested object answers to on every side that read the holder. */
    public static UUID nestedPlaced() {
        return PrefabBaker.xor(NESTED_INSTANCE, NESTED_PART_ROOT);
    }

    private static void writeNested() {
        ESObject part = new ESObject("Part");
        part.addComponent(new MeshRendererComponent());
        CompoundTag tag = part.serialize();
        tag.putString("uuid", NESTED_PART_ROOT.toString());
        if (!PrefabLoader.write(NESTED_PART, ESObject.deserialize(tag))) {
            throw new IllegalStateException("could not write the fixture prefab " + NESTED_PART);
        }

        // placed as the editor places one, under a fixed occurrence id, and saved as a record — so
        // what each side reads back is the holder's file plus the part's, baked by its own loader
        ESObject holder = new ESObject("NestedHolder");
        ESObject placed =
                new PrefabBaker(new PrefabLoader.Cache()).place(PrefabInstanceRecord.of(NESTED_PART, NESTED_INSTANCE));
        if (placed == null) {
            throw new IllegalStateException("the part did not place from " + PrefabLoader.fileFor(NESTED_PART));
        }
        holder.addChild(placed);
        if (!PrefabLoader.write(NESTED_HOLDER, holder)) {
            throw new IllegalStateException("could not write the fixture prefab " + NESTED_HOLDER);
        }
        EntityStudio.LOGGER.info("[mptest] wrote {} holding {} as {}", NESTED_HOLDER, NESTED_PART, nestedPlaced());
    }

    // ---- a montage, its clip, and a script that predicts it and asks the server ----

    /** A mover, the input binding, a graph-less animation component and {@link #montageScript}. */
    public static final ResourceLocation SCRIPT_MONTAGE = PrefabLoader.defaultId("mp_script_montage");
    /** How far {@link #lungeClip} carries the body in total, blocks along the model's +x. */
    public static final float LUNGE_DISTANCE = 4f;
    /**
     * How long the attack lasts.
     *
     * <p>Not one second, because of the harness rather than montages: a scenario's segments are barriers, so the
     * driver, the server and the watcher each look at this montage in turn. A one-second montage is over before the
     * third of them arrives, and every later check then reads "nothing is playing", which is indistinguishable from the
     * failures they exist to catch.
     *
     * <p>Six, but played straight through it is over at {@link #SECTION_C_AT}, three seconds, because {@code B} has no
     * next and blends out where {@code C} begins. The other three are {@code C}'s, time nothing spends unless the
     * server puts it there, so the copies have three whole seconds to be seen in {@code C}: robust rather than a race.
     *
     * <p>It also keeps {@code MpMontageScenario}'s travel bound honest. The clip carries {@link #LUNGE_DISTANCE} over
     * the whole length, two thirds of a block per second, and root motion only accrues over montage time actually
     * advanced; {@code A} ends exactly where {@code B} begins so nothing is skipped, and the sum comes to
     * {@code 0.667 × (seconds before the jump + 3)}.
     */
    public static final float ATTACK_SECONDS = 6f;
    /** Where {@code A} hands over to {@code B}: contiguously, so the hand-over skips no time. */
    private static final float SECTION_B_AT = 1.5f;
    /** Where {@code B} blends out, and so where {@link #UNREACHABLE_SECTION} begins. */
    private static final float SECTION_C_AT = 3f;
    /**
     * A section nothing links to, which is the point of it.
     *
     * <p>{@code A} names {@code B} as its next and {@code B} names nothing, so playback goes {@code A → B → end} at 3.0
     * and never enters {@code C} however long it runs. That makes "this copy is in C" a fact only the server can have
     * caused, which section {@code B} could not give {@code MpMontageScenario}: {@code currentSection()} is a function
     * of the playhead alone, so a copy predicting the attack walks into {@code B} on its own at the halfway mark, and
     * "followed the server into B" was satisfied by a client that had been told nothing at all.
     */
    public static final String UNREACHABLE_SECTION = "C";

    private static final String GLOBAL = "ldlib2/resources/global/";

    private static File asset(String name) {
        return new File(LDLib2.getAssetsDir(), GLOBAL + name);
    }

    private static final String ATTACK_FILE = "MpAttack.es_montage.nbt";

    /** The attack montage's reference in this process — what a request names it by. */
    public static String attackMontageRef() {
        return AssetFile.refFor(asset(ATTACK_FILE));
    }

    /** A clip whose root travels {@link #LUNGE_DISTANCE} blocks along +x, offered as root motion. */
    private static Clip lungeClip() {
        var travel = new Track(
                "root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, ATTACK_SECONDS}, new float[] {
                    0f, 0f, 0f, LUNGE_DISTANCE, 0f, 0f
                });
        return new Clip(
                        "MpLunge",
                        ATTACK_SECONDS,
                        false,
                        new Track[0],
                        Clip.NO_NOTIFIES,
                        new RootMotionTrack(travel, 1f))
                .withRootMotionEnabled(true);
    }

    /**
     * The attack. Three sections and a hit window:
     *
     * <pre>
     *   A @ 0.0  → B      the DamageWindow opens at 0.6 and closes at 1.2, both inside A
     *   B @ 1.5  → none   A hands over here, and B blends out where C begins
     *   C @ 3.0  → none   {@link #UNREACHABLE_SECTION}: nothing names it, so nothing reaches it
     * </pre>
     *
     * <p>A copy jumped into {@code C} plays all three of its seconds and blends out at the end of them.
     *
     * <p>{@code A → B} is contiguous on purpose. A hand-over that skipped time ({@code A} ending at 1.4 and {@code B}
     * beginning at 2.6, say) would carry the body over none of the gap, because root motion accrues per sub-step
     * advanced and a section hop advances nothing; the travel {@code MpMontageScenario} measures would quietly lose
     * more than a block.
     *
     * <p>{@code C} names nothing, and that is not a detail. Pointing {@code C} at {@code B}, so a jump into it carries
     * on rather than ending, runs into {@code MontageReplication}'s rule that skips a section jump when the local copy
     * has already moved on to the section the record's own link table says comes next
     * ({@code movedOnAsTheRecordExpects}, Unreal's "the client hasn't already jumped to another section"). Every copy
     * is in {@code B} from 1.5 s onward, so a record naming {@code C → B} would be discarded by exactly the copies the
     * scenario asks about, and the jump would silently never arrive. With no link the guard cannot fire.
     *
     * <p>The window sits inside {@code A}, before the hand-over, so it opens exactly once however the sections are
     * jumped about afterwards, which is what makes counting the times a script hears it meaningful.
     */
    private static Montage attackMontage(String clipRef) {
        var window = NotifyEvent.state(1, 0.6f, 0.6f, 0, new MontageNotifyWindow("DamageWindow"));
        return new Montage(
                "MpAttack",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(
                        MontageSlotTrack.DEFAULT_SLOT, List.of(new MontageSegment(clipRef, 0f, ATTACK_SECONDS)))),
                List.of(
                        new MontageSection("A", 0f, "B"),
                        new MontageSection("B", SECTION_B_AT),
                        new MontageSection(UNREACHABLE_SECTION, SECTION_C_AT)),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0.25f, AlphaBlendOption.LINEAR, ""),
                -1f,
                true,
                "",
                0,
                new NotifyEvent[] {window});
    }

    /**
     * Writes the clip, the montage and the script as files in every process, for the reason the class note gives for
     * prefabs: a shipped asset is a file each side reads for itself. The server reads these through its asset files
     * ({@code ESAssets.forServer}), a client through its library.
     */
    private static void writeScriptMontage() {
        File clipFile = asset("MpLunge.es_animation.nbt");
        if (!AssetFile.write(clipFile, "es_animation", ClipCodec.write(lungeClip()))) {
            throw new IllegalStateException("could not write the lunge clip into " + clipFile);
        }
        String clipRef = AssetFile.refFor(clipFile);
        File montageFile = asset(ATTACK_FILE);
        if (!AssetFile.write(montageFile, "es_montage", MontageCodec.write(attackMontage(clipRef)))) {
            throw new IllegalStateException("could not write the attack montage into " + montageFile);
        }
        String montageRef = attackMontageRef();
        File file = asset("MpMontageScript" + ScriptFile.EXTENSION);
        if (!ScriptFile.write(file, montageScript(montageRef))) {
            throw new IllegalStateException("could not write the montage script into " + file);
        }
        String ref = ScriptFile.refFor(file);
        ESObject root = new ESObject("ScriptMontage");
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(new PlayerInputComponent());
        root.addComponent(new ControllerComponent());
        // No blueprint and no skeleton: what plays here is the montage player alone, which is exactly what the server
        // has, and enough for a client to carry the body and hear the events. A graph would need a .glb (class note).
        root.addComponent(new AnimationBlueprintComponent());
        var script = new ScriptComponent();
        script.setScriptRef(ref);
        root.addComponent(script);
        if (!PrefabLoader.write(SCRIPT_MONTAGE, root)) {
            throw new IllegalStateException("could not write the fixture prefab " + SCRIPT_MONTAGE);
        }
        EntityStudio.LOGGER.info("[mptest] wrote {} with script {} and montage {}", SCRIPT_MONTAGE, ref, montageRef);
    }

    /**
     * The predicted attack, the way doc 24 §4.5 says an author writes it:
     * <pre>
     * Begin Play → Branch(Is Locally Controlled)
     *   true → Play Montage(attack) → Nbt Set("key", key) → Call Server RPC "attack" → sent = sent
     * Server RPC "attack" → Nbt Get("key") → Play Montage(attack, that key) → served = instanceId
     * On Montage Started      → started = montage
     * On Montage Notify Begin → window  = name  → windows = windows + 1
     * On Montage Ended        → ended   = "yes"
     * </pre>
     *
     * <p>Only the copy that owns the entity takes the true exit, so the server does not predict and
     * the watcher does not either: what reaches the watcher is the server's replicated record.
     *
     * <p>{@code windows} counts, {@code window} only remembers. Every other variable here is a last value, right for
     * "which montage started" and wrong for "did the window open": a notify that fired four times leaves
     * {@code window} reading {@code "DamageWindow"} exactly as one that fired once, so a dispatch that ran the queue
     * twice a tick, or a prediction and a record that both delivered it, would be invisible. The counter is the
     * {@code AddNode} idiom {@link #rpcScript} counts its calls with.
     */
    private static CompoundTag montageScript(String montageRef) {
        var graph = new EsScriptGraph();
        var model = graph.graphModel;
        var begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        var owned = GraphAuthoring.addFunction(model, ScriptContext.class, "isLocallyControlled", new Vector2f(0, 120));
        var branch = GraphAuthoring.addNode(model, BranchNode.class, new Vector2f(200, 0));
        GraphAuthoring.wire(model, begin, "next", branch, "in");
        GraphAuthoring.wire(model, owned, MemberNodes.RESULT, branch, "cond");

        var play = ESGameTestHelpers.playMontage(model, 400, 0);
        GraphAuthoring.setInputConstant(play, "montageToPlay", montageRef);
        GraphAuthoring.wire(model, branch, "trueExec", play, "trigger");
        // The entry first: a call node's argument pins are the entry's declaration, mirrored, so one built after its
        // caller would leave it with nothing to wire.
        var attack = GraphAuthoring.addNode(model, EsScriptNodes.ServerRpc.class, new Vector2f(0, 400));
        GraphAuthoring.setOption(attack, "name", "attack");
        GraphAuthoring.setOption(
                attack, EventParams.OPTION, EventParams.write(List.of(new EventParams.Param("key", TypeHandles.INT))));
        String keyPin = EventParams.portId(0);

        var call = GraphAuthoring.addNode(model, EsScriptNodes.CallServerRpc.class, new Vector2f(800, 0));
        GraphAuthoring.setOption(call, "name", "attack");
        GraphAuthoring.wire(model, play, "next", call, "trigger");
        GraphAuthoring.wire(model, ESGameTestHelpers.played(model, play, "key"), MemberNodes.VALUE, call, keyPin);
        var setSent = setVar(model, "sent", call, "sent", 1000, 0);
        GraphAuthoring.wire(model, call, "next", setSent, "trigger");

        var serve = ESGameTestHelpers.playMontage(model, 400, 400);
        GraphAuthoring.setInputConstant(serve, "montageToPlay", montageRef);
        GraphAuthoring.wire(model, attack, "next", serve, "trigger");
        GraphAuthoring.wire(model, attack, keyPin, serve, "predictionKey");
        var setServed = setVar(
                model, "served", ESGameTestHelpers.played(model, serve, "instanceId"), MemberNodes.VALUE, 700, 400);
        GraphAuthoring.wire(model, serve, "next", setServed, "trigger");

        var started = GraphAuthoring.addEvent(model, MontageEvents.STARTED, new Vector2f(0, 700));
        var setStarted = setVar(model, "started", started, "montage", 300, 700);
        GraphAuthoring.wire(model, started, "next", setStarted, "trigger");
        var window = GraphAuthoring.addEvent(model, MontageEvents.NOTIFY_BEGIN, new Vector2f(0, 850));
        var setWindow = setVar(model, "window", window, "name", 300, 850);
        GraphAuthoring.wire(model, window, "next", setWindow, "trigger");
        var windows =
                (VariableDeclarationModelBase) model.createVariable("windows", float.class, 0f, VariableKind.LOCAL);
        var readWindows = model.createVariableNode(windows, new Vector2f(300, 950), null, null);
        var addWindow = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(500, 950));
        model.createWire(GraphAuthoring.port(addWindow, PortIds.in(1), true), readWindows.getOutputPort());
        GraphAuthoring.setInputConstant(addWindow, PortIds.in(2), 1f);
        var setWindows = setVar(model, "windows", addWindow, "out", 700, 850);
        GraphAuthoring.wire(model, setWindow, "next", setWindows, "trigger");
        var ended = GraphAuthoring.addEvent(model, MontageEvents.ENDED, new Vector2f(0, 1000));
        var yes = literal(model, "yes", 200, 1100);
        var setEnded = setVar(model, "ended", yes, "out", 400, 1000);
        GraphAuthoring.wire(model, ended, "next", setEnded, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** A mover, the input binding, and a script whose Begin Play calls the server — see {@link #rpcScript}. */
    public static final ResourceLocation SCRIPT_RPC = PrefabLoader.defaultId("mp_script_rpc");

    private static File rpcScriptFile() {
        return new File(LDLib2.getAssetsDir(), "ldlib2/resources/global/MpRpcScript" + ScriptFile.EXTENSION);
    }

    private static void writeScriptRpc() {
        File file = rpcScriptFile();
        if (!ScriptFile.write(file, rpcScript())) {
            throw new IllegalStateException("could not write the rpc script into " + file);
        }
        String ref = ScriptFile.refFor(file);
        if (ref == null) {
            throw new IllegalStateException(file + " is not under the assets directory");
        }
        ESObject root = new ESObject("ScriptRpc");
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(new PlayerInputComponent());
        root.addComponent(new ControllerComponent());
        var script = new ScriptComponent();
        script.setScriptRef(ref);
        root.addComponent(script);
        if (!PrefabLoader.write(SCRIPT_RPC, root)) {
            throw new IllegalStateException("could not write the fixture prefab " + SCRIPT_RPC);
        }
        EntityStudio.LOGGER.info("[mptest] wrote {} with script {} ({})", SCRIPT_RPC, ref, file);
    }

    /**
     * {@code Begin Play -> Switch Has Authority -> (remote) Call Server RPC "hello" -> sent = sent};
     * {@code Server RPC "hello" -> hits = hits + 1 -> from = sender -> Call Multicast RPC "shout"};
     * {@code Multicast RPC "shout" -> shouted = "yes"}.
     */
    private static CompoundTag rpcScript() {
        var graph = new EsScriptGraph();
        var model = graph.graphModel;
        var begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        var sw = GraphAuthoring.addNode(model, EsScriptNodes.SwitchHasAuthority.class, new Vector2f(200, 0));
        GraphAuthoring.wire(model, begin, "next", sw, "trigger");
        var call = GraphAuthoring.addNode(model, EsScriptNodes.CallServerRpc.class, new Vector2f(400, 60));
        GraphAuthoring.setOption(call, "name", "hello");
        GraphAuthoring.wire(model, sw, "remote", call, "trigger");
        var setSent = setVar(model, "sent", call, "sent", 600, 60);
        GraphAuthoring.wire(model, call, "next", setSent, "trigger");

        var hello = GraphAuthoring.addNode(model, EsScriptNodes.ServerRpc.class, new Vector2f(0, 300));
        GraphAuthoring.setOption(hello, "name", "hello");
        var hits = (VariableDeclarationModelBase) model.createVariable("hits", float.class, 0f, VariableKind.LOCAL);
        var readHits = model.createVariableNode(hits, new Vector2f(0, 450), null, null);
        var add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(200, 450));
        model.createWire(GraphAuthoring.port(add, PortIds.in(1), true), readHits.getOutputPort());
        GraphAuthoring.setInputConstant(add, PortIds.in(2), 1f);
        var setHits = setVar(model, "hits", add, "out", 300, 300);
        GraphAuthoring.wire(model, hello, "next", setHits, "trigger");
        var setFrom = setVar(model, "from", hello, "sender", 500, 300);
        GraphAuthoring.wire(model, setHits, "next", setFrom, "trigger");
        var shout = GraphAuthoring.addNode(model, EsScriptNodes.CallMulticastRpc.class, new Vector2f(700, 300));
        GraphAuthoring.setOption(shout, "name", "shout");
        GraphAuthoring.wire(model, setFrom, "next", shout, "trigger");

        var shoutEntry = GraphAuthoring.addNode(model, EsScriptNodes.MulticastRpc.class, new Vector2f(0, 700));
        GraphAuthoring.setOption(shoutEntry, "name", "shout");
        var yes = literal(model, "yes", 200, 800);
        var setShouted = setVar(model, "shouted", yes, "out", 400, 700);
        GraphAuthoring.wire(model, shoutEntry, "next", setShouted, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** A script alone, with a variable for each replication setting — see {@link #variablesScript}. */
    public static final ResourceLocation SCRIPT_VARIABLES = PrefabLoader.defaultId("mp_script_variables");

    private static void writeScriptVariables() {
        File file = new File(LDLib2.getAssetsDir(), "ldlib2/resources/global/MpVariablesScript" + ScriptFile.EXTENSION);
        if (!ScriptFile.write(file, variablesScript())) {
            throw new IllegalStateException("could not write the variables script into " + file);
        }
        String ref = ScriptFile.refFor(file);
        if (ref == null) {
            throw new IllegalStateException(file + " is not under the assets directory");
        }
        ESObject built = new ESObject("ScriptVariables");
        var script = new ScriptComponent();
        script.setScriptRef(ref);
        built.addComponent(script);
        // the id from the name, not random: each side writes its own copy, and an object variable names it by its id
        CompoundTag saved = built.serialize();
        saved.remove("uuid");
        if (!PrefabLoader.write(SCRIPT_VARIABLES, ESObject.deserialize(saved))) {
            throw new IllegalStateException("could not write the fixture prefab " + SCRIPT_VARIABLES);
        }
    }

    /**
     * {@code Shared} to every watching client, {@code Secret} to the owner's alone, {@code Plain} to nobody. The
     * server's {@code set} sets all three and {@code bump} moves {@code Shared} again; an On Rep Notify per replicated
     * variable counts its runs on each copy ({@code SharedNotified}, {@code SecretNotified}).
     */
    private static CompoundTag variablesScript() {
        var graph = new EsScriptGraph();
        var model = graph.graphModel;
        var shared = replicated(model, "Shared", VariableReplication.WATCHERS);
        var secret = replicated(model, "Secret", VariableReplication.OWNER);
        replicated(model, "Plain", VariableReplication.NONE);
        var target =
                (VariableDeclarationModelBase) model.createVariable("Target", ESObject.class, null, VariableKind.LOCAL);
        target.setScope(VariableScope.EXPOSED);
        EsScriptVariableDeclarationModel.setReplication(target, VariableReplication.WATCHERS);

        var set = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 0));
        GraphAuthoring.setOption(set, "name", "set");
        NodeModel last = set;
        String[] names = {"Shared", "Secret", "Plain"};
        float[] values = {5f, 7f, 9f};
        for (int i = 0; i < names.length; i++) {
            var write = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(250 + 200 * i, 0));
            GraphAuthoring.setOption(write, "varName", names[i]);
            GraphAuthoring.setInputConstant(write, "value", values[i]);
            GraphAuthoring.wire(model, last, "next", write, "trigger");
            last = write;
        }
        var bump = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 200));
        GraphAuthoring.setOption(bump, "name", "bump");
        var bumped = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(250, 200));
        GraphAuthoring.setOption(bumped, "varName", "Shared");
        GraphAuthoring.setInputConstant(bumped, "value", 6f);
        GraphAuthoring.wire(model, bump, "next", bumped, "trigger");

        countNotifies(model, shared, "SharedNotified", 400);
        countNotifies(model, secret, "SecretNotified", 600);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static VariableDeclarationModelBase replicated(
            CustomGraphModelImpl model, String name, VariableReplication to) {
        var declaration =
                (VariableDeclarationModelBase) model.createVariable(name, float.class, 0f, VariableKind.LOCAL);
        EsScriptVariableDeclarationModel.setReplication(declaration, to);
        return declaration;
    }

    /** {@code On Rep Notify(watched) -> count = count + 1}. */
    private static void countNotifies(
            CustomGraphModelImpl model, VariableDeclarationModelBase watched, String count, float y) {
        var counted = (VariableDeclarationModelBase) model.createVariable(count, float.class, 0f, VariableKind.LOCAL);
        var entry = GraphAuthoring.addNode(model, EsScriptNodes.OnRepNotify.class, new Vector2f(0, y));
        GraphAuthoring.setOption(
                entry,
                EsScriptNodes.OnRepNotify.VARIABLE_OPTION,
                watched.getUid().toString());
        var read = model.createVariableNode(counted, new Vector2f(150, y + 100), null, null);
        var add = GraphAuthoring.addNode(model, AddNode.class, new Vector2f(300, y + 100));
        model.createWire(GraphAuthoring.port(add, PortIds.in(1), true), read.getOutputPort());
        GraphAuthoring.setInputConstant(add, PortIds.in(2), 1f);
        var write = setVar(model, count, add, "out", 500, y);
        GraphAuthoring.wire(model, entry, "next", write, "trigger");
    }

    /** A mover, an ability system component, and a script that reads its tags — see {@link #tagsScript}. */
    public static final ResourceLocation TAGS = PrefabLoader.defaultId("mp_tags");

    private static File tagsScriptFile() {
        return new File(LDLib2.getAssetsDir(), "ldlib2/resources/global/MpTagsScript" + ScriptFile.EXTENSION);
    }

    private static void writeTags() {
        File file = tagsScriptFile();
        if (!ScriptFile.write(file, tagsScript())) {
            throw new IllegalStateException("could not write the tags script into " + file);
        }
        String ref = ScriptFile.refFor(file);
        if (ref == null) {
            throw new IllegalStateException(file + " is not under the assets directory");
        }
        ESObject root = new ESObject("Tags");
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(new PlayerInputComponent());
        root.addComponent(new AbilitySystemComponent());
        var script = new ScriptComponent();
        script.setScriptRef(ref);
        root.addComponent(script);
        if (!PrefabLoader.write(TAGS, root)) {
            throw new IllegalStateException("could not write the fixture prefab " + TAGS);
        }
        EntityStudio.LOGGER.info("[mptest] wrote {} with script {} ({})", TAGS, ref, file);
    }

    /**
     * {@code Tick -> dead = Has Tag(state.dead); phase = Has Tag(boss.phase2); stateCount = Get Tag
     * Count(state); phaseCount = Get Tag Count(boss.phase2)}; {@code On Tag Changed -> last = tag;
     * lastHeld = held}. Every tick, so a copy that receives the tags late still reads them.
     */
    private static CompoundTag tagsScript() {
        var graph = new EsScriptGraph();
        var model = graph.graphModel;
        var tick = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));
        String result = MemberNodes.RESULT;
        var dead = tagFunction(model, "hasMatchingGameplayTag", "tagToCheck", "state.dead", 200);
        var setDead = setVar(model, "dead", dead, result, 300, 0);
        GraphAuthoring.wire(model, tick, "next", setDead, "trigger");
        var phase = tagFunction(model, "hasMatchingGameplayTag", "tagToCheck", "boss.phase2", 400);
        var setPhase = setVar(model, "phase", phase, result, 500, 0);
        GraphAuthoring.wire(model, setDead, "next", setPhase, "trigger");
        var stateCount = tagFunction(model, "getGameplayTagCount", "gameplayTag", "state", 600);
        var setStateCount = setVar(model, "stateCount", stateCount, result, 700, 0);
        GraphAuthoring.wire(model, setPhase, "next", setStateCount, "trigger");
        var phaseCount = tagFunction(model, "getGameplayTagCount", "gameplayTag", "boss.phase2", 800);
        var setPhaseCount = setVar(model, "phaseCount", phaseCount, result, 900, 0);
        GraphAuthoring.wire(model, setStateCount, "next", setPhaseCount, "trigger");

        var changed = GraphAuthoring.addEvent(model, AbilitySystemComponent.ON_TAG_CHANGED, new Vector2f(0, 400));
        var setLast = setVar(model, "last", changed, "tag", 300, 400);
        GraphAuthoring.wire(model, changed, "next", setLast, "trigger");
        var setLastHeld = setVar(model, "lastHeld", changed, "held", 500, 400);
        GraphAuthoring.wire(model, setLast, "next", setLastHeld, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** One of the ability system's tag questions about this body, its one tag pin set. */
    private static NodeModel tagFunction(CustomGraphModelImpl model, String function, String pin, String tag, float x) {
        var node = GraphAuthoring.addFunction(model, AbilitySystemComponent.class, function, new Vector2f(x, 150));
        GraphAuthoring.setInputConstant(node, pin, tag);
        return node;
    }

    /** A mover, the input binding, and a script that reports where it runs — see {@link #roleScript}. */
    public static final ResourceLocation SCRIPT_ROLE = PrefabLoader.defaultId("mp_script_role");

    /**
     * Where the role script lives on every side: the same path relative to each process's assets
     * directory, so the reference the prefab carries is the same string on all three and each
     * side resolves it to its own copy of the file — through the library on a client, through
     * {@code ScriptFile} on the dedicated server.
     */
    private static File roleScriptFile() {
        return new File(LDLib2.getAssetsDir(), "ldlib2/resources/global/MpRoleScript" + ScriptFile.EXTENSION);
    }

    private static void writeScriptRole() {
        File file = roleScriptFile();
        if (!ScriptFile.write(file, roleScript())) {
            throw new IllegalStateException("could not write the role script into " + file);
        }
        String ref = ScriptFile.refFor(file);
        if (ref == null) {
            throw new IllegalStateException(file + " is not under the assets directory");
        }
        ESObject root = new ESObject("ScriptRole");
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(new PlayerInputComponent());
        root.addComponent(new ControllerComponent());
        var script = new ScriptComponent();
        script.setScriptRef(ref);
        root.addComponent(script);
        if (!PrefabLoader.write(SCRIPT_ROLE, root)) {
            throw new IllegalStateException("could not write the fixture prefab " + SCRIPT_ROLE);
        }
        EntityStudio.LOGGER.info("[mptest] wrote {} with script {} ({})", SCRIPT_ROLE, ref, file);
    }

    /**
     * {@code Tick -> role = Get Net Role; local = Is Locally Controlled; branch = the exit Switch
     * Has Authority took}. Every tick rather than Begin Play, so a copy whose role settles late
     * still reports the settled answer.
     */
    private static CompoundTag roleScript() {
        var graph = new EsScriptGraph();
        var model = graph.graphModel;
        var tick = GraphAuthoring.addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));
        var role = GraphAuthoring.addFunction(model, ScriptContext.class, "getNetRole", new Vector2f(200, 150));
        var setRole = setVar(model, "role", role, MemberNodes.RESULT, 200, 0);
        GraphAuthoring.wire(model, tick, "next", setRole, "trigger");
        var local =
                GraphAuthoring.addFunction(model, ScriptContext.class, "isLocallyControlled", new Vector2f(400, 150));
        var setLocal = setVar(model, "local", local, MemberNodes.RESULT, 400, 0);
        GraphAuthoring.wire(model, setRole, "next", setLocal, "trigger");
        var sw = GraphAuthoring.addNode(model, EsScriptNodes.SwitchHasAuthority.class, new Vector2f(600, 0));
        GraphAuthoring.wire(model, setLocal, "next", sw, "trigger");
        var authority = literal(model, "authority", 800, -80);
        var remote = literal(model, "remote", 800, 80);
        var setAuthority = setVar(model, "branch", authority, "out", 1000, -80);
        var setRemote = setVar(model, "branch", remote, "out", 1000, 80);
        GraphAuthoring.wire(model, sw, "authority", setAuthority, "trigger");
        GraphAuthoring.wire(model, sw, "remote", setRemote, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** {@code var = from.port}. */
    private static NodeModel setVar(
            CustomGraphModelImpl model, String var, NodeModel from, String port, float x, float y) {
        var set = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(x, y));
        GraphAuthoring.setOption(set, "varName", var);
        GraphAuthoring.wire(model, from, port, set, "value");
        return set;
    }

    /** A string constant: Trim with a constant input, which hands it back unchanged. */
    private static NodeModel literal(CustomGraphModelImpl model, String value, float x, float y) {
        var node = GraphAuthoring.addNode(model, TrimNode.class, new Vector2f(x, y));
        GraphAuthoring.setInputConstant(node, "in", value);
        return node;
    }

    /**
     * A blade, switched on, over its body's head and noticing what it overlaps — {@code MpOverlapScenario}.
     * An attack volume is off until something lights it; this one is lit for good.
     *
     * <p>On the body's axis, not in front of it: every machine places it by its own copy of the body's facing, and the
     * watcher's copy of the driver is turned by what the wire sends, not by the driver's own input. Two blocks in
     * front, the watcher's copy saw an end with no begin and its own attack found nothing, while the driver's and the
     * server's agreed. Above the head, so a pig brought to it touches no body either.
     */
    public static final ResourceLocation LIT_BLADE = PrefabLoader.defaultId("mp_lit_blade");

    private static void writeLitBlade() {
        ESObject root = new ESObject("LitBlade");
        ESObject blade = new ESObject("Blade");
        blade.transform().localPosition().set(0f, 2.8f, 0f);
        var collider = ColliderComponent.withProfile(CollisionProfiles.ATTACK_VOLUME, EsShape.sphere(0.9f), true);
        collider.setCollisionEnabled(true);
        blade.addComponent(collider);
        root.addChild(blade);
        if (!PrefabLoader.write(LIT_BLADE, root)) {
            throw new IllegalStateException("could not write the fixture prefab " + LIT_BLADE);
        }
    }

    /** A body whose only content is one hurt volume, eight blocks over its head. */
    public static final ResourceLocation HIGH_COLLIDER = PrefabLoader.defaultId("mp_high_collider");

    /**
     * A prefab carrying a single collider far above the body it rides. Far above on purpose: with the volume anywhere
     * near the body, vanilla's own reach check passes on its own and {@code es_mp_collider_hit} would be green with the
     * server-side reach hook deleted.
     *
     * <p>No mover and no input: this body is aimed at, not driven, and a mover would let it drift out from under the
     * volume between the aim and the click.
     */
    private static void writeHighCollider() {
        ESObject root = new ESObject("HighCollider");
        ESObject volume = new ESObject("HurtBox");
        volume.transform().localPosition().set(0f, 8f, 0f);
        var collider = new ColliderComponent();
        collider.shape().kind = EsShape.Kind.SPHERE;
        collider.shape().radius = 0.9f;
        volume.addComponent(collider);
        root.addChild(volume);
        if (!PrefabLoader.write(HIGH_COLLIDER, root)) {
            throw new IllegalStateException("could not write the fixture prefab " + HIGH_COLLIDER);
        }
    }

    /**
     * The tree: a mover, the input binding and controller, a script that says what the keys mean, and which key set is
     * live.
     *
     * <p>That is the whole of "this player is EntityStudio's now": there is no player class, no possession record and
     * no special case anywhere in the movement code. It is the same set {@code EsFixtures.createPlayerPrefab} writes
     * for the solo suite, kept a separate asset because that one is authored by a client-only fixture class the
     * dedicated server cannot load.
     *
     * <p>The script reference is filled in on a client and left empty on the server, and that is correct rather than a
     * hole: a script runs on the machine producing input and nowhere else, and the server simulates from the request
     * it is sent. The component set is identical on both, which is what the replication slots are keyed by.
     *
     * <p>On a client the script is not optional: an input component with no script contributes nothing, so a fixture
     * missing it mounts fine, predicts fine, reports a mover, and never moves. It showed as "the driver is not
     * strafing" on the watcher, which reads as a replication fault and was an authoring one.
     */
    private static void write(ResourceLocation id, boolean orientToMovement) {
        write(id, orientToMovement, 0, false);
    }

    private static void write(ResourceLocation id, boolean orientToMovement, int airJumps) {
        write(id, orientToMovement, airJumps, false);
    }

    private static void write(ResourceLocation id, boolean orientToMovement, int airJumps, boolean physicsBackend) {
        ESObject root = new ESObject("PlayerControl");
        CharacterMovementComponent mover = new CharacterMovementComponent();
        mover.setMaximumInAirJumps(airJumps);
        mover.setRigidBodies(physicsBackend ? RigidBodyInteraction.PHYSICS : RigidBodyInteraction.WALLS);
        root.addComponent(mover);

        var input = clientInputAssets();
        PlayerInputComponent playerInput = new PlayerInputComponent();
        playerInput.setOrientRotationToMovement(orientToMovement);
        root.addComponent(playerInput);
        root.addComponent(new ControllerComponent());
        var script = new ScriptComponent();
        if (input != null) {
            script.setScriptRef(input.scriptRef());
        }
        root.addComponent(script);
        var controls = new InputContextComponent();
        if (input != null) {
            // the example's own context: the built-in controls plus its extra key. Left at its default (the built-in
            // controls alone) when the example could not be written, still a prefab whose W walks.
            controls.setContextRef(input.contextRef());
        }
        root.addComponent(controls);
        if (!PrefabLoader.write(id, root)) {
            throw new IllegalStateException(
                    "could not write the fixture prefab " + id + " into " + PrefabLoader.fileFor(id));
        }
        EntityStudio.LOGGER.info(
                "[mptest] wrote {} (facing {}) to {}",
                id,
                orientToMovement ? "the travel" : "the camera",
                PrefabLoader.fileFor(id));
    }

    /**
     * The controls, on a client; null on the server (see {@link #write}). Behind a dist check and in a class of its
     * own, because the writer goes through the editor's asset library and this class is loaded by the dedicated server.
     */
    @Nullable
    private static InputExample.Built clientInputAssets() {
        if (!FMLEnvironment.dist.isClient()) {
            return null;
        }
        return MpInputAssets.get();
    }

    /**
     * Removes a fixture prefab from this process's library, so a scenario can ask what a side that does not have an
     * asset does about it.
     *
     * @return whether the file was there to remove
     */
    public static boolean uninstall(ResourceLocation id) {
        File file = PrefabLoader.fileFor(id);
        boolean removed = file.isFile() && file.delete();
        EntityStudio.LOGGER.info("[mptest] {} {}", removed ? "removed" : "did not have", file);
        return removed;
    }

    /** Whether this process's library holds {@code id} — the question, asked directly. */
    public static boolean has(ResourceLocation id) {
        return PrefabLoader.fileFor(id).isFile();
    }
}
