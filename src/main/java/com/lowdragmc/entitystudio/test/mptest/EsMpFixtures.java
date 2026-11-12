package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import net.minecraft.resources.ResourceLocation;

/**
 * <b>The prefabs the multi-process scenarios run against, authored into whichever process asks.</b>
 *
 * <p>Each of the three processes in a {@code runMpTest} gets its own {@code runs/<name>} directory,
 * and they all start <b>empty</b>: no asset library, no prefabs, no editor layout. So the question
 * "who has the prefab" is not something to arrange around — it is the first thing the harness makes
 * you answer, and it has two possible answers:
 *
 * <ol>
 *   <li><b>Copy this machine's library into the run directories.</b> Rejected. The solo suite
 *       already leans on {@code runs/client/ldlib2} — a folder that is in nobody's clone but mine —
 *       and it has cost us once already: eight scenarios were green only because of an editor
 *       layout file that was not in the repository, and renaming a project type revealed that they
 *       would have failed on any other machine. A second test suite built the same way would be a
 *       second thing that passes here and nowhere else.</li>
 *   <li><b>Author it, in code, in every process.</b> What this class does. The tree is a handful of
 *       components and no geometry, so it is fully described by the code below and comes out
 *       byte-identical on all three sides. It goes through {@link PrefabLoader#write}, so what each
 *       side then loads is a <b>real {@code .esprefab} file resolved through the real mapping</b> —
 *       not an in-memory library of the kind the GameTests install, which
 *       would route around the exact distribution question a dedicated server exists to ask.</li>
 * </ol>
 *
 * <p><b>Deliberately no mesh, no skeleton and no animation graph.</b> Those need a {@code .glb},
 * which is a binary nobody has checked in, and which is a second and much larger distribution
 * problem (see {@code ESAssets.forServer}: geometry is client-only by design, prefab files are not).
 * What is under test here is where a body <i>points</i>, and a player's own vanilla model is turned
 * by {@code yBodyRot} — which our mover writes — so the visible evidence needs no assets at all.
 *
 * <p><b>The facing rule is authored, not set at runtime.</b> {@code player_input}'s
 * {@code orientRotationToMovement} rides inside the component's persisted data, so writing two
 * prefabs that differ only in that flag is how a scenario switches control schemes — every process
 * reads the same prefab rather than trusting a runtime write to have reached each of them.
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
     * Writes every fixture prefab into <b>this</b> process's library, replacing what is there.
     *
     * <p>Unconditionally, not "if absent": a run inherits the previous run's {@code runs/mpClientA}
     * directory, so an id that already exists is a file written by an older version of this class,
     * and silently keeping it is how a scenario ends up asserting against last week's tree.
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
        writeScriptMontage();
        writeSuggestFlight();
        writeTags();
        writeNested();
        writeAbilityNet();
        writeNavFollower();
        writeWatcher();
        writeRigidCrate();
    }

    // ---- a crate that is a rigid body (doc 56 §21.7) ----

    /** A block-wide Physics Actor box on the root's feet, and the root's rigid body: the entity goes where it goes. */
    public static final ResourceLocation RIGID_CRATE = PrefabLoader.defaultId("mp_rigid_crate");

    private static void writeRigidCrate() {
        ESObject root = new ESObject("Crate");
        com.lowdragmc.entitystudio.runtime.collision.ColliderComponent box =
                new com.lowdragmc.entitystudio.runtime.collision.ColliderComponent();
        box.shape().kind = com.lowdragmc.entitystudio.core.collision.EsShape.Kind.BOX;
        box.shape().halfExtents.set(0.5f, 0.5f, 0.5f);
        box.offset().set(0f, 0.5f, 0f);
        box.setProfile(com.lowdragmc.entitystudio.core.collision.CollisionProfiles.PHYSICS_ACTOR);
        root.addComponent(box);
        root.addComponent(new com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent());
        if (!PrefabLoader.write(RIGID_CRATE, root)) {
            throw new IllegalStateException("could not write the fixture prefab " + RIGID_CRATE);
        }
    }

    // ---- a body that goes to what it perceives (doc 50 §6) ----

    /** The perception example's brain ({@code PerceptionExample.addBrain}) on a body with no model. */
    public static final ResourceLocation WATCHER = PrefabLoader.defaultId("mp_watcher");

    private static void writeWatcher() {
        java.io.File file = new java.io.File(
                com.lowdragmc.lowdraglib2.LDLib2.getAssetsDir(),
                "ldlib2/resources/global/MpWatcherScript"
                        + com.lowdragmc.entitystudio.runtime.script.ScriptFile.EXTENSION);
        if (!com.lowdragmc.entitystudio.runtime.script.ScriptFile.write(
                file, com.lowdragmc.entitystudio.gui.editor.example.PerceptionExample.script())) {
            throw new IllegalStateException("could not write the watcher's script into " + file);
        }
        String ref = com.lowdragmc.entitystudio.runtime.script.ScriptFile.refFor(file);
        if (ref == null) {
            throw new IllegalStateException(file + " is not under the assets directory");
        }
        String treeType = com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec.TYPE;
        java.io.File treeFile = new java.io.File(
                com.lowdragmc.lowdraglib2.LDLib2.getAssetsDir(),
                "ldlib2/resources/global/MpWatcherTree." + treeType + ".nbt");
        if (!com.lowdragmc.entitystudio.runtime.asset.AssetFile.write(
                treeFile, treeType, com.lowdragmc.entitystudio.gui.editor.example.PerceptionExample.tree())) {
            throw new IllegalStateException("could not write the watcher's state tree into " + treeFile);
        }
        String treeRef = com.lowdragmc.entitystudio.runtime.asset.AssetFile.refFor(treeFile);
        if (treeRef == null) {
            throw new IllegalStateException(treeFile + " is not under the assets directory");
        }
        ESObject built = new ESObject("Watcher");
        com.lowdragmc.entitystudio.gui.editor.example.PerceptionExample.addBrain(built, ref, treeRef);
        // ⚠️ its ids derived from its names, not random: each side writes its own copy of this prefab, and the
        // debugger names a component to the server by its object's and its own id
        net.minecraft.nbt.CompoundTag saved = built.serialize();
        saved.remove("uuid");
        net.minecraft.nbt.ListTag components = saved.getList("components", net.minecraft.nbt.Tag.TAG_COMPOUND);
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
    private static java.io.File navFollowerScriptFile() {
        return new java.io.File(
                com.lowdragmc.lowdraglib2.LDLib2.getAssetsDir(),
                "ldlib2/resources/global/MpNavFollowerScript"
                        + com.lowdragmc.entitystudio.runtime.script.ScriptFile.EXTENSION);
    }

    private static void writeNavFollower() {
        java.io.File file = navFollowerScriptFile();
        if (!com.lowdragmc.entitystudio.runtime.script.ScriptFile.write(file, navFollowerScript())) {
            throw new IllegalStateException("could not write the follower's script into " + file);
        }
        String ref = com.lowdragmc.entitystudio.runtime.script.ScriptFile.refFor(file);
        if (ref == null) {
            throw new IllegalStateException(file + " is not under the assets directory");
        }
        ESObject root = new ESObject("NavFollower");
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(new com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent());
        root.addComponent(new com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent());
        var navMover = new com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent();
        navMover.setCapability(com.lowdragmc.entitystudio.core.navigation.NavCapabilities.OPEN_DOORS, true);
        root.addComponent(navMover);
        var script = new com.lowdragmc.entitystudio.runtime.script.ScriptComponent();
        script.setScriptRef(ref);
        root.addComponent(script);
        if (!PrefabLoader.write(NAV_FOLLOWER, root)) {
            throw new IllegalStateException("could not write the fixture prefab " + NAV_FOLLOWER);
        }
    }

    /**
     * {@code follow(leader) → AI MoveTo(Target Actor = leader) → then = "then"; On Success → success; On Fail →
     * fail}. Called on the server's copy, a move is made and its end heard; on a client's, the node is the server's
     * alone — skipped, only Then (G3c review H1).
     */
    private static net.minecraft.nbt.CompoundTag navFollowerScript() {
        var graph = new com.lowdragmc.entitystudio.runtime.script.EsScriptGraph();
        var model = graph.graphModel;
        var follow = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsLatentNodes.CustomScriptEvent.class,
                new org.joml.Vector2f(0, 0));
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption(follow, "name", "follow");
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption(
                follow,
                com.lowdragmc.entitystudio.runtime.script.EventParams.OPTION,
                com.lowdragmc.entitystudio.runtime.script.EventParams.write(
                        java.util.List.of(new com.lowdragmc.entitystudio.runtime.script.EventParams.Param(
                                "leader",
                                com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers.fromType(
                                        net.minecraft.world.entity.Entity.class)))));
        var move = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction(
                model,
                com.lowdragmc.entitystudio.runtime.ai.AIMoveToTask.class,
                "aiMoveTo",
                new org.joml.Vector2f(300, 0));
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(
                model, follow, com.lowdragmc.entitystudio.runtime.script.EventParams.portId(0), move, "targetActor");
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, follow, "next", move, "trigger");
        var then = setVar(model, "then", literal(model, "then", 500, 150), "out", 700, 0);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, move, "next", then, "trigger");
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(
                model, move, "onSuccess", setVar(model, "success", move, "movementResult", 700, 200), "trigger");
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(
                model, move, "onFail", setVar(model, "fail", move, "movementResult", 700, 400), "trigger");
        return model.serializeNBT(com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry());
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
        var system = new com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent();
        system.setAbilityRefs(MpAbilityNetScenario.ABILITIES);
        root.addComponent(system);
        if (!PrefabLoader.write(ABILITY_NET, root)) {
            throw new IllegalStateException("could not write the fixture prefab " + ABILITY_NET);
        }
    }

    // ---- a client asking to be put in a mode ----

    /**
     * A body whose controls, while space is held, also <b>suggest {@code es:flying}</b> — Unreal's
     * {@code SuggestedMovementMode}, which the player's own client fills in and the server simulates
     * from. The stage is survival, so the body may not fly, and the suggestion has to come to nothing
     * on the server whatever the client sends.
     */
    public static final ResourceLocation SUGGEST_FLIGHT = PrefabLoader.defaultId("mp_suggest_flight");

    private static void writeSuggestFlight() {
        java.io.File file = new java.io.File(
                com.lowdragmc.lowdraglib2.LDLib2.getAssetsDir(),
                "ldlib2/resources/global/MpSuggestFlightInput"
                        + com.lowdragmc.entitystudio.runtime.script.ScriptFile.EXTENSION);
        if (!com.lowdragmc.entitystudio.runtime.script.ScriptFile.write(file, suggestFlightScript())) {
            throw new IllegalStateException("could not write the suggesting script into " + file);
        }
        String ref = com.lowdragmc.entitystudio.runtime.script.ScriptFile.refFor(file);
        if (ref == null) {
            throw new IllegalStateException(file + " is not under the assets directory");
        }
        ESObject root = new ESObject("SuggestFlight");
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(new PlayerInputComponent());
        root.addComponent(new com.lowdragmc.entitystudio.runtime.control.ControllerComponent());
        var script = new com.lowdragmc.entitystudio.runtime.script.ScriptComponent();
        script.setScriptRef(ref);
        root.addComponent(script);
        // the built-in controls, which put Jump on space
        root.addComponent(new com.lowdragmc.entitystudio.runtime.input.InputContextComponent());
        if (!PrefabLoader.write(SUGGEST_FLIGHT, root)) {
            throw new IllegalStateException("could not write the fixture prefab " + SUGGEST_FLIGHT);
        }
        EntityStudio.LOGGER.info("[mptest] wrote {} with script {} ({})", SUGGEST_FLIGHT, ref, file);
    }

    /** {@code Jump.Triggered -> Set Character Input (Jump, Suggested Movement Mode = es:flying)}. */
    private static net.minecraft.nbt.CompoundTag suggestFlightScript() {
        var graph = new com.lowdragmc.entitystudio.runtime.script.EsScriptGraph();
        var model = graph.graphModel;
        var jump = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.input.EsInputNodes.InputActionEvent.class,
                new org.joml.Vector2f(0, 0));
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption(
                jump,
                com.lowdragmc.entitystudio.runtime.input.EsInputNodes.ACTION_OPTION,
                com.lowdragmc.entitystudio.runtime.input.BuiltinInputs.JUMP);
        var set = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addMovementInput(
                model,
                new org.joml.Vector2f(320, 0),
                com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock.JUMP,
                com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock.SUGGESTED_MOVEMENT_MODE);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant(
                set,
                com.lowdragmc.entitystudio.runtime.input.EsInputNodes.SetMovementInput.pinId(
                        com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock.SUGGESTED_MOVEMENT_MODE),
                com.lowdragmc.entitystudio.core.movement.MovementModes.FLYING);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, jump, "triggered", set, "trigger");
        return model.serializeNBT(com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry());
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
    public static final java.util.UUID NESTED_PART_ROOT =
            java.util.UUID.fromString("5e1f0a2b-1c3d-4e5f-8a9b-0c1d2e3f4a5b");

    public static final java.util.UUID NESTED_INSTANCE =
            java.util.UUID.fromString("9a8b7c6d-5e4f-4a3b-9c2d-1e0f2a3b4c5d");

    /** The id the nested object answers to on every side that read the holder. */
    public static java.util.UUID nestedPlaced() {
        return com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabBaker.xor(NESTED_INSTANCE, NESTED_PART_ROOT);
    }

    private static void writeNested() {
        ESObject part = new ESObject("Part");
        part.addComponent(new com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent());
        net.minecraft.nbt.CompoundTag tag = part.serialize();
        tag.putString("uuid", NESTED_PART_ROOT.toString());
        if (!PrefabLoader.write(NESTED_PART, ESObject.deserialize(tag))) {
            throw new IllegalStateException("could not write the fixture prefab " + NESTED_PART);
        }

        // placed as the editor places one, under a fixed occurrence id, and saved as a record — so
        // what each side reads back is the holder's file plus the part's, baked by its own loader
        ESObject holder = new ESObject("NestedHolder");
        ESObject placed = new com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabBaker(new PrefabLoader.Cache())
                .place(com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceRecord.of(
                        NESTED_PART, NESTED_INSTANCE));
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
     * <p>⚠️ Not one second, and that is a property of the harness rather than of montages: a
     * scenario's segments are barriers, so the driver, the server and the watcher each look at this
     * montage <b>in turn</b>. A one-second montage is over before the third of them arrives, and
     * every check downstream then reads "nothing is playing", which is indistinguishable from the
     * failures they exist to catch.
     *
     * <p>⚠️⚠️ <b>Six, and the three is still there:</b> played straight through, this montage is
     * over at {@link #SECTION_C_AT} — three seconds, exactly what it was before
     * {@link #UNREACHABLE_SECTION} existed — because {@code B} has no next and blends out where
     * {@code C} begins. The extra three seconds are {@code C}'s, and they are time nothing spends
     * unless the server puts it there. So the barrier budget before the jump is unchanged, and the
     * copies then have three whole seconds to be seen in {@code C}, which is what makes that
     * observation robust rather than a race.
     *
     * <p>⚠️ It also keeps {@code MpMontageScenario}'s travel bound honest. The clip carries
     * {@link #LUNGE_DISTANCE} over the whole length, so a longer montage is a slower lunge — two
     * thirds of a block per second here — and root motion only accrues over montage time actually
     * <i>advanced</i>: a section hand-over that skips time carries the body nowhere. The hand-over
     * out of {@code A} is deliberately contiguous ({@code A} ends exactly where {@code B} begins)
     * so nothing is skipped, and the sum comes to {@code 0.667 × (seconds before the jump + 3)},
     * which lands inside the same window the old three-second fixture did.
     */
    public static final float ATTACK_SECONDS = 6f;
    /** Where {@code A} hands over to {@code B} — contiguously, so the hand-over skips no time. */
    private static final float SECTION_B_AT = 1.5f;
    /** Where {@code B} blends out, and so where {@link #UNREACHABLE_SECTION} begins. */
    private static final float SECTION_C_AT = 3f;
    /**
     * A section <b>nothing links to</b>, which is the point of it.
     *
     * <p>{@code A} names {@code B} as its next and {@code B} names nothing, so playback goes
     * {@code A → B → end} at 3.0 and never enters {@code C} however long it runs. That makes "this
     * copy is in C" a fact only the server can have caused — which is what {@code MpMontageScenario}
     * needs and what section {@code B} could not give it: {@code currentSection()} is a function of
     * the playhead alone, so a copy predicting the attack for itself walks into {@code B} on its
     * own at the halfway mark, and the check that it "followed the server into B" was satisfied by
     * a client that had been told nothing at all.
     */
    public static final String UNREACHABLE_SECTION = "C";

    private static final String GLOBAL = "ldlib2/resources/global/";

    private static java.io.File asset(String name) {
        return new java.io.File(com.lowdragmc.lowdraglib2.LDLib2.getAssetsDir(), GLOBAL + name);
    }

    private static final String ATTACK_FILE = "MpAttack.es_montage.nbt";

    /** The attack montage's reference in this process — what a request names it by. */
    public static String attackMontageRef() {
        return com.lowdragmc.entitystudio.runtime.asset.AssetFile.refFor(asset(ATTACK_FILE));
    }

    /** A clip whose root travels {@link #LUNGE_DISTANCE} blocks along +x, offered as root motion. */
    private static com.lowdragmc.entitystudio.core.clip.Clip lungeClip() {
        var travel = new com.lowdragmc.entitystudio.core.clip.Track(
                "root",
                com.lowdragmc.entitystudio.core.clip.TrackPath.TRANSLATION,
                com.lowdragmc.entitystudio.core.clip.Interpolation.LINEAR,
                new float[] {0f, ATTACK_SECONDS},
                new float[] {0f, 0f, 0f, LUNGE_DISTANCE, 0f, 0f});
        return new com.lowdragmc.entitystudio.core.clip.Clip(
                        "MpLunge",
                        ATTACK_SECONDS,
                        false,
                        new com.lowdragmc.entitystudio.core.clip.Track[0],
                        com.lowdragmc.entitystudio.core.clip.Clip.NO_NOTIFIES,
                        new com.lowdragmc.entitystudio.core.clip.RootMotionTrack(travel, 1f))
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
     * <p>Played straight through that is {@code A} for 1.5 s, {@code B} for 1.5 s and an end at
     * 3.0 — {@code C}'s three seconds are time no copy spends unless somebody jumps it there, and a
     * copy jumped there plays all three and blends out at the end of them.
     *
     * <p>⚠️ {@code A → B} is contiguous on purpose. A hand-over that skipped time — {@code A}
     * ending at 1.4 and {@code B} beginning at 2.6, say — would carry the body over none of the
     * gap, because root motion accrues per sub-step advanced and a section hop advances nothing.
     * The travel {@code MpMontageScenario} measures would then quietly lose more than a block.
     *
     * <p>⚠️⚠️ <b>{@code C} names nothing, and that is not a detail.</b> The obvious alternative —
     * pointing {@code C} at {@code B}, so a jump into it carries on rather than ending — is broken
     * by the replication rule it would run into: {@code MontageReplication} skips a section jump
     * when the local copy has already moved on to the section the record's own link table says
     * comes next ({@code movedOnAsTheRecordExpects}, Unreal's "the client hasn't already jumped to
     * another section"). Every copy is in {@code B} from 1.5 s onward, so a record naming
     * {@code C → B} would have been discarded by exactly the copies the scenario is asking about,
     * and the jump would silently never arrive. With no link the guard cannot fire.
     *
     * <p>⚠️ And the window sits inside {@code A}, before the hand-over, so it opens exactly once
     * however the sections are jumped about afterwards — which is what makes counting the times a
     * script hears it a meaningful thing to do.
     */
    private static com.lowdragmc.entitystudio.core.montage.Montage attackMontage(String clipRef) {
        var window = com.lowdragmc.entitystudio.core.notify.NotifyEvent.state(
                1, 0.6f, 0.6f, 0, new com.lowdragmc.entitystudio.runtime.notify.MontageNotifyWindow("DamageWindow"));
        return new com.lowdragmc.entitystudio.core.montage.Montage(
                "MpAttack",
                com.lowdragmc.entitystudio.core.montage.Montage.DEFAULT_GROUP,
                java.util.List.of(new com.lowdragmc.entitystudio.core.montage.MontageSlotTrack(
                        com.lowdragmc.entitystudio.core.montage.MontageSlotTrack.DEFAULT_SLOT,
                        java.util.List.of(new com.lowdragmc.entitystudio.core.montage.MontageSegment(
                                clipRef, 0f, ATTACK_SECONDS)))),
                java.util.List.of(
                        new com.lowdragmc.entitystudio.core.montage.MontageSection("A", 0f, "B"),
                        new com.lowdragmc.entitystudio.core.montage.MontageSection("B", SECTION_B_AT),
                        new com.lowdragmc.entitystudio.core.montage.MontageSection(UNREACHABLE_SECTION, SECTION_C_AT)),
                new com.lowdragmc.entitystudio.core.montage.MontageBlend(
                        0f, com.lowdragmc.entitystudio.core.blend.AlphaBlendOption.LINEAR, ""),
                new com.lowdragmc.entitystudio.core.montage.MontageBlend(
                        0.25f, com.lowdragmc.entitystudio.core.blend.AlphaBlendOption.LINEAR, ""),
                -1f,
                true,
                "",
                0,
                new com.lowdragmc.entitystudio.core.notify.NotifyEvent[] {window});
    }

    /**
     * Writes the clip, the montage and the script as <b>files</b> in every process — the same
     * question this class exists to answer for prefabs, and the same answer: a shipped asset is a
     * file each side reads for itself. The server reads these through its asset files
     * ({@code ESAssets.forServer}), a client through its library.
     */
    private static void writeScriptMontage() {
        java.io.File clipFile = asset("MpLunge.es_animation.nbt");
        if (!com.lowdragmc.entitystudio.runtime.asset.AssetFile.write(
                clipFile, "es_animation", com.lowdragmc.entitystudio.runtime.asset.ClipCodec.write(lungeClip()))) {
            throw new IllegalStateException("could not write the lunge clip into " + clipFile);
        }
        String clipRef = com.lowdragmc.entitystudio.runtime.asset.AssetFile.refFor(clipFile);
        java.io.File montageFile = asset(ATTACK_FILE);
        if (!com.lowdragmc.entitystudio.runtime.asset.AssetFile.write(
                montageFile,
                "es_montage",
                com.lowdragmc.entitystudio.runtime.asset.MontageCodec.write(attackMontage(clipRef)))) {
            throw new IllegalStateException("could not write the attack montage into " + montageFile);
        }
        String montageRef = attackMontageRef();
        java.io.File file = asset("MpMontageScript" + com.lowdragmc.entitystudio.runtime.script.ScriptFile.EXTENSION);
        if (!com.lowdragmc.entitystudio.runtime.script.ScriptFile.write(file, montageScript(montageRef))) {
            throw new IllegalStateException("could not write the montage script into " + file);
        }
        String ref = com.lowdragmc.entitystudio.runtime.script.ScriptFile.refFor(file);
        ESObject root = new ESObject("ScriptMontage");
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(new PlayerInputComponent());
        root.addComponent(new com.lowdragmc.entitystudio.runtime.control.ControllerComponent());
        // ⚠️ No blueprint and no skeleton. What plays here is the montage player alone, which is
        // exactly what the server has — and enough for a client to carry the body and hear the
        // events. Adding a graph would need a .glb, which is the distribution problem this class
        // refuses to have.
        root.addComponent(new com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent());
        var script = new com.lowdragmc.entitystudio.runtime.script.ScriptComponent();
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
     * <p>⚠️ <b>{@code windows} counts, {@code window} only remembers.</b> Every other variable here
     * is a LAST value, which is the right shape for "which montage started" and the wrong one for
     * "did the window open". A notify that fired four times leaves {@code window} reading
     * {@code "DamageWindow"} exactly as one that fired once does — so a dispatch that ran the queue
     * twice a tick, or a prediction and a record that both delivered it, would have been invisible.
     * The counter is the {@code AddNode} idiom {@link #rpcScript} already counts its calls with.
     */
    private static net.minecraft.nbt.CompoundTag montageScript(String montageRef) {
        var graph = new com.lowdragmc.entitystudio.runtime.script.EsScriptGraph();
        var model = graph.graphModel;
        var begin = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsScriptNodes.BeginPlay.class,
                new org.joml.Vector2f(0, 0));
        var owned = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction(
                model,
                com.lowdragmc.entitystudio.runtime.script.ScriptContext.class,
                "isLocallyControlled",
                new org.joml.Vector2f(0, 120));
        var branch = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode(
                model, com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode.class, new org.joml.Vector2f(200, 0));
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, begin, "next", branch, "in");
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(
                model, owned, com.lowdragmc.entitystudio.runtime.script.member.MemberNodes.RESULT, branch, "cond");

        var play = com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.playMontage(model, 400, 0);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant(play, "montageToPlay", montageRef);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, branch, "trueExec", play, "trigger");
        // ⚠️ The entry first: a call node's argument pins are the entry's declaration, mirrored, so
        // one built after its caller would leave it with nothing to wire.
        var attack = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsScriptNodes.ServerRpc.class,
                new org.joml.Vector2f(0, 400));
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption(attack, "name", "attack");
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption(
                attack,
                com.lowdragmc.entitystudio.runtime.script.EventParams.OPTION,
                com.lowdragmc.entitystudio.runtime.script.EventParams.write(
                        java.util.List.of(new com.lowdragmc.entitystudio.runtime.script.EventParams.Param(
                                "key", com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.INT))));
        String keyPin = com.lowdragmc.entitystudio.runtime.script.EventParams.portId(0);

        var call = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsScriptNodes.CallServerRpc.class,
                new org.joml.Vector2f(800, 0));
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption(call, "name", "attack");
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, play, "next", call, "trigger");
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(
                model,
                com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.played(model, play, "key"),
                com.lowdragmc.entitystudio.runtime.script.member.MemberNodes.VALUE,
                call,
                keyPin);
        var setSent = setVar(model, "sent", call, "sent", 1000, 0);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, call, "next", setSent, "trigger");

        var serve = com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.playMontage(model, 400, 400);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant(serve, "montageToPlay", montageRef);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, attack, "next", serve, "trigger");
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, attack, keyPin, serve, "predictionKey");
        var setServed = setVar(
                model,
                "served",
                com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.played(model, serve, "instanceId"),
                com.lowdragmc.entitystudio.runtime.script.member.MemberNodes.VALUE,
                700,
                400);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, serve, "next", setServed, "trigger");

        var started = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addEvent(
                model,
                com.lowdragmc.entitystudio.runtime.animation.MontageEvents.STARTED,
                new org.joml.Vector2f(0, 700));
        var setStarted = setVar(model, "started", started, "montage", 300, 700);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, started, "next", setStarted, "trigger");
        var window = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addEvent(
                model,
                com.lowdragmc.entitystudio.runtime.animation.MontageEvents.NOTIFY_BEGIN,
                new org.joml.Vector2f(0, 850));
        var setWindow = setVar(model, "window", window, "name", 300, 850);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, window, "next", setWindow, "trigger");
        // …and count them, so "it opened" and "it opened four times" are different answers
        var windows = (com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase)
                model.createVariable(
                        "windows",
                        float.class,
                        0f,
                        com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        var readWindows = model.createVariableNode(windows, new org.joml.Vector2f(300, 950), null, null);
        var addWindow = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode(
                model, com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode.class, new org.joml.Vector2f(500, 950));
        model.createWire(
                com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.port(
                        addWindow, com.lowdragmc.kilagraph.graph.core.PortIds.in(1), true),
                readWindows.getOutputPort());
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant(
                addWindow, com.lowdragmc.kilagraph.graph.core.PortIds.in(2), 1f);
        var setWindows = setVar(model, "windows", addWindow, "out", 700, 850);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, setWindow, "next", setWindows, "trigger");
        var ended = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addEvent(
                model,
                com.lowdragmc.entitystudio.runtime.animation.MontageEvents.ENDED,
                new org.joml.Vector2f(0, 1000));
        var yes = literal(model, "yes", 200, 1100);
        var setEnded = setVar(model, "ended", yes, "out", 400, 1000);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, ended, "next", setEnded, "trigger");
        return model.serializeNBT(com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry());
    }

    /** A mover, the input binding, and a script whose Begin Play calls the server — see {@link #rpcScript}. */
    public static final ResourceLocation SCRIPT_RPC = PrefabLoader.defaultId("mp_script_rpc");

    private static java.io.File rpcScriptFile() {
        return new java.io.File(
                com.lowdragmc.lowdraglib2.LDLib2.getAssetsDir(),
                "ldlib2/resources/global/MpRpcScript" + com.lowdragmc.entitystudio.runtime.script.ScriptFile.EXTENSION);
    }

    private static void writeScriptRpc() {
        java.io.File file = rpcScriptFile();
        if (!com.lowdragmc.entitystudio.runtime.script.ScriptFile.write(file, rpcScript())) {
            throw new IllegalStateException("could not write the rpc script into " + file);
        }
        String ref = com.lowdragmc.entitystudio.runtime.script.ScriptFile.refFor(file);
        if (ref == null) {
            throw new IllegalStateException(file + " is not under the assets directory");
        }
        ESObject root = new ESObject("ScriptRpc");
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(new PlayerInputComponent());
        root.addComponent(new com.lowdragmc.entitystudio.runtime.control.ControllerComponent());
        var script = new com.lowdragmc.entitystudio.runtime.script.ScriptComponent();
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
    private static net.minecraft.nbt.CompoundTag rpcScript() {
        var graph = new com.lowdragmc.entitystudio.runtime.script.EsScriptGraph();
        var model = graph.graphModel;
        var begin = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsScriptNodes.BeginPlay.class,
                new org.joml.Vector2f(0, 0));
        var sw = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsScriptNodes.SwitchHasAuthority.class,
                new org.joml.Vector2f(200, 0));
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, begin, "next", sw, "trigger");
        var call = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsScriptNodes.CallServerRpc.class,
                new org.joml.Vector2f(400, 60));
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption(call, "name", "hello");
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, sw, "remote", call, "trigger");
        var setSent = setVar(model, "sent", call, "sent", 600, 60);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, call, "next", setSent, "trigger");

        var hello = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsScriptNodes.ServerRpc.class,
                new org.joml.Vector2f(0, 300));
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption(hello, "name", "hello");
        var hits = (com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase)
                model.createVariable(
                        "hits",
                        float.class,
                        0f,
                        com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind.LOCAL);
        var readHits = model.createVariableNode(hits, new org.joml.Vector2f(0, 450), null, null);
        var add = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode(
                model, com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode.class, new org.joml.Vector2f(200, 450));
        model.createWire(
                com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.port(
                        add, com.lowdragmc.kilagraph.graph.core.PortIds.in(1), true),
                readHits.getOutputPort());
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant(
                add, com.lowdragmc.kilagraph.graph.core.PortIds.in(2), 1f);
        var setHits = setVar(model, "hits", add, "out", 300, 300);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, hello, "next", setHits, "trigger");
        var setFrom = setVar(model, "from", hello, "sender", 500, 300);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, setHits, "next", setFrom, "trigger");
        var shout = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsScriptNodes.CallMulticastRpc.class,
                new org.joml.Vector2f(700, 300));
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption(shout, "name", "shout");
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, setFrom, "next", shout, "trigger");

        var shoutEntry = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsScriptNodes.MulticastRpc.class,
                new org.joml.Vector2f(0, 700));
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption(shoutEntry, "name", "shout");
        var yes = literal(model, "yes", 200, 800);
        var setShouted = setVar(model, "shouted", yes, "out", 400, 700);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, shoutEntry, "next", setShouted, "trigger");
        return model.serializeNBT(com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry());
    }

    /** A mover, an ability system component, and a script that reads its tags — see {@link #tagsScript}. */
    public static final ResourceLocation TAGS = PrefabLoader.defaultId("mp_tags");

    private static java.io.File tagsScriptFile() {
        return new java.io.File(
                com.lowdragmc.lowdraglib2.LDLib2.getAssetsDir(),
                "ldlib2/resources/global/MpTagsScript"
                        + com.lowdragmc.entitystudio.runtime.script.ScriptFile.EXTENSION);
    }

    private static void writeTags() {
        java.io.File file = tagsScriptFile();
        if (!com.lowdragmc.entitystudio.runtime.script.ScriptFile.write(file, tagsScript())) {
            throw new IllegalStateException("could not write the tags script into " + file);
        }
        String ref = com.lowdragmc.entitystudio.runtime.script.ScriptFile.refFor(file);
        if (ref == null) {
            throw new IllegalStateException(file + " is not under the assets directory");
        }
        ESObject root = new ESObject("Tags");
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(new PlayerInputComponent());
        root.addComponent(new com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent());
        var script = new com.lowdragmc.entitystudio.runtime.script.ScriptComponent();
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
    private static net.minecraft.nbt.CompoundTag tagsScript() {
        var graph = new com.lowdragmc.entitystudio.runtime.script.EsScriptGraph();
        var model = graph.graphModel;
        var tick = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode(
                model, com.lowdragmc.entitystudio.runtime.script.EsScriptNodes.Tick.class, new org.joml.Vector2f(0, 0));
        String result = com.lowdragmc.entitystudio.runtime.script.member.MemberNodes.RESULT;
        var dead = tagFunction(model, "hasMatchingGameplayTag", "tagToCheck", "state.dead", 200);
        var setDead = setVar(model, "dead", dead, result, 300, 0);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, tick, "next", setDead, "trigger");
        var phase = tagFunction(model, "hasMatchingGameplayTag", "tagToCheck", "boss.phase2", 400);
        var setPhase = setVar(model, "phase", phase, result, 500, 0);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, setDead, "next", setPhase, "trigger");
        var stateCount = tagFunction(model, "getGameplayTagCount", "gameplayTag", "state", 600);
        var setStateCount = setVar(model, "stateCount", stateCount, result, 700, 0);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(
                model, setPhase, "next", setStateCount, "trigger");
        var phaseCount = tagFunction(model, "getGameplayTagCount", "gameplayTag", "boss.phase2", 800);
        var setPhaseCount = setVar(model, "phaseCount", phaseCount, result, 900, 0);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(
                model, setStateCount, "next", setPhaseCount, "trigger");

        var changed = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addEvent(
                model,
                com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent.ON_TAG_CHANGED,
                new org.joml.Vector2f(0, 400));
        var setLast = setVar(model, "last", changed, "tag", 300, 400);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, changed, "next", setLast, "trigger");
        var setLastHeld = setVar(model, "lastHeld", changed, "held", 500, 400);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, setLast, "next", setLastHeld, "trigger");
        return model.serializeNBT(com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry());
    }

    /** One of the ability system's tag questions about this body, its one tag pin set. */
    private static com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel tagFunction(
            com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl model,
            String function,
            String pin,
            String tag,
            float x) {
        var node = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction(
                model,
                com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent.class,
                function,
                new org.joml.Vector2f(x, 150));
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant(node, pin, tag);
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
    private static java.io.File roleScriptFile() {
        return new java.io.File(
                com.lowdragmc.lowdraglib2.LDLib2.getAssetsDir(),
                "ldlib2/resources/global/MpRoleScript"
                        + com.lowdragmc.entitystudio.runtime.script.ScriptFile.EXTENSION);
    }

    private static void writeScriptRole() {
        java.io.File file = roleScriptFile();
        if (!com.lowdragmc.entitystudio.runtime.script.ScriptFile.write(file, roleScript())) {
            throw new IllegalStateException("could not write the role script into " + file);
        }
        String ref = com.lowdragmc.entitystudio.runtime.script.ScriptFile.refFor(file);
        if (ref == null) {
            throw new IllegalStateException(file + " is not under the assets directory");
        }
        ESObject root = new ESObject("ScriptRole");
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(new PlayerInputComponent());
        root.addComponent(new com.lowdragmc.entitystudio.runtime.control.ControllerComponent());
        var script = new com.lowdragmc.entitystudio.runtime.script.ScriptComponent();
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
    private static net.minecraft.nbt.CompoundTag roleScript() {
        var graph = new com.lowdragmc.entitystudio.runtime.script.EsScriptGraph();
        var model = graph.graphModel;
        var tick = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode(
                model, com.lowdragmc.entitystudio.runtime.script.EsScriptNodes.Tick.class, new org.joml.Vector2f(0, 0));
        var role = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction(
                model,
                com.lowdragmc.entitystudio.runtime.script.ScriptContext.class,
                "getNetRole",
                new org.joml.Vector2f(200, 150));
        var setRole = setVar(
                model, "role", role, com.lowdragmc.entitystudio.runtime.script.member.MemberNodes.RESULT, 200, 0);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, tick, "next", setRole, "trigger");
        var local = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction(
                model,
                com.lowdragmc.entitystudio.runtime.script.ScriptContext.class,
                "isLocallyControlled",
                new org.joml.Vector2f(400, 150));
        var setLocal = setVar(
                model, "local", local, com.lowdragmc.entitystudio.runtime.script.member.MemberNodes.RESULT, 400, 0);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, setRole, "next", setLocal, "trigger");
        var sw = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode(
                model,
                com.lowdragmc.entitystudio.runtime.script.EsScriptNodes.SwitchHasAuthority.class,
                new org.joml.Vector2f(600, 0));
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, setLocal, "next", sw, "trigger");
        var authority = literal(model, "authority", 800, -80);
        var remote = literal(model, "remote", 800, 80);
        var setAuthority = setVar(model, "branch", authority, "out", 1000, -80);
        var setRemote = setVar(model, "branch", remote, "out", 1000, 80);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, sw, "authority", setAuthority, "trigger");
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, sw, "remote", setRemote, "trigger");
        return model.serializeNBT(com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry());
    }

    /** {@code var = from.port}. */
    private static com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel setVar(
            com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl model,
            String var,
            com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel from,
            String port,
            float x,
            float y) {
        var set = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode(
                model, com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode.class, new org.joml.Vector2f(x, y));
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption(set, "varName", var);
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire(model, from, port, set, "value");
        return set;
    }

    /** A string constant: Trim with a constant input, which hands it back unchanged. */
    private static com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel literal(
            com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl model,
            String value,
            float x,
            float y) {
        var node = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode(
                model, com.lowdragmc.kilagraph.blueprint.nodes.string.TrimNode.class, new org.joml.Vector2f(x, y));
        com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant(node, "in", value);
        return node;
    }

    /**
     * A blade, switched on, over its body's head and noticing what it overlaps — {@code MpOverlapScenario}.
     * An attack volume is off until something lights it; this one is lit for good.
     *
     * <p>⚠️ <b>On the body's axis, not in front of it</b>: every machine places it by its own copy of the
     * body's facing, and the watcher's copy of the driver is turned by what the wire sends, not by the
     * driver's own input. Two blocks in front, the full run (2026-09-25) had the watcher's copy see an end
     * with no begin and its own attack find nothing, while the driver's and the server's agreed. Above
     * the head, so a pig brought to it touches no body either.
     */
    public static final ResourceLocation LIT_BLADE = PrefabLoader.defaultId("mp_lit_blade");

    private static void writeLitBlade() {
        ESObject root = new ESObject("LitBlade");
        ESObject blade = new ESObject("Blade");
        blade.transform().localPosition().set(0f, 2.8f, 0f);
        var collider = com.lowdragmc.entitystudio.runtime.collision.ColliderComponent.withProfile(
                com.lowdragmc.entitystudio.core.collision.CollisionProfiles.ATTACK_VOLUME,
                com.lowdragmc.entitystudio.core.collision.EsShape.sphere(0.9f),
                true);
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
     * A prefab carrying a single collider far above the body it rides.
     *
     * <p>⚠️ <b>Far above on purpose</b>, and it is what makes {@code es_mp_collider_hit} mean
     * something: with the volume anywhere near the body, vanilla's own reach check passes on its
     * own and the scenario would be green with the server-side reach hook deleted.
     *
     * <p>No mover and no input — this body is aimed at, not driven, and a mover would let it drift
     * out from under the volume between the aim and the click.
     */
    private static void writeHighCollider() {
        ESObject root = new ESObject("HighCollider");
        ESObject volume = new ESObject("HurtBox");
        volume.transform().localPosition().set(0f, 8f, 0f);
        var collider = new com.lowdragmc.entitystudio.runtime.collision.ColliderComponent();
        collider.shape().kind = com.lowdragmc.entitystudio.core.collision.EsShape.Kind.SPHERE;
        collider.shape().radius = 0.9f;
        volume.addComponent(collider);
        root.addChild(volume);
        if (!PrefabLoader.write(HIGH_COLLIDER, root)) {
            throw new IllegalStateException("could not write the fixture prefab " + HIGH_COLLIDER);
        }
    }

    /**
     * The tree: a mover, a script that says what the keys mean, and which key set is live.
     *
     * <p>Three components is the whole of "this player is EntityStudio's now" — there is no player
     * class, no possession record and no special case anywhere in the movement code. It is the same
     * trio {@code EsFixtures.createPlayerPrefab} writes for the solo suite, and it is kept a
     * separate asset rather than shared with it because that one is authored by a client-only
     * fixture class the dedicated server cannot load.
     *
     * <p>⚠️ <b>The script reference is filled in on a client and left empty on the server</b>, and
     * that asymmetry is correct rather than a hole: a script runs on the machine producing input and
     * nowhere else, and the server simulates from the request it is sent. The component set is
     * identical on both, which is what the replication slots are keyed by.
     *
     * <p>⚠️ It is also the thing that broke first. An input component with no script contributes
     * nothing at all, so a fixture missing it mounts fine, predicts fine, reports a mover — and
     * never moves. Two multi-client scenarios went red on the <i>watcher</i> with "the driver is not
     * strafing", which reads as a replication fault and was an authoring one.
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
        mover.setRigidBodies(
                physicsBackend
                        ? com.lowdragmc.entitystudio.runtime.movement.RigidBodyInteraction.PHYSICS
                        : com.lowdragmc.entitystudio.runtime.movement.RigidBodyInteraction.WALLS);
        root.addComponent(mover);

        var input = clientInputAssets();
        PlayerInputComponent playerInput = new PlayerInputComponent();
        playerInput.setOrientRotationToMovement(orientToMovement);
        root.addComponent(playerInput);
        root.addComponent(new com.lowdragmc.entitystudio.runtime.control.ControllerComponent());
        var script = new com.lowdragmc.entitystudio.runtime.script.ScriptComponent();
        if (input != null) {
            script.setScriptRef(input.scriptRef());
        }
        root.addComponent(script);
        var controls = new com.lowdragmc.entitystudio.runtime.input.InputContextComponent();
        if (input != null) {
            // the example's own context — the built-in controls plus its extra key. Left at its
            // default (the built-in controls alone) when the example could not be written, which is
            // still a prefab whose W walks rather than one bound to nothing.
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
     * The controls, on a client. Null on the server — see {@link #write}.
     *
     * <p>Behind a dist check and in a class of its own, because the writer goes through the editor's
     * asset library and this class is loaded by the dedicated server.
     */
    @org.jetbrains.annotations.Nullable
    private static com.lowdragmc.entitystudio.gui.editor.example.InputExample.Built clientInputAssets() {
        if (!net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) {
            return null;
        }
        return com.lowdragmc.entitystudio.client.uitest.mp.MpInputAssets.get();
    }

    /**
     * Removes a fixture prefab from this process's library, so a scenario can ask what a side that
     * does <b>not</b> have an asset does about it.
     *
     * @return whether the file was there to remove
     */
    public static boolean uninstall(ResourceLocation id) {
        java.io.File file = PrefabLoader.fileFor(id);
        boolean removed = file.isFile() && file.delete();
        EntityStudio.LOGGER.info("[mptest] {} {}", removed ? "removed" : "did not have", file);
        return removed;
    }

    /** Whether this process's library holds {@code id} — the question, asked directly. */
    public static boolean has(ResourceLocation id) {
        return PrefabLoader.fileFor(id).isFile();
    }
}
