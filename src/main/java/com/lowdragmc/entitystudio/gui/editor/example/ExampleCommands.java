package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.client.ClientCommands.point;
import static com.lowdragmc.entitystudio.client.ClientCommands.say;
import static com.lowdragmc.lowdraglib2.client.ClientCommands.createLiteral;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.prefab.HUDs;
import com.lowdragmc.entitystudio.dev.SequenceDemo;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

/**
 * What a development run adds to the client: {@code /es example …} and {@code /es feetlog}, and the examples' rigs
 * written in Java. Merged into the production {@code /es} ({@code client.ClientCommands}): brigadier joins two
 * registrations of one literal.
 *
 * <p>This package is left out of the jar (build.gradle), like {@code dev} and the tests, so a game as it ships has none
 * of it. The check on {@code production} is for a build that forgot to.
 */
@EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT)
public final class ExampleCommands {

    private ExampleCommands() {}

    @SubscribeEvent
    public static void onRegisterCommands(RegisterClientCommandsEvent event) {
        if (FMLEnvironment.production) {
            return;
        }
        event.getDispatcher()
                .register(createLiteral("es").then(exampleCommand()).then(feetLogCommand()));
    }

    @SubscribeEvent
    public static void onFrameRendered(RenderFrameEvent.Post event) {
        FeetLog.onFrame();
    }

    /** The examples' rigs written in Java, as a mod registers its own: there from the start, before any example. */
    @EventBusSubscriber(modid = EntityStudio.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class Setup {

        private Setup() {}

        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {
            if (FMLEnvironment.production) {
                return;
            }
            event.enqueueWork(() -> {
                SpiderRigExample.register();
                RigArmExample.register();
                DodgeExample.register();
            });
        }
    }

    /** {@code /es feetlog [seconds]} — see {@link FeetLog}. */
    private static LiteralArgumentBuilder<CommandSourceStack> feetLogCommand() {
        return createLiteral("feetlog")
                .executes(context -> {
                    FeetLog.armFor(10);
                    return 1;
                })
                .then(RequiredArgumentBuilder.<CommandSourceStack, Integer>argument(
                                "seconds", IntegerArgumentType.integer(1, 120))
                        .executes(context -> {
                            FeetLog.armFor(IntegerArgumentType.getInteger(context, "seconds"));
                            return 1;
                        }));
    }

    /**
     * {@code /es example <character|sword|ares_wither_queen|ribbon|skirt|…>}: builds an example into the open
     * project, and says what to do with it.
     *
     * <p>Why a command at all: an example's {@code install} is what the example is, a recipe over the imported model
     * rather than a binary, and the test scenarios were once its only callers. The examples could be asserted and not
     * tried: a person had no way to get one into a world.
     *
     * <p>Client-side, because building one writes assets into the editor's open project: the source model has to be in
     * that project's library already (import the {@code .glb} in the Resources panel first). A source that is not
     * there, or one missing a clip the recipe cannot do without, comes back as a message naming it rather than as a
     * stack trace in the log.
     */
    private static LiteralArgumentBuilder<CommandSourceStack> exampleCommand() {
        return createLiteral("example")
                .then(createLiteral("character").executes(context -> install(context.getSource(), Which.CHARACTER)))
                .then(createLiteral("first_person")
                        .executes(context -> install(context.getSource(), Which.FIRST_PERSON)))
                .then(createLiteral("sword").executes(context -> install(context.getSource(), Which.SWORD)))
                .then(createLiteral("ares_wither_queen")
                        .executes(context -> install(context.getSource(), Which.ARES_WITHER_QUEEN)))
                .then(createLiteral("ares_wither_queen_boss")
                        .executes(context -> install(context.getSource(), Which.ARES_WITHER_QUEEN_BOSS)))
                .then(createLiteral("snow_sword").executes(context -> install(context.getSource(), Which.SNOW_SWORD)))
                .then(createLiteral("execution").executes(context -> install(context.getSource(), Which.EXECUTION)))
                .then(createLiteral("ribbon").executes(context -> install(context.getSource(), Which.RIBBON)))
                .then(createLiteral("skirt").executes(context -> install(context.getSource(), Which.SKIRT)))
                .then(createLiteral("knockup").executes(context -> install(context.getSource(), Which.KNOCK_UP)))
                .then(createLiteral("leash").executes(context -> install(context.getSource(), Which.LEASH_TURN)))
                .then(createLiteral("spider").executes(context -> install(context.getSource(), Which.SPIDER)))
                .then(createLiteral("spider_rig").executes(context -> install(context.getSource(), Which.SPIDER_RIG)))
                .then(createLiteral("spider_rig_graph")
                        .executes(context -> install(context.getSource(), Which.SPIDER_RIG_GRAPH)))
                .then(createLiteral("rig_arm").executes(context -> install(context.getSource(), Which.RIG_ARM)))
                .then(createLiteral("full_body_ik_arm")
                        .executes(context -> install(context.getSource(), Which.FULL_BODY_IK_ARM)))
                .then(createLiteral("sword_strafe")
                        .executes(context -> install(context.getSource(), Which.SWORD_STRAFE)))
                .then(createLiteral("gas").executes(context -> install(context.getSource(), Which.GAS)))
                .then(createLiteral("java_gas").executes(context -> install(context.getSource(), Which.JAVA_GAS)))
                .then(createLiteral("watcher").executes(context -> install(context.getSource(), Which.WATCHER)))
                .then(createLiteral("hud").executes(context -> install(context.getSource(), Which.HUD)))
                .then(createLiteral("weapon").executes(context -> install(context.getSource(), Which.WEAPON)))
                .then(createLiteral("dodge").executes(context -> install(context.getSource(), Which.DODGE)))
                .then(createLiteral("blade").executes(context -> install(context.getSource(), Which.BLADE)))
                .then(createLiteral("katana").executes(context -> install(context.getSource(), Which.KATANA)))
                .then(createLiteral("replication").executes(context -> install(context.getSource(), Which.REPLICATION)))
                .then(createLiteral("physics").executes(context -> install(context.getSource(), Which.PHYSICS)))
                .then(createLiteral("cloth").executes(context -> install(context.getSource(), Which.CLOTH)))
                .then(createLiteral("custom_data").executes(context -> install(context.getSource(), Which.CUSTOM_DATA)))
                .then(createLiteral("sequence").executes(context -> install(context.getSource(), Which.SEQUENCE)))
                .then(createLiteral("sequence_rig_arm")
                        .executes(context -> install(context.getSource(), Which.SEQUENCE_RIG_ARM)))
                .then(createLiteral("sequence_wave")
                        .executes(context -> install(context.getSource(), Which.SEQUENCE_WAVE)));
    }

    /** Which example to build. */
    private enum Which {
        CHARACTER,
        /**
         * The same character, looked out of in first person as well: a camera on its head, its body drawn over the
         * view without the head, items on its hands — see {@link FirstPersonExample}.
         */
        FIRST_PERSON,
        SWORD,
        /**
         * The Wither Queen as a player transformation: every move an ability, the combo table their
         * tags — see {@code AresWitherQueenExample}.
         */
        ARES_WITHER_QUEEN,
        /** The Wither Queen as a boss, three phases: a state tree steering her moves — see {@code AresWitherQueenBoss}. */
        ARES_WITHER_QUEEN_BOSS,
        /**
         * The snow-parting blade: the queen's construction on another rig — light, heavy and war-art chains, the
         * light charge, the frost night slash, the special's hot blood, and a block that parries — see
         * {@code SnowSwordExample}.
         */
        SNOW_SWORD,
        /**
         * The snow sword with an execution: {@code G} on something near at a fifth of its health, prompted over its
         * head — a warped lunge and a sequence that kills — see {@code SnowSwordExecution}.
         */
        EXECUTION,
        /**
         * The physics ribbon. Needs no imported source: its rig and its mesh are built from code, so it works in an
         * empty project (see {@link RibbonExample}).
         */
        RIBBON,
        /**
         * The skirt: a locomotion character with twelve Anim Dynamics chains hanging off its pose — see
         * {@link SkirtExample}. Registers its own source: the file has three per-file import facts that a person would
         * otherwise have to answer in the Resources panel, and getting any of them wrong is silent.
         */
        SKIRT,
        /**
         * The worked movement graph — see {@link KnockUpExample}. Builds no prefab at all: it writes a graph into the
         * library for a person to open and read.
         */
        KNOCK_UP,
        /**
         * The worked turn graph — see {@link LeashTurnExample}. Also builds no prefab: it writes a graph a Walking
         * mode's Turn Generator can be pointed at.
         */
        LEASH_TURN,
        /** Eight legs of three and four bones, on the ground — see {@link SpiderExample}. */
        SPIDER,
        /** The same spider with no walk animation: a Control Rig steps its legs — see {@link SpiderRigExample}. */
        SPIDER_RIG,
        /** That spider again, its rig a graph of nodes run by the graph executor rather than a Java class. */
        SPIDER_RIG_GRAPH,
        /**
         * An arm of blocks a Control Rig component runs with no blueprint, reaching for a target its script moves —
         * see {@link RigArmExample}. Needs no imported source.
         */
        RIG_ARM,
        /**
         * An arm of blocks whose elbow bends one way only, reaching for a target with a Full Body IK node; its rig is
         * a graph asset to open in the rig editor — see {@link FullBodyIkArmExample}. Needs no imported source.
         */
        FULL_BODY_IK_ARM,
        /**
         * The sword character with its body locked to the camera and Orientation Warping wired in —
         * the same character, strafing.
         *
         * <p>A second prefab rather than a mode on the first, because what makes a character strafe is its controls'
         * {@code orientRotationToMovement}, which is authored per prefab. Install both and wear them in turn: that is
         * the A/B the node exists to win (doc 36 §9.16).
         */
        SWORD_STRAFE,
        /**
         * The gameplay layer with nothing else attached: an ability system, one attribute, one effect, one ability and
         * a key (doc 33 §6.1b, M1).
         *
         * <p>No model and no animation on purpose: this is the smallest thing that shows the funnel, and every other
         * example here is about how a character looks.
         */
        GAS,
        /**
         * The same gameplay layer, registered from Java instead of drawn (doc 33 §25).
         *
         * <p>It writes no gameplay file at all: the attribute set, the tags, the damage formula, three effects and the
         * ability are all registrations. The three files it does write are the input layer's, because
         * {@code BuiltinInputs} has no {@code define}, which is said out loud in {@link JavaGasExample} rather than
         * worked around.
         */
        JAVA_GAS,
        /** An NPC with an AI perception that goes to what it sees, hears and feels — see {@code PerceptionExample}. */
        WATCHER,
        /**
         * Two physics assets to open and simulate — yunling's skirt, sleeves, hair and charms, and mc_man as a ragdoll —
         * her character to walk about as, and props to spawn: see {@link PhysicsAssetExample}.
         */
        PHYSICS,
        /**
         * Two HUDs on one prefab worn beside the body: a first-person crosshair and a frame under vanilla's HUD — see
         * {@link HUDExample}. Worn on a mount of its own, not the body.
         */
        HUD,
        /**
         * A weapon worn beside the built-in player, changing its stance and adding two keys without replacing it — see
         * {@link ComposableWeaponExample}. Worn on a mount of its own, as the HUDs are. Needs no imported source.
         */
        WEAPON,
        /**
         * Dodges worn beside the built-in player, which no mover drives: sneak with a way held, B for a dash the view
         * steers, and Left Alt for the dash any way — see {@link DodgeExample}. Needs no imported source.
         */
        DODGE,
        /**
         * A blade animated in Blender on one armature with the built-in player, bending as the body swings it — see
         * {@link BladeWeaponExample}. Built from one export in the library's {@code sources/} folder.
         */
        BLADE,
        /**
         * A katana worn sheathed beside the built-in player, drawn, swung and put away with two keys, its moves
         * retargeted from hf_man — see {@link KatanaWeaponExample}. Built from two files in the library's
         * {@code sources/} folder.
         */
        KATANA,
        /**
         * A HUD showing a number only the server counts, sent to the wearer's client alone — see
         * {@link ReplicationExample}. Worn on a mount of its own, as the HUDs are.
         */
        REPLICATION,
        /**
         * A finisher played from a script: a sequence, the script that plays it on whoever hurts its body, and a dummy
         * to hit — see {@link SequenceExample}. Needs no imported source.
         */
        SEQUENCE,
        /**
         * The block arm, its Control Rig component's controls keyed by a sequence it plays on itself — see
         * {@link SequenceRigExamples#installArm}. Needs no imported source.
         */
        SEQUENCE_RIG_ARM,
        /**
         * The mc_man character in its idle, waving and nodding by a sequence laying rigs made from its skeleton over it
         * — see {@link SequenceRigExamples#installWave}.
         */
        SEQUENCE_WAVE,
        /**
         * A flag on a pole and a walking body wearing a cape, both cloth — see {@link ClothExample}. Needs no imported
         * source.
         */
        CLOTH,
        /**
         * Eleven spheres on one material, each its own colour from its renderer's custom primitive data, three of them
         * changed by a script — see {@link CustomDataExample}. Needs no imported source.
         */
        CUSTOM_DATA
    }

    private static int install(CommandSourceStack source, Which which) {
        try {
            // Handled before everything else and returning early: these are not prefabs, so none of
            // "wear it / spawn one" below says anything true about them. They are graphs, and what you do
            // with a graph is open it.
            if (which == Which.KNOCK_UP) {
                say(source, "built {n:" + KnockUpExample.install("KnockUp") + "}");
                point(
                        source,
                        "open it from the {n:Resources} panel, under {n:move_graph}: a worked movement graph — "
                                + "fifteen nodes that knock a body up 2.5 blocks and hang it at the top");
                point(
                        source,
                        "the {n:Proposed Move} node on the right carries the move's settings; everything left "
                                + "of it is the arc");
                point(
                        source,
                        "it runs when a script queues it: a {n:Queue Layered Move} node with this graph picked — "
                                + "the sword's throw-up ({c:/es example sword}) does exactly that");
                return 1;
            }
            if (which == Which.LEASH_TURN) {
                say(source, "built {n:" + LeashTurnExample.install("LeashTurn") + "}");
                point(
                        source,
                        "it is vanilla's turning, drawn: the body follows what it is asked to face at "
                                + "{n:Heading Rate}, and is dragged along whenever the camera gets more than {n:Leash} degrees "
                                + "ahead of it. Both are exposed variables");
                point(
                        source,
                        "to use it: {n:Inspector → Character Movement → es:walking → Turn Generator → Graph}, "
                                + "pick this asset, and its two variables appear as rows under it");
                point(source, "{n:Leashed To Look} is the same rule written in Java, for comparison");
                return 1;
            }
            if (which == Which.PHYSICS) {
                physics(source);
                return 1;
            }
            // early: two prefabs, each with its own way to be looked at
            if (which == Which.CLOTH) {
                cloth(source);
                return 1;
            }
            // early too: worn on a mount of its own beside the body, which the "wear it" below would replace
            if (which == Which.HUD) {
                hud(source);
                return 1;
            }
            if (which == Which.WEAPON) {
                weapon(source);
                return 1;
            }
            if (which == Which.DODGE) {
                dodge(source);
                return 1;
            }
            if (which == Which.BLADE) {
                blade(source);
                return 1;
            }
            if (which == Which.KATANA) {
                katana(source);
                return 1;
            }
            if (which == Which.REPLICATION) {
                replication(source);
                return 1;
            }
            // the file on disk first — an example is built from the model as it is now, not as it
            // was when the library last looked (SourceCache.checkAll says why that differs)
            int checked = SourceCache.checkAll();
            say(source, "checked " + checked + " source model(s) against their files");
            String prefab;
            List<String> next;
            // How it is meant to be worn. `replace` is CONTROL, so the prefab drives the body and
            // the player's own keys stop moving them — right for every prefab here that carries the
            // controls, and wrong for one that does not: the ribbon would stand still for ever while
            // W is held, because nothing on it is listening. None for an NPC, which is not to be worn.
            String mount = "replace";
            // How it is meant to be spawned: a plain studio_entity, or `alive` — a living body, which a hit hurts and
            // perception takes for a pawn. An NPC that is to feel a hit has to be the second
            String spawn = "/es spawn ";
            if (which == Which.RIBBON) {
                prefab = RibbonExample.install("Ribbon").toString();
                mount = "additive";
                next = List.of(
                        "spawn it and send it somewhere: {c:/es spawn " + prefab + "}, then {c:/es walk 4}",
                        "the ribbon has no animation at all: everything it does is the solver reacting to the body "
                                + "being carried");
            } else if (which == Which.SKIRT) {
                prefab = SkirtExample.install("Skirt").toString();
                // `replace`, not `skin`: the prefab has a mover and the player's controls on it, so it can
                // be driven, and being drawn walking is the point of giving it clips. Worn as a `skin` the
                // body would move on vanilla's legs and the character would stand in its idle while it
                // travelled.
                next = List.of(
                        "press {k:F5} and move — the character walks, runs and jumps on its own clips, and the skirt "
                                + "answers all of it",
                        "the panels stream back as you go, throw forward when you stop, drop on a jump and flare when "
                                + "you spin on the spot",
                        "⚠ it has no jump animation, so the airborne pose is a kneel standing in for one",
                        "{k:F3+B} draws every body and its arm",
                        "open the {n:Skirt" + SkirtExample.BLUEPRINT_SUFFIX + "} blueprint in the editor and put {n:"
                                + SkirtExample.ALPHA + "} to 0: it welds the skirt to the legs, for comparison");
            } else if (which == Which.SPIDER) {
                prefab = SpiderExample.install("Spider").toString();
                next = List.of(
                        "worn, press {k:F5} and drive it with {k:WASD} — eight feet on the ground is what there is to "
                                + "look at: walk it over a slab step and watch the body settle between them",
                        "or leave it to itself: {c:/es spawn " + prefab + "}, then {c:/es walk 2}");
            } else if (which == Which.SPIDER_RIG) {
                prefab = SpiderRigExample.install("SpiderRig").toString();
                next = List.of(
                        "worn, press {k:F5} and drive it with {k:WASD} — it has no walk animation: a Control Rig "
                                + "lifts each foot when the body has left it behind and puts it down on the ground "
                                + "ahead",
                        "turn on the spot, walk backwards, sprint, cross a step or a hole: a planted foot stays where "
                                + "it is until it lifts, whatever the body does",
                        "its blueprint {n:SpiderRigRig} is the idle clip, a {n:Control Rig} node and the output — and "
                                + "the rig is {n:" + SpiderRigExample.RIG + "}, written in Java",
                        "the rig's two variables are pins on that node: {n:Step Height} has a number typed on it, and "
                                + "{n:Body Height} is wired to the blueprint's {n:" + SpiderRigExample.BODY_HEIGHT
                                + "} variable — set that to 0.6 or -0.3 in the blueprint and the body rides higher "
                                + "or lower on the same legs",
                        "{c:/es example spider} is the same animal on its authored walk, for comparison");
            } else if (which == Which.SPIDER_RIG_GRAPH) {
                prefab = SpiderRigExample.installGraph("SpiderRigGraph").toString();
                next = List.of(
                        "worn, press {k:F5} and drive it with {k:WASD} — it walks exactly as {c:/es example "
                                + "spider_rig} does, and that is the point: the rig is the asset {n:SpiderRigGraph"
                                + SpiderRigExample.RIG_ASSET_SUFFIX
                                + "}, the same walk as a graph of nodes run by the graph executor, where the other "
                                + "is a Java class",
                        "the rig is a file in the library ({n:Resources → Animation → Control Rig}): a "
                                + "construction that stands a null at each foot, and a solve that walks, moves the "
                                + "body and reaches each leg in a loop. It is still there after a restart",
                        "its blueprint {n:SpiderRigGraphRig} names it on its Control Rig node and has the same two "
                                + "pins: set {n:" + SpiderRigExample.BODY_HEIGHT
                                + "} to 0.6 or -0.3 and the body rides higher or lower");
            } else if (which == Which.CUSTOM_DATA) {
                prefab = CustomDataExample.install("CustomData").toString();
                mount = null;
                next = List.of(
                        "step back a few blocks: eleven spheres on one material, drawn together, each its own colour. "
                                + "The bottom row's colours are each sphere's own, saved in the prefab; the top row's "
                                + "first has none set and reads 0, black",
                        "the top row's other three are changed every tick by the prefab's script {n:CustomDataScript}: "
                                + "{n:" + CustomDataExample.PULSE + "} glows and fades, {n:" + CustomDataExample.CYCLE
                                + "} runs through the colours, {n:" + CustomDataExample.BOUNCE + "} bobs up and down "
                                + "(its vertices, moved by the vertex stage)",
                        "open the shader graph {n:CustomData}: click {n:" + CustomDataExample.PAINT + "}, {n:"
                                + CustomDataExample.GLOW + "} or {n:" + CustomDataExample.LIFT
                                + "} on the blackboard — "
                                + "{n:Use Custom Primitive Data} is ticked, with the index each reads from",
                        "open the prefab {n:CustomData} and pick a sphere: its renderer has a {n:Custom Primitive Data "
                                + "Defaults} group, a row per parameter; change a colour and the sphere in the "
                                + "viewport follows. The material {n:CustomData} has no row for them");
            } else if (which == Which.RIG_ARM) {
                prefab = RigArmExample.install("RigArm").toString();
                mount = null;
                next = List.of(
                        "an arm of blocks turns to face the gold block and reaches for it, then draws back up, over "
                                + "and over: nothing of it is animation. A {n:Control Rig} component on its root runs "
                                + "the rig {n:" + RigArmExample.RIG + "}, written in Java, with no Animation Blueprint",
                        "open the prefab: on the component, four {n:Output} mappings put {n:Base}, {n:Upper}, "
                                + "{n:Lower} and {n:Hand} where the rig's bones are, and an {n:Input} mapping hands the "
                                + "rig's {n:" + RigArmExample.TARGET + "} control where {n:"
                                + RigArmExample.TARGET_OBJECT
                                + "} is",
                        "its script {n:RigArmScript} moves the gold block round in a circle every tick, and sets the "
                                + "rig's {n:" + RigArmExample.REACH + "} control with {n:Set Control Float}: that is "
                                + "how far the hand goes towards it",
                        "{c:/es debugger}, then pick the arm: the component's page has a {n:Control Rig} section with "
                                + "the rig's controls and what a frame of it costs; tick {n:Draw Bones} on the component "
                                + "to see its bones in the world");
            } else if (which == Which.FULL_BODY_IK_ARM) {
                prefab = FullBodyIkArmExample.install("FullBodyIkArm").toString();
                mount = null;
                next = List.of(
                        "the gold block sweeps round the arm, in close over its shoulder and round behind it, and the "
                                + "hand follows it every frame. Its elbow only ever bends forwards, as far as it is "
                                + "allowed: a {n:Full Body IK} node with a limit on the elbow, in the rig {n:FullBodyIkArm"
                                + FullBodyIkArmExample.RIG_SUFFIX
                                + "} (under {n:Animation → Control Rig})",
                        "open that rig and click the {n:Full Body IK} node: the preview draws each limited joint's "
                                + "range at the joint (a red fan for the elbow's turn about X), the line in it where "
                                + "the joint is now, and a yellow line where it prefers to bend",
                        "in {n:Details}, under {n:Values → Bone Settings}, change the elbow's {n:Max X} (or {n:Min X}): "
                                + "the fan follows as you type. {n:+} adds a setting for another bone; pick the bone "
                                + "and set its axes to {n:Free}, {n:Limited} or {n:Locked}",
                        "select the gold diamond {n:" + FullBodyIkArmExample.TARGET + "} in the preview and drag it: "
                                + "the arm reaches for it there. In the world the rig moves it by itself, because "
                                + "the prefab's script turns the rig's {n:" + FullBodyIkArmExample.SWEEP + "} "
                                + "variable on; tick {n:" + FullBodyIkArmExample.SWEEP + "}'s starting value in the "
                                + "rig to watch the sweep in the preview too");
            } else if (which == Which.GAS) {
                var built = GasExample.install("Gas");
                prefab = built.prefab().toString();
                next = List.of(
                        "worn, press {k:G} three times: each press asks the ability system to run the ability, its "
                                + "body applies an effect that takes one health, and {c:/es attr @s} reads what is left",
                        "press {k:G} again while it is still running and nothing happens — that refusal is the ability "
                                + "system doing its job, not a lost keystroke",
                        "press {k:H} once and read {c:/es attr @s}: for the first three quarters of a second the "
                                + "ability reads [waiting] and nothing has happened — its own graph sitting in a Wait, "
                                + "and a second press is refused while it does",
                        "then a poison lands that bites once a second for five, holds the tag {n:"
                                + GasExample.POISONED_TAG + "} while it is on, and stacks three deep",
                        "both abilities are assets: open {n:GasSwing} or {n:GasEnvenom} in the editor and the graph you "
                                + "see IS the ability",
                        "⚠ {n:es:health} is the real health bar now, so a fed body heals the damage back within a few "
                                + "seconds — set the {n:es:vanilla_healing} attribute to 0 on the body (or "
                                + "{c:/gamerule naturalRegeneration false}) if you want the numbers to sit still while "
                                + "you read them",
                        "every one of Minecraft's own behaviours is an attribute like that: {n:es:vanilla_armor}, "
                                + "{n:es:vanilla_resistance}, {n:es:vanilla_fall_damage} and the rest, 1 as Minecraft "
                                + "does it and 0 not at all — and being attributes, an effect can turn one for ten "
                                + "seconds and give it back",
                        "press {k:J}: an arcane bolt that costs " + (int) GasExample.MANA_PER_CAST + " of the {n:"
                                + GasExample.MANA + "} over the body's head and cools down for "
                                + (int) GasExample.ARCANE_COOLDOWN_SECONDS + " seconds",
                        "on a server the mana drops and the cooldown starts the moment you press, on your own client — "
                                + "the server's answer replaces them without spending twice — and {k:J} while it "
                                + "cools down is refused right there, with nothing sent");
            } else if (which == Which.JAVA_GAS) {
                prefab = JavaGasExample.install("JavaGas").toString();
                next = List.of(
                        "worn, press {k:K}: each press spends 2 of {n:esjava:vigour} and takes your attack power, less "
                                + "what your armour stops, off your health — and NONE of that is a file",
                        "{c:/es attr @s} shows the attribute set and the ability, both registered from Java, and the "
                                + "standard {n:ability.attack} tag the swing carries",
                        "open the {n:Resources} panel and look: no es_effect, no es_ability, no es_calculation and no "
                                + "es_attribute_set for this prefab, only an input action, a context and a two-block "
                                + "script — and that script's {n:Activate Ability} pin names something that exists "
                                + "only in code",
                        "compare with {c:/es example gas}: the same layer, drawn as assets");
            } else if (which == Which.SWORD_STRAFE) {
                // not oriented to its movement: the body stops turning to face its travel and stays on
                // the camera — which is what makes the character strafe, and what gives Orientation
                // Warping something to do
                var built = SwordCharacterExample.install("hf_man", SwordSet.HF_MAN, "HfManStrafe", false, true);
                prefab = built.prefabRef().toString();
                next = List.of(
                        "worn, press {k:F5} and hold {k:A} or {k:D}: the body stays on the camera and the LEGS turn "
                                + "to where it is going",
                        "then wear the ordinary one ({c:/es example sword}) and hold {k:A} again: same "
                                + "character, same animation, legs still pointing at the camera while it slides sideways",
                        "{k:F3+B} draws the three directions the warp is arguing about — red where the body goes, "
                                + "green where the legs were put");
            } else if (which == Which.SWORD) {
                var built = SwordCharacterExample.install("hf_man", SwordSet.HF_MAN, "HfMan", true);
                prefab = built.prefabRef().toString();
                // The perspective is part of the instructions, not a footnote: the combat context is
                // live in third person only (SwordInputExample.combat), so in first person the mouse is
                // vanilla's — which is the point, and which looks exactly like the example being broken
                // to somebody who was not told.
                // And the other half, the one a player hits first: that context takes both mouse
                // buttons away from vanilla while it is live, so behind the shoulder there is no mining,
                // placing, chest opening or eating. Discovering that by trying to open a door reads as
                // the mod having broken the game.
                next = List.of(
                        "press {k:F5} first — in third person {k:left click} attacks (chain it), {k:right click} is "
                                + "the heavy, {k:R} draws and sheathes, {k:V} dodges",
                        "⚠ the mouse belongs to the character there: mining, placing and using items are off until "
                                + "you press {k:F5} back to first person");
                if (!built.missingClips().isEmpty()) {
                    say(source, "⚠ built without " + built.missingClips() + " — whatever wanted them was left out");
                }
            } else if (which == Which.ARES_WITHER_QUEEN) {
                var built = AresWitherQueenExample.install();
                prefab = built.prefabRef().toString();
                String her = AresWitherQueenExample.PREFIX;
                next = List.of(
                        "press {k:F5} first — third person only. {k:WASD} walks four ways (she faces the camera), "
                                + "{k:Ctrl} runs",
                        "{k:left click}: tap four times for Normal A, tap three times then hold for Normal B, hold for "
                                + "the double slash",
                        "with {k:Ctrl} held a tap dashes and a hold throws the scythe; with {k:Shift} held a tap fires "
                                + "the small laser and a hold the big one",
                        "after the double slash, the scythe or the big laser, a tap goes straight to the third attack",
                        "{k:G} is the skill: tap for skill A, {k:Ctrl}+tap for B, {k:Shift}+tap for C, hold for the "
                                + "ultimate",
                        "{k:Left Alt} dodges whichever way you are holding; {k:right click} blocks while held — with "
                                + "{k:A} or {k:D} held it parries to that side, and still held the block comes up after",
                        "a press during a swing waits for its blow and then follows it; moving walks out of a swing's "
                                + "recovery",
                        "each key's moves are a combo graph — {n:" + her + "AttacksCombo} and {n:" + her
                                + "SkillsCombo}, a box per move and an arrow per way on — played by an ability in the {n:"
                                + her + "Moves} ability set: open one in the editor to see its moves, their montages "
                                + "and their windows",
                        "everything of hers is in the {n:" + built.folder() + "} folder of each resource panel, her "
                                + "tags with what each means in {n:" + her + "Tags}",
                        "⚠ the mouse is hers behind the shoulder: mining, placing and using items come back in first "
                                + "person");
            } else if (which == Which.SNOW_SWORD) {
                var built = SnowSwordExample.install();
                prefab = built.prefabRef().toString();
                String its = SnowSwordExample.PREFIX;
                next = List.of(
                        "press {k:F5} first — third person only. {k:WASD} walks four ways (the body faces the camera), "
                                + "{k:Ctrl} runs, {k:Space} jumps two blocks high",
                        "{k:left click}: tap four times for the light chain, hold for the light charge — and {k:R} "
                                + "while it winds up is the frost night slash",
                        "{k:R} four times is the heavy chain",
                        "the back side button ({k:mouse 4}): tap three times for the war arts, hold for the special, "
                                + "which leaves hot blood on you for " + (int) SnowSwordMoves.HOT_BLOOD_SECONDS
                                + " s — while it lasts the third war art is the forked one",
                        "{k:right click} blocks while held: a blow in its first quarter second is parried (the two "
                                + "parries by turns), and {k:R} after a parry is the slash; a blow of "
                                + (int) SnowSwordMoves.BIG_IMPACT + " or more throws you back",
                        "a press during a swing waits for it and then follows; moving walks out of a swing's recovery",
                        "every move is a Gameplay Ability in the {n:" + its + "Moves} ability set; everything of it is "
                                + "in the {n:" + built.folder() + "} folder of each resource panel, its tags with what "
                                + "each means in {n:" + its + "Tags}",
                        "struck by anything, your camera does not tilt — the hurt sound plays as ever: its "
                                + "{n:FollowCamera}'s {n:Hurt Tilt} is 0",
                        "⚠ the mouse is the blade's behind the shoulder: mining, placing and using items come back in "
                                + "first person");
            } else if (which == Which.EXECUTION) {
                var built = SnowSwordExecution.install();
                prefab = built.prefabRef().toString();
                String its = SnowSwordExecution.PREFIX;
                next = List.of(
                        "press {k:F5} first — third person only; every key of {c:/es example snow_sword} is there too",
                        "something to finish: {c:/es spawn alive " + built.dummyRef() + "} (a dummy), or any creature "
                                + "— a villager, an iron golem; hit it with the blade until it is at a fifth of its "
                                + "health or less ({c:/damage @e[type=minecraft:villager,limit=1,sort=nearest] 17} "
                                + "takes a villager there at once)",
                        "every body the blade strikes wears {n:" + SnowSwordExecution.PROMPT_PREFAB + "}: once it "
                                + "is that weak and you are within " + (int) SnowSwordExecution.RANGE + " blocks, "
                                + "{n:[G] Execute} shows over its head — on your screen only",
                        "{k:G}: the nearest such body is executed — you lunge to it (the war art's lunge, bent onto "
                                + "it by Motion Warping), the camera cuts in beside you, and the blow kills it whatever "
                                + "its health; nobody can hurt you while it plays",
                        "{k:G} with nothing weak enough near does nothing",
                        "the ability {n:" + its + "} (input id " + SnowSwordExecution.EXECUTE_INPUT
                                + ", in the ability set {n:" + its + "}) only finds the body and plays the sequence "
                                + "{n:" + its + "}; all of the execution is the sequence's — open it under "
                                + "{n:Animation → Sequence} and press {n:Preview in World}: the attacker's stand-in "
                                + "lunges onto the victim's",
                        "the lunge is the attacker's {n:Animation} section, the montage {n:" + its + "}; its "
                                + "{n:Warp Targets} put both of its Motion Warping windows on the {n:Victim} — drag "
                                + "an object's title onto a target's {n:Object} row to change it",
                        "the kill is the sequence's: its event key {n:" + SnowSwordExecution.EXECUTE_EVENT + "} picks "
                                + "the {n:Custom Script Event} of that name in its {n:Director Script} {n:" + its
                                + "Director}, and its {n:victim} and {n:attacker} rows pick which of the sequence's "
                                + "objects each body parameter gets; {n:Also in the Preview} is off, so previewing "
                                + "kills nobody",
                        "the prompt's script {n:" + its + "Prompt} uses {n:Get Local Player}: each client decides "
                                + "for its own player whether to show it",
                        "⚠ on Peaceful hostile creatures vanish at once: practise on the dummy, a villager or a golem");
            } else if (which == Which.ARES_WITHER_QUEEN_BOSS) {
                var built = AresWitherQueenBoss.install();
                prefab = built.prefabRef().toString();
                mount = null;
                spawn = "/es spawn alive ";
                next = List.of(
                        "⚠ spawn her alive, in survival ({c:/gamemode survival}), on Easy or harder "
                                + "({c:/difficulty easy}) — on Peaceful her blows do nothing and Minecraft takes her "
                                + "skeletons away at once; she passes creative and spectator players over, as "
                                + "Minecraft's mobs do",
                        "she sleeps until she sees or hears a player within " + (int) AresWitherQueenBoss.WAKE_RANGE
                                + " blocks or is struck, then shows her bar and makes her entrance — some twenty "
                                + "seconds, nothing getting through to her",
                        "she fights until she has known of nobody for " + (int) AresWitherQueenBoss.FORGETS_AFTER
                                + " seconds: her chain and her slashes near, the dash and the scythe further, the big "
                                + "laser far, skill B's heal when she is hurt, each skill on its cooldown",
                        "no blow staggers her while she moves; " + (int) AresWitherQueenBoss.MAX_POISE + " damage "
                                + "getting through breaks her, down five seconds",
                        "at three fifths of her health she breaks off and summons two wither skeletons; below a quarter "
                                + "she is berserk and casts her ultimate at you",
                        "her brain is the state tree {n:" + AresWitherQueenBoss.PREFIX + "Brain} in the {n:"
                                + built.queen().folder() + "} folder — open it to see her states, scores and "
                                + "conditions, and the {n:" + AresWitherQueenBoss.PREFIX + "*} nodes it uses");
            } else if (which == Which.WATCHER) {
                var sword = SwordCharacterExample.install("hf_man", SwordSet.HF_MAN, "HfMan", true);
                var built = PerceptionExample.install("hf_man", SwordSet.HF_MAN, "Watcher", sword);
                prefab = built.prefabRef().toString();
                mount = null;
                spawn = "/es spawn alive ";
                next = List.of(
                        "spawn it alive — don't wear it: it is an NPC, and a living body, so a hit hurts it. It goes "
                                + "for players only",
                        "walk into its view (" + (int) PerceptionExample.SIGHT_RADIUS + " blocks, 60 degrees either "
                                + "side of where it faces) and it comes to you",
                        "get " + (int) PerceptionExample.LOSE_SIGHT_RADIUS + " blocks away or out of sight and it goes "
                                + "to where it last saw you",
                        "make a noise behind it — break or place a block, or just walk, within 16 blocks — and it goes "
                                + "to look; hit it and it comes for you",
                        "{k:F3+E} on it draws its view cone, its hearing ring and what it perceives");
            } else if (which == Which.SEQUENCE) {
                var built = SequenceExample.install("Finisher");
                prefab = built.prefabRef().toString();
                mount = null;
                spawn = "/es spawn alive ";
                next = List.of(
                        "spawn it alive — don't wear it: its script waits to be damaged, and only a living body is",
                        "hit it: a finisher plays on the two of you, you its attacker and the dummy its victim — it is "
                                + "stood two blocks in front of you, turned to face you, and you look through the "
                                + "sequence's own camera for its " + (int) SequenceDemo.DURATION + " seconds",
                        "a hit that lands while it plays starts no second one: the script asks "
                                + "{n:Is Held By Sequence} first",
                        "the finisher is the sequence {n:Finisher}: open it from the {n:Resources} panel, under "
                                + "{n:Animation → Sequence}",
                        "its {n:blade} is a {n:Spawned Prefab} ({n:FinisherBlade}): its {n:Lifetime} row is when it is "
                                + "there, its {n:Attach} row keeps it on the attacker, and its {n:Tip} light is keyed "
                                + "by where it is on the blade (+ on its row lists the blade's own components)",
                        "the blow says {n:hit} carrying {n:damage: 4} (the event key on the sequence's own row): its "
                                + "{n:Director Script} {n:FinisherDirector} has a {n:Custom Script Event} {n:hit} whose "
                                + "{n:damage} parameter takes it, and whose {n:attacker} and {n:victim} body parameters "
                                + "take those objects' bodies; it hurts the victim and plays the camera move "
                                + "{n:" + SequenceExample.LURCH + "}, a sequence built in Java (under "
                                + "{n:Sequence → registered}). This command registers it: a mod would in its common "
                                + "setup, so after a restart run the command again or the blow plays no camera move",
                        "what plays it is {n:FinisherScript}, under {n:Scripts → Script}: {n:On Any Damage} → "
                                + "{n:Create Sequence Playback} → {n:Lay Out Sequence Between} → "
                                + "{n:Add Sequence Viewer} → {n:Play Sequence}",
                        "⚠ each hit takes its health as any hit does, and so does the blow: an empty hand gives the "
                                + "most tries");
            } else if (which == Which.SEQUENCE_RIG_ARM) {
                var built = SequenceRigExamples.installArm("SequenceRigArm");
                prefab = built.prefabRef().toString();
                mount = null;
                next = List.of(
                        "the arm reaches for the gold block as it flies round, draws back and reaches again, over "
                                + "and over: a sequence it plays on itself ({n:SequenceRigArmScript}: {n:Begin Play} → "
                                + "{n:Play Sequence}, and again {n:On Finished})",
                        "open the sequence {n:SequenceRigArm} (under {n:Animation → Sequence}): the {n:Control Rig} "
                                + "row on its object keys the rig of its {n:Control Rig} component, a row a control: "
                                + "{n:" + RigArmExample.REACH + "} and {n:" + RigArmExample.TARGET + "}",
                        "with the scene shown in the sequence editor, pick the object and click the gold diamond: "
                                + "drag its handles and let go, and a key of where it is goes in at the playhead; "
                                + "{n:K} on a row keys the control as it is",
                        "the gold block is put where the rig's target is by an {n:Output} mapping on the component "
                                + "(in {c:/es example rig_arm} an {n:Input} mapping hands it to the rig instead)");
            } else if (which == Which.SEQUENCE_WAVE) {
                var built = SequenceRigExamples.installWave("SequenceWave");
                prefab = built.prefabRef().toString();
                mount = null;
                next = List.of(
                        "it stands in its idle, raises its right arm and waves, nodding along, then lets the arm "
                                + "down, over and over: a sequence it plays on itself",
                        "open the sequence {n:SequenceWave}: two {n:Control Rig} rows, each a rig made from the "
                                + "body's skeleton ({n:FK}), a control a bone. The first keys {n:"
                                + SequenceRigExamples.ARM + "}'s turn, {n:Override}: the keys take the bone, the "
                                + "animation keeps the rest; its {n:Weight} brings it in and out. The second "
                                + "{n:Additive}: {n:" + SequenceRigExamples.HEAD + "}'s nod is added to the idle",
                        "pick a control's row, or click its blue ring on the body in the scene, and drag the "
                                + "handles: a key goes in where you let go. {n:Load Clip} on an FK row reads a clip "
                                + "into keys at the playhead");
            } else if (which == Which.FIRST_PERSON) {
                FirstPersonExample.Built built = FirstPersonExample.install("McManFirstPerson");
                prefab = built.prefabRef().toString();
                next = List.of(
                        "worn, in first person: you look out of its head, and looking down shows its body, legs and "
                                + "arms, with the head left out. {k:WASD} walks, {k:left click} attacks — the swing plays "
                                + "on the body you see",
                        "eat (a golden apple), draw a bow, block with a shield: its arms take the pose — a hand to the "
                                + "mouth, both arms out, the shield across the chest — and it walks at a fifth of the "
                                + "speed and starts no sprint while it does, as Minecraft does",
                        "in first person the items here are Minecraft's own, so they move as ever. {k:F5}: the same "
                                + "body from behind, with the items in its hands, the left-hand one mirrored",
                        "the other prefab, {c:/es mount @s body " + built.handsRef() + " replace}, shows the hand "
                                + "bones' own items in first person instead, Minecraft's hands off: draw the bow and "
                                + "look ahead",
                        "open the prefab: the camera on the {n:" + FirstPersonExample.HEAD + "} bone is for first "
                                + "person only and anchored to its object; the skinned mesh draws in the first-person layer "
                                + "({n:Perspective}) and hides the head there ({n:Hidden In First Person}); the blueprint's "
                                + "Event Graph compares the item functions' answers with {n:Equals}, its {n:type} set "
                                + "to the enum");
            } else {
                var built = CharacterExample.install("mc_man", ClipSet.MC_MAN, "McMan", true);
                prefab = built.prefabRef().toString();
                next = List.of("{k:WASD} walks, {k:Space} jumps, {k:left click} attacks");
            }
            say(source, "built {n:" + prefab + "}");
            if (mount != null) {
                point(source, "wear it: {c:/es mount @s body " + prefab + " " + mount + "}");
                point(source, "or spawn one to look at: {c:" + spawn + prefab + "}");
            } else {
                point(source, "spawn one: {c:" + spawn + prefab + "}");
            }
            say(source, "then:");
            next.forEach(line -> point(source, line));
            return 1;
        } catch (RuntimeException e) {
            // The message, not the stack: every way this fails is something the person can fix —
            // the source model is not in the project, or it has no clip for a role the recipe needs.
            source.sendFailure(Component.literal("[es] could not build the example: " + e.getMessage()));
            return 0;
        }
    }

    /** Builds {@link HUDExample} and says how to wear it and what each of its two HUDs shows. */
    private static void hud(CommandSourceStack source) {
        var built = HUDExample.install("ExampleHud");
        say(source, "built {n:" + built.prefab() + "}");
        point(source, "wear it: {c:/es mount @s " + HUDExample.MOUNT + " " + built.prefab() + "}");
        say(source, "then:");
        point(
                source,
                "the crosshair is the HUD's own and vanilla's is hidden — its {n:Hidden GUI Layers}; press {k:F5} and it"
                        + " is gone — its {n:Perspective} is first person");
        point(
                source,
                "the dark frame round the screen is drawn under vanilla's HUD: the hotbar sits on top of it — its {n:Layer}");
        point(
                source,
                "{k:F1} hides both, as it hides vanilla's HUD; bind {n:"
                        + Component.translatable(HUDs.TOGGLE_KEY.getName()).getString()
                        + "} to a key of its own in Controls to hide just the HUDs");
        point(
                source,
                "the crosshair and the frame are UI templates: open {n:" + built.crosshair() + "} or {n:"
                        + built.frame() + "} from the {n:Resources} panel, change them, save, and the screen follows");
        point(source, "take it off: {c:/es unmount @s " + HUDExample.MOUNT + "}");
    }

    /** Builds {@link BladeWeaponExample} and says how to wear it beside the built-in player. */
    private static void blade(CommandSourceStack source) {
        var built = BladeWeaponExample.install("Blade");
        String mount = BladeWeaponExample.MOUNT;
        say(source, "built {n:" + built.prefab() + "} from {n:" + BladeWeaponExample.FILE + "}");
        point(
                source,
                "wear the built-in player, unless you already do: {c:/es mount @s " + PlayerPrefab.ID_STRING + "}");
        point(source, "then the blade beside it: {c:/es mount @s " + mount + " " + built.prefab() + " additive}");
        point(
                source,
                "or open it in the editor and press Play: its Pre-mounts put the built-in player on first, and it on "
                        + mount);
        say(source, "then, in third person ({k:F5}):");
        point(
                source,
                "the blade is in the right hand: its rig is attached to the body's, and its {n:Follow Pose} takes the "
                        + "body's bones");
        point(
                source,
                "{k:R}: the slash, one montage on the body. The arm swings, the blade bends back and whips through: "
                        + "its own bones take the montage's tracks for them. The blade plays nothing itself");
        point(source, "take it off with {c:/es unmount @s " + mount + "}");
    }

    /** Builds {@link DodgeExample} and says how to wear it beside the built-in player and what to try. */
    private static void dodge(CommandSourceStack source) {
        var built = DodgeExample.install();
        String mount = DodgeExample.MOUNT;
        say(source, "built {n:" + built.prefab() + "}");
        point(
                source,
                "wear the built-in player, unless you already do: {c:/es mount @s " + PlayerPrefab.ID_STRING + "}");
        point(source, "then the dodges beside it: {c:/es mount @s " + mount + " " + built.prefab() + " additive}");
        point(
                source,
                "or open it in the editor and press Play: its Pre-mounts put the built-in player on first, and it on "
                        + mount);
        say(source, "then, in third person ({k:F5}):");
        point(
                source,
                "hold {k:W}, {k:A}, {k:S} or {k:D}, then press sneak ({k:Shift}): a dodge that way from where you"
                        + " look. Forward is a long dash, the others a short step. The body is the built-in player's"
                        + " crouch, slid: watch which way it goes. The way first: sneak pressed with it or before it"
                        + " does nothing, and with two ways held only one goes. Sneak still sneaks, so while it is held"
                        + " a dodge stops at a ledge");
        point(
                source,
                "stand still and turn the view a little past the body: the feet stay, the head turns. {k:B}: the"
                        + " dash sets off where you look, not where the body was, and the body turns to it");
        point(
                source,
                "walk sideways with {k:A} for a moment, the body turned toward the walk, then sneak: still straight"
                        + " to the left of where you look");
        point(
                source,
                "move the mouse during a dash: {k:W} and sneak keeps the way it set off; {k:B} is the same dash with"
                        + " its play allowing the turn, and the mouse steers it");
        point(
                source,
                "hold any way, {k:W} and {k:A} together too, then press {k:Left Alt}: the body turns that way and"
                        + " makes the forward dash, while the camera and the head keep looking ahead; after it the body"
                        + " comes back round to where you look. Nothing held dashes straight ahead. The head turns at"
                        + " most 75 degrees from the body, so dashing to the side or back it cannot face quite ahead");
        point(source, "take it off with {c:/es unmount @s " + mount + "}");
    }

    /** Builds {@link KatanaWeaponExample} and says how to wear it beside the built-in player. */
    private static void katana(CommandSourceStack source) {
        var built = KatanaWeaponExample.install("Katana");
        String mount = KatanaWeaponExample.MOUNT;
        say(
                source,
                "built {n:" + built.prefab() + "} from {n:" + KatanaWeaponExample.FILE + "} and the moves of {n:"
                        + KatanaWeaponExample.SOURCE + "}");
        point(
                source,
                "wear the built-in player, unless you already do: {c:/es mount @s " + PlayerPrefab.ID_STRING + "}");
        point(source, "then the katana beside it: {c:/es mount @s " + mount + " " + built.prefab() + " additive}");
        point(
                source,
                "or open it in the editor and press Play: its Pre-mounts put the built-in player on first, and it on "
                        + mount);
        say(source, "then, in third person ({k:F5}):");
        point(
                source,
                "the sheath hangs at the left hip with the blade in it; walk, and the body walks as it always did");
        point(
                source,
                "{k:G}: draw. At the montage's {n:Grip} notify the blade is attached to the right hand and the armed "
                        + "stance ({n:" + built.stance() + "}, in {n:UpperBodyPose}) comes on; walk, and the legs "
                        + "walk under it");
        point(source, "{k:R}: a slash, only while the blade is out");
        point(source, "{k:G} again: put it away. At {n:Sheath} the blade goes back into the sheath and the stance off");
        point(
                source,
                "the moves are hf_man's, played on the built-in player through the IK Retargeter {n:"
                        + built.retargeter() + "}: open it from the {n:Resources} panel");
        point(source, "take it off with {c:/es unmount @s " + mount + "}");
    }

    /** Builds {@link ComposableWeaponExample} and says how to wear it beside the built-in player. */
    private static void weapon(CommandSourceStack source) {
        var built = ComposableWeaponExample.install("Weapon");
        String mount = ComposableWeaponExample.MOUNT;
        say(source, "built {n:" + built.prefab() + "}");
        point(
                source,
                "wear the built-in player, unless you already do: {c:/es mount @s " + PlayerPrefab.ID_STRING
                        + "} (with no mount ID, it goes on the body)");
        point(source, "then wear the weapon beside it: {c:/es mount @s " + mount + " " + built.prefab() + "}");
        point(
                source,
                "or open it in the editor and press Play: its Pre-mounts put the built-in player on first, and it on "
                        + mount);
        say(source, "then, in third person ({k:F5}):");
        point(
                source,
                "standing and walking are a crouched guard now: the blueprint {n:" + built.stance() + "} fills the "
                        + "built-in player's {n:Idle} and {n:Move} layers. Sneaking, swimming, climbing and the rest "
                        + "are still the player's own: it left those layers empty");
        point(
                source,
                "the main hand's arm is drawn back ({n:MainHandHold}), holding something or not: the weapon is "
                        + "what it holds. The off hand keeps its own grip; if your main hand is the left, the arms "
                        + "swap");
        point(source, "{k:R}: a thrust on the upper-body slot. Walk while you press it: the legs go on walking");
        point(
                source,
                "{k:Z}: the riptide spin on the full-body slot, legs and head included. Walk while you press it: "
                        + "the legs stop walking");
        point(
                source,
                "a blow from in front, {c:/es looks flinch front}, throws your whole body back; one from behind, "
                        + "{c:/es looks flinch back}, is still the player's own flinch: its Hit Reaction fills the "
                        + "one cell and not the other");
        point(
                source,
                "staggered, {c:/es looks stagger 2}, you are sent spinning for as long as it lasts, where the player "
                        + "alone reels");
        point(
                source,
                "take it off with {c:/es unmount @s " + mount + "}: the stance, the keys, the abilities and the hit "
                        + "reactions all go with it");
        point(
                source,
                "after a restart, run this command again before wearing it: its two abilities are registered from "
                        + "Java as it builds");
    }

    /** Builds {@link ClothExample} and says how to see each of its two cloths. */
    private static void cloth(CommandSourceStack source) {
        var built = ClothExample.install("Cloth");
        say(source, "built {n:" + built.flag() + "} and {n:" + built.cape() + "}");
        point(
                source,
                "the flag: {c:/es spawn " + built.flag() + "} — held along its pole, and it brings a breeze of its "
                        + "own that blows it out and keeps it fluttering");
        point(
                source,
                "the cape: {c:/es spawn " + built.cape() + "}, then {c:/es walk 3} — it streams back as the body "
                        + "walks and lies over the capsule on its back; {c:/es walk 0} stops the body, and the cape "
                        + "swings forward");
        point(
                source,
                "the breeze is the {n:Wind Source} on the flag's {n:" + built.breeze() + "} object, just upwind of "
                        + "the flag: a {n:Point} wind reaching " + (int) ClothExample.WIND_RADIUS
                        + " blocks, so it blows that flag and nothing farther off; open {n:" + built.flag()
                        + "} in the prefab editor, untick the wind source's {n:Enabled} on {n:" + built.breeze()
                        + "} and save, and the flag hangs still");
        point(
                source,
                "{k:F3+B} draws each cloth's surface and what it hits ({k:F3+V} until it says cloth); "
                        + "{c:/es cloth show} lists the other views, and {c:/es cloth show max_distances}, "
                        + "{c:/es cloth show wind}, {c:/es cloth show tethers}… add them");
        point(
                source,
                "the cloths are {n:" + built.flagCloth() + "} and {n:" + built.capeCloth() + "} in the {n:Resources} "
                        + "panel: a skinned mesh renderer's {n:Cloth} row puts one on the mesh it was made for");
    }

    /** Builds {@link ReplicationExample} and says how to wear it and where the number comes from. */
    private static void replication(CommandSourceStack source) {
        var built = ReplicationExample.install("ExampleReplication");
        say(source, "built {n:" + built.prefab() + "}");
        point(source, "wear it: {c:/es mount @s " + ReplicationExample.MOUNT + " " + built.prefab() + "}");
        say(source, "then:");
        point(
                source,
                "the box at the top left counts once a second; only the server counts — its {n:Seconds} variable is"
                        + " replicated to the wearer's client alone ({n:Replication: Owner Only})");
        point(
                source,
                "what writes the label is the script's {n:On Rep Notify} for {n:Seconds}, run when the server's new"
                        + " value arrives: open {n:" + built.script() + "} from the {n:Resources} panel to read it");
        point(source, "take it off: {c:/es unmount @s " + ReplicationExample.MOUNT + "}");
    }

    private static void physics(CommandSourceStack source) {
        SourceCache.checkAll();
        var built = PhysicsAssetExample.install("Example");
        say(
                source,
                built.ragdoll().isEmpty()
                        ? "built {n:" + built.yunling() + "}"
                        : "built {n:" + built.yunling() + "} and {n:" + built.ragdoll() + "}");
        if (!built.ragdollSkipped().isEmpty()) {
            say(source, "⚠ no ragdoll: " + built.ragdollSkipped());
        }
        say(source, "in the editor:");
        point(
                source,
                "open one from the {n:Resources} panel, under {n:Physics Assets}, and press {n:Simulate} "
                        + "({k:Alt+I})");
        point(
                source,
                "{n:ExampleYunling}: her body walks and her skirt, sleeves, hair, ribbons and charms simulate — "
                        + "try {n:Simulation → Test Motion} → {n:Walk in a Circle}, {n:Run Back and Forth} or {n:Jump}");
        point(
                source,
                "set {n:Solver Type} to {n:World} in the {n:Physics Asset} tab and Simulate again for her as a "
                        + "ragdoll");
        point(
                source,
                "{n:ExampleRagdoll}: mc_man falls; {k:Ctrl+left click} pokes, {k:Ctrl+right click} drags, the "
                        + "bar under the viewport pauses and looks back");
        point(
                source,
                built.walk().isEmpty()
                        ? "⚠ yunling has no clips of her own and {n:snow_sword.glb} is not in the library to lend her its "
                                + "walk: she stands still — the test motions still move her"
                        : "her preview plays the snow sword's walk; any of its clips fits her (attacks, run, jump…): pick one "
                                + "in her {n:Details → Preview Animation}");
        say(
                source,
                "props, each spawned three blocks ahead of you — {k:F3+B} shows their bodies and joints, the "
                        + "debugger ({k:F3+E}) each one's numbers:");
        for (var prop : built.props()) {
            say(source, prop.what() + ": {c:/es spawn " + prop.ref() + "}");
            prop.tryIt().forEach(line -> point(source, line));
        }
        if (!built.character().isEmpty()) {
            say(
                    source,
                    "walk about as her: {c:/es mount @s body " + built.character() + " replace}, then {k:F5} — "
                            + "the snow sword's keys and moves");
            point(source, "or spawn one to look at: {c:/es spawn " + built.character() + "}");
            point(
                    source,
                    "her blueprint's {n:Rigid Body} node simulates her asset in World Space: her skirt, sleeves, "
                            + "hair and charms trail as she goes and are pushed by blocks, other creatures and rigid bodies");
            point(
                    source,
                    "worn, in third person: {k:G} falls down as a ragdoll and gets up again, {k:V} shoves her, "
                            + "{k:H} strikes her left arm — flung, pulled back by a Physical Animation, the animation's again "
                            + "after 3 s");
            point(
                    source,
                    "⚠ seen on your own client only: down, mobs push her about but go through her, as the "
                            + "server moving them has no ragdoll of her");
        }
        if (!built.physicsCharacter().isEmpty()) {
            say(
                    source,
                    "her with the physics backend — a rigid body the physics moves, Unreal's ChaosMover: "
                            + "{c:/es mount @s body " + built.physicsCharacter() + " replace}");
            point(
                    source,
                    "walk into a barrel and she pushes it; into the lamp post and it leans; over the seesaw and "
                            + "it tips — each with the force her drive has, as Unreal's ChaosMover character");
            point(source, "stand on a barrel and walk: her steps push it back under her");
            point(
                    source,
                    "swim to a bank and she climbs out, up a ladder, into flight — her modes as with the default "
                            + "backend; ⚠ up a ladder she goes about two thirds faster for now");
        }
    }
}
