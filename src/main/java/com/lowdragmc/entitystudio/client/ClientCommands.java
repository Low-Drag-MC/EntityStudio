package com.lowdragmc.entitystudio.client;

import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.ClipSet;
import com.lowdragmc.entitystudio.gui.editor.example.KnockUpExample;
import com.lowdragmc.entitystudio.gui.editor.example.GasExample;
import com.lowdragmc.entitystudio.gui.editor.example.PerceptionExample;
import com.lowdragmc.entitystudio.gui.editor.example.RibbonExample;
import com.lowdragmc.entitystudio.gui.editor.example.SkirtExample;
import com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.SwordSet;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.ui.EditorWindow;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.List;

import static com.lowdragmc.lowdraglib2.client.ClientCommands.createLiteral;

@OnlyIn(Dist.CLIENT)
public class ClientCommands {

    @SuppressWarnings("unchecked")
    public static <S> List<LiteralArgumentBuilder<S>> createClientCommands() {
        return List.of(
                (LiteralArgumentBuilder<S>) exampleCommand(),
                (LiteralArgumentBuilder<S>) spikesCommand(),
                (LiteralArgumentBuilder<S>) feetLogCommand(),
                (LiteralArgumentBuilder<S>) debuggerCommand(),
                (LiteralArgumentBuilder<S>) createLiteral("entitystudio_editor").executes(context -> {
                    if (Platform.getMinecraftServer() != null && !Platform.getMinecraftServer().isSingleplayer()) {
                        context.getSource().sendFailure(Component.literal("This command can only be used in singleplayer"));
                        return 0;
                    }
                    var minecraft = Minecraft.getInstance();
                    if (minecraft.player == null) return 0;
                    // Asked before EditorWindow#open, which would build a second editor beside the one
                    // already open: a window-hosted editor is not in the minimized map open() reads.
                    var alreadyOpen = EditorWindow.osWindowOf(ESEditor.WINDOW_ID);
                    if (alreadyOpen != null && alreadyOpen.isOpen()) {
                        alreadyOpen.window().focus();
                        return 1;
                    }
                    var editorWindow = EditorWindow.open(ESEditor.WINDOW_ID, ESEditor::new);
                    // ⚠️ The id before it is shown: `elementsById` is filled when hosting registers the
                    // tree, so an id set afterwards leaves "#es_editor" unfindable to the uitests.
                    editorWindow.setId("es_editor");
                    // A window of its own where one can be opened, a game-window screen otherwise.
                    editorWindow.show();
                    return 1;
                })
        );
    }

    /**
     * {@code /entitystudio_debugger} — the debugger (ability system, mover, and whatever else is
     * registered), in a window of its own.
     *
     * <p>⚠️ Says so when it cannot open one. A second operating-system window is not guaranteed
     * (headless, or a platform that refuses), and a command that did nothing would be
     * indistinguishable from a broken one. {@code F3 + E} is the overlay that needs no window.
     */
    private static LiteralArgumentBuilder<CommandSourceStack> debuggerCommand() {
        return createLiteral("entitystudio_debugger").executes(context -> {
            if (com.lowdragmc.entitystudio.client.debug.DebuggerWindow.open()) {
                return 1;
            }
            context.getSource().sendFailure(Component.literal(
                    "[es] no second window is available here — press F3+E for the overlay instead"));
            return 0;
        });
    }

    /** {@code /entitystudio_feetlog [seconds]} — see {@link FeetLog}. */
    private static LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> feetLogCommand() {
        return createLiteral("entitystudio_feetlog")
                .executes(context -> {
                    FeetLog.armFor(10);
                    return 1;
                })
                .then(com.mojang.brigadier.builder.RequiredArgumentBuilder
                        .<net.minecraft.commands.CommandSourceStack, Integer>argument("seconds",
                                com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 120))
                        .executes(context -> {
                            FeetLog.armFor(com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(context, "seconds"));
                            return 1;
                        }));
    }

    /**
     * <b>{@code /entitystudio_spikes [ms|off]} — records frames that took too long, and what this
     * mod was doing during them.</b>
     *
     * <p>⚠️⚠️⚠️ It exists because a slow frame was <b>unobservable</b>. Everything
     * {@link StudioProfiler} reports is divided by the frame count, so one 200 ms frame in a window
     * of two hundred moves every number by a millisecond — the hitch a player can see has no reading
     * anywhere. F3 shows that a frame was slow; nothing showed <i>whose</i> it was.
     *
     * <p>⭐ <b>What it answers first is "is it us".</b> Each line carries the whole frame's wall clock
     * and our share of it side by side, so a 180 ms frame with 0.9 ms of EntityStudio in it ends the
     * investigation on this side — that is a collection, a chunk, or a shader being compiled.
     *
     * <p><b>Off unless asked</b>, and off is not a cheaper path through the same code: the recording
     * hangs off {@code StudioProfiler.onFrame}, which returns on its {@code enabled} flag before
     * reaching any of it. With no threshold set, this file changes nothing about a frame.
     */
    @SuppressWarnings("unchecked")
    private static LiteralArgumentBuilder<CommandSourceStack> spikesCommand() {
        return ((LiteralArgumentBuilder<CommandSourceStack>) createLiteral("entitystudio_spikes"))
                .executes(context -> report(context.getSource()))
                .then(com.mojang.brigadier.builder.LiteralArgumentBuilder
                        .<CommandSourceStack>literal("off")
                        .executes(context -> {
                            StudioProfiler.watchSpikes(0);
                            context.getSource().sendSystemMessage(
                                    Component.literal("[es] frame spikes: off"));
                            return 1;
                        }))
                .then(com.mojang.brigadier.builder.RequiredArgumentBuilder
                        .<CommandSourceStack, Double>argument("ms",
                                com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(1))
                        .executes(context -> {
                            double ms = com.mojang.brigadier.arguments.DoubleArgumentType
                                    .getDouble(context, "ms");
                            StudioProfiler.watchSpikes(ms);
                            context.getSource().sendSystemMessage(Component.literal(
                                    "[es] frame spikes: watching for frames over " + ms
                                            + " ms. Play until it stutters, then run "
                                            + "/entitystudio_spikes to read them back."));
                            return 1;
                        }));
    }

    private static int report(CommandSourceStack source) {
        var spikes = StudioProfiler.spikes();
        if (!StudioProfiler.watchingSpikes() && spikes.isEmpty()) {
            source.sendSystemMessage(Component.literal(
                    "[es] frame spikes: off. /entitystudio_spikes <ms> to start — 50 is a good "
                            + "first threshold on a 60 fps target."));
            return 0;
        }
        if (spikes.isEmpty()) {
            source.sendSystemMessage(Component.literal(
                    "[es] frame spikes: watching, nothing over the threshold yet."));
            return 1;
        }
        source.sendSystemMessage(Component.literal(
                "[es] " + spikes.size() + " slow frame(s), worst first:"));
        for (var spike : spikes) {
            source.sendSystemMessage(Component.literal("  " + spike));
        }
        return spikes.size();
    }

    /**
     * <b>{@code /entitystudio_example <character|sword|ares_wither_queen|ribbon|skirt|…>} — builds an example
     * into the open project</b>, and says what to do with it.
     *
     * <p>Why a command exists at all: {@code CharacterExample.install} and its sword counterpart are
     * what the two example characters <i>are</i> — a recipe over the imported model rather than a
     * binary — and until this they were only ever called by the test scenarios. So the examples could
     * be asserted and not <b>tried</b>: there was no way for a person to get one into a world, which
     * is no way to ship an example.
     *
     * <p>Client-side, because building one writes assets into the editor's open project: the source
     * model has to be in that project's library already (import the {@code .glb} in the Resources
     * panel first). A source that is not there, or one missing a clip the recipe cannot do without,
     * comes back as a message naming it rather than as a stack trace in the log.
     */
    private static LiteralArgumentBuilder<CommandSourceStack> exampleCommand() {
        return createLiteral("entitystudio_example")
                .then(createLiteral("character").executes(context -> install(context.getSource(), Which.CHARACTER)))
                .then(createLiteral("sword").executes(context -> install(context.getSource(), Which.SWORD)))
                .then(createLiteral("ares_wither_queen")
                        .executes(context -> install(context.getSource(), Which.ARES_WITHER_QUEEN)))
                .then(createLiteral("ares_wither_queen_boss")
                        .executes(context -> install(context.getSource(), Which.ARES_WITHER_QUEEN_BOSS)))
                .then(createLiteral("snow_sword")
                        .executes(context -> install(context.getSource(), Which.SNOW_SWORD)))
                .then(createLiteral("ribbon").executes(context -> install(context.getSource(), Which.RIBBON)))
                .then(createLiteral("skirt").executes(context -> install(context.getSource(), Which.SKIRT)))
                .then(createLiteral("knockup").executes(context -> install(context.getSource(), Which.KNOCK_UP)))
                .then(createLiteral("leash").executes(context -> install(context.getSource(), Which.LEASH_TURN)))
                .then(createLiteral("spider").executes(context -> install(context.getSource(), Which.SPIDER)))
                .then(createLiteral("sword_strafe").executes(context -> install(context.getSource(), Which.SWORD_STRAFE)))
                .then(createLiteral("gas").executes(context -> install(context.getSource(), Which.GAS)))
                .then(createLiteral("java_gas").executes(context -> install(context.getSource(), Which.JAVA_GAS)))
                .then(createLiteral("watcher").executes(context -> install(context.getSource(), Which.WATCHER)))
                .then(createLiteral("physics").executes(context -> install(context.getSource(), Which.PHYSICS)));
    }

    /**
     * Which example to build. A name rather than the {@code boolean} this was when there were two of
     * them — the third one is what makes "the other one" stop meaning anything.
     */
    private enum Which {
        CHARACTER, SWORD,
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
         * The physics ribbon. ⚠️ The only one that needs <b>no imported source</b>: its rig and its mesh
         * are built from code, so it works in an empty project (see {@link RibbonExample}).
         */
        RIBBON,
        /**
         * The skirt: a locomotion character with twelve Anim Dynamics chains hanging off its pose —
         * see {@link SkirtExample}. ⚠️ The only one that <b>registers its own source</b>: the file has
         * three per-file import facts that a person would otherwise have to answer in the Resources
         * panel, and getting any of them wrong is silent.
         */
        SKIRT,
        /**
         * The worked movement graph — see {@link KnockUpExample}. ⚠️ The only one that builds no
         * prefab at all: it writes a graph into the library for a person to open and read.
         */
        KNOCK_UP,
        /**
         * The worked <b>turn</b> graph — see {@link com.lowdragmc.entitystudio.gui.editor.example.LeashTurnExample}.
         * Also builds no prefab: it writes a graph a Walking mode's Turn Generator can be pointed at.
         */
        LEASH_TURN,
        /** Eight legs of three and four bones, on the ground — see {@link SpiderExample}. */
        SPIDER,
        /**
         * The sword character with its body locked to the camera and Orientation Warping wired in —
         * the same character, strafing.
         *
         * <p>⚠️ A second prefab rather than a mode on the first, because what makes a character
         * strafe is its controls' {@code orientRotationToMovement}, which is authored per prefab.
         * Install both and wear them in turn: that is the A/B the node exists to win (doc 36 §9.16).
         */
        SWORD_STRAFE,
        /**
         * <b>The gameplay layer with nothing else attached</b> — an ability system, one attribute,
         * one effect, one ability and a key (doc 33 §6.1b, M1).
         *
         * <p>⚠️ No model and no animation on purpose: this is the smallest thing that shows the
         * funnel, and every other example here is about how a character looks.
         */
        GAS,
        /**
         * <b>The same gameplay layer, registered from Java instead of drawn</b> — doc 33 §25.
         *
         * <p>⚠️ It writes <b>no gameplay file at all</b>: the attribute set, the tags, the damage
         * formula, three effects and the ability are all registrations. The three files it does
         * write are the input layer's, because {@code BuiltinInputs} has no {@code define} — which
         * is said out loud in {@link JavaGasExample} rather than worked around.
         */
        JAVA_GAS,
        /** An NPC with an AI perception that goes to what it sees, hears and feels — see {@code PerceptionExample}. */
        WATCHER,
        /**
         * Two physics assets to open and simulate — yunling's skirt, sleeves, hair and charms, and mc_man as a ragdoll,
         * see {@code PhysicsAssetExample}. No prefab: what you do with a physics asset is open it.
         */
        PHYSICS
    }

    private static int install(CommandSourceStack source, Which which) {
        try {
            // ⚠️ Handled before everything else and returning early: this one is not a prefab, so
            // none of "wear it / spawn one" below says anything true about it. It is a graph, and
            // what you do with a graph is open it.
            if (which == Which.KNOCK_UP) {
                String graph = KnockUpExample.install("KnockUp");
                source.sendSystemMessage(Component.literal("[es] built " + graph));
                source.sendSystemMessage(Component.literal(
                        "[es] open it from the Resources panel, under move_graph — it is a worked "
                                + "movement graph: fifteen nodes that knock a body up 2.5 blocks and "
                                + "hang it at the top. The Proposed Move node on the right carries "
                                + "the move's settings; everything left of it is the arc"));
                source.sendSystemMessage(Component.literal(
                        "[es] it runs when a script queues it: a Queue Layered Move node with this "
                                + "graph picked — the sword's throw-up (/entitystudio_example sword) does exactly that"));
                return 1;
            }
            // ⚠️ Same shape, and this one IS reachable from an author's prefab: point a Walking
            // mode's Turn Generator at it (Inspector -> Character Movement -> es:walking -> Turn
            // Generator -> Graph), and the drawing becomes how that body turns.
            if (which == Which.LEASH_TURN) {
                String graph = com.lowdragmc.entitystudio.gui.editor.example.LeashTurnExample
                        .install("LeashTurn");
                source.sendSystemMessage(Component.literal("[es] built " + graph));
                source.sendSystemMessage(Component.literal(
                        "[es] it is vanilla's turning, drawn: the body follows what it is asked to "
                                + "face at Heading Rate, and is dragged along whenever the camera "
                                + "gets more than Leash degrees ahead of it. Both are exposed "
                                + "variables"));
                source.sendSystemMessage(Component.literal(
                        "[es] to use it: Inspector -> Character Movement -> es:walking -> Turn "
                                + "Generator -> Graph, pick this asset, and its two variables "
                                + "appear as rows under it. 'Leashed To Look' is the same rule "
                                + "written in Java, for comparison"));
                return 1;
            }
            if (which == Which.PHYSICS) {
                com.lowdragmc.entitystudio.gui.editor.importer.SourceCache.checkAll();
                var built = com.lowdragmc.entitystudio.gui.editor.example.PhysicsAssetExample.install("Example");
                source.sendSystemMessage(Component.literal(built.ragdoll().isEmpty() ? "[es] built " + built.yunling()
                        : "[es] built " + built.yunling() + " and " + built.ragdoll()));
                if (!built.ragdollSkipped().isEmpty()) {
                    source.sendSystemMessage(Component.literal("[es] no ragdoll: " + built.ragdollSkipped()));
                }
                source.sendSystemMessage(Component.literal(
                        "[es] open one from the Resources panel, under Physics Assets, and press Simulate (Alt+I). "
                                + "ExampleYunling: her body walks and her skirt, sleeves, hair, ribbons and charms simulate — "
                                + "try Simulation -> Test Motion -> Walk in a Circle, Run Back and Forth or Jump; set Solver Type "
                                + "to World in the Physics Asset tab and Simulate again for her as a ragdoll. "
                                + "ExampleRagdoll: mc_man falls; Ctrl+left pokes, Ctrl+right drags, the bar under the viewport "
                                + "pauses and looks back"));
                if (built.walk().isEmpty()) {
                    source.sendSystemMessage(Component.literal("[es] yunling has no clips of her own and snow_sword.glb is "
                            + "not in the library to lend her its walk: she stands still — the test motions still move her"));
                } else {
                    source.sendSystemMessage(Component.literal("[es] her preview plays the snow sword's walk; any of its "
                            + "clips fits her (attacks, run, jump…): pick one in her Details -> Preview Animation"));
                }
                source.sendSystemMessage(Component.literal("[es] a barrel that is a rigid body:  /es spawn "
                        + built.crate() + "  — it lands three blocks ahead; walk into it to push it, jump on it, knock "
                        + "it off a ledge, drop a ragdoll on it. Spawn a few and stack them"));
                source.sendSystemMessage(Component.literal("[es] and one with a lid on a hinge:  /es spawn "
                        + built.lidCrate() + "  — push it over and the lid swings open about its back edge"));
                if (!built.character().isEmpty()) {
                    source.sendSystemMessage(Component.literal("[es] walk about as her:  /es mount @s body "
                            + built.character() + " replace  then F5 — the snow sword's keys and moves; her blueprint's "
                            + "Rigid Body node simulates her asset in World Space, so her skirt, sleeves, hair and charms "
                            + "trail as she goes and are pushed by blocks, other creatures and rigid bodies. Or spawn one "
                            + "to look at:  /es spawn " + built.character()));
                    source.sendSystemMessage(Component.literal("[es] worn, in third person: G falls down as a ragdoll "
                            + "and gets up again, V shoves her, H strikes her left arm — flung, pulled back by a Physical "
                            + "Animation, the animation's again after 3 s. Seen on your own client only: down, mobs push "
                            + "her about but go through her, as the server moving them has no ragdoll of her"));
                }
                return 1;
            }
            // the file on disk first — an example is built from the model as it is now, not as it
            // was when the library last looked (SourceCache.checkAll says why that differs)
            int checked = com.lowdragmc.entitystudio.gui.editor.importer.SourceCache.checkAll();
            source.sendSystemMessage(Component.literal("[es] checked " + checked + " source model(s) against their files"));
            String prefab;
            String next;
            // ⚠️ How it is meant to be worn. `replace` is CONTROL, so the prefab DRIVES the body and
            // the player's own keys stop moving them — right for every prefab here that carries the
            // controls, and wrong for one that does not: the ribbon would stand still for ever while
            // W is held, because nothing on it is listening. None for an NPC, which is not to be worn.
            String mount = "replace";
            // ⚠️ How it is meant to be spawned: a plain studio_entity, or `alive` — a living body, which a hit hurts and
            // perception takes for a pawn. An NPC that is to feel a hit has to be the second
            String spawn = "/es spawn ";
            if (which == Which.RIBBON) {
                prefab = RibbonExample.install("Ribbon").toString();
                mount = "additive";
                next = "spawn it and send it somewhere: /es spawn " + prefab + "  then  /es walk 4 — "
                        + "the ribbon has no animation at all, so everything it does is the solver "
                        + "reacting to the body being carried";
            } else if (which == Which.SKIRT) {
                prefab = SkirtExample.install("Skirt").toString();
                // ⚠️ `replace` now, where this used to be `skin`. The difference is not the skirt: the
                // prefab has a mover and the player's controls on it, so it can be driven, and being
                // drawn walking is the whole point of giving it clips. Worn as a `skin` the body would
                // move on vanilla's legs and the character would stand in its idle while it travelled.
                next = "press F5 and move — the character walks, runs and jumps on its own clips, and "
                        + "the skirt answers all of it: the panels stream back as you go, throw forward "
                        + "when you stop, drop on a jump and flare when you spin on the spot. ⚠️ it has "
                        + "no jump animation, so the airborne pose is a kneel standing in for one. "
                        + "F3+B draws every body and its arm; opening the Skirt"
                        + SkirtExample.BLUEPRINT_SUFFIX + " blueprint in the editor and putting "
                        + SkirtExample.ALPHA + " to 0 welds the skirt to the legs for comparison";
            } else if (which == Which.SPIDER) {
                prefab = com.lowdragmc.entitystudio.gui.editor.example.SpiderExample
                        .install("Spider").toString();
                next = "wear it and drive it: /es mount @s body " + prefab + " replace  then F5 and "
                        + "WASD — eight feet on the ground is what there is to look at, so walk it "
                        + "over a slab step and watch the body settle between them. Or leave it to "
                        + "itself: /es spawn " + prefab + "  then  /es walk 2";
            } else if (which == Which.GAS) {
                var built = GasExample.install("Gas");
                prefab = built.prefab().toString();
                next = "wear it and press G: /es mount @s body " + prefab + " replace  then G, three "
                        + "times. Each press asks the ability system to run the ability, the ability's "
                        + "body applies an effect that takes one health, and /es attr @s reads what is "
                        + "left. Press G again while it is still running and nothing happens — that "
                        + "refusal is the ability system doing its job, not a lost keystroke. Then "
                        + "press H once and read /es attr @s: for the first three quarters of a "
                        + "second the ability reads [waiting] and nothing has happened - that is its "
                        + "own graph sitting in a Wait, and a second press is refused while it does "
                        + "- and then a poison lands that bites once a second for five, holds the "
                        + "tag " + GasExample.POISONED_TAG + " while it is on, and stacks three "
                        + "deep. Both abilities are assets: open GasSwing or GasEnvenom in the "
                        + "editor and the graph you see IS the ability. NOTE: es:health is the real "
                        + "health bar now, so a fed body heals the damage back within a few seconds "
                        + "- set the es:vanilla_healing attribute to 0 on the body (or /gamerule "
                        + "naturalRegeneration false) if you want the numbers to sit still while "
                        + "you read them. Every one of Minecraft's own behaviours is an attribute "
                        + "like that: es:vanilla_armor, es:vanilla_resistance, es:hurt_cooldown_ticks "
                        + "and the rest, 1 as Minecraft does it and 0 not at all - and because they "
                        + "are attributes, an effect can turn one for ten seconds and give it back. "
                        + "Then press J: an arcane bolt that costs " + (int) GasExample.MANA_PER_CAST
                        + " of the " + GasExample.MANA + " over the body's head and cools down for "
                        + (int) GasExample.ARCANE_COOLDOWN_SECONDS + " seconds. On a server the mana "
                        + "drops and the cooldown starts the moment you press, on your own client - "
                        + "the server's answer replaces them without spending twice - and pressing J "
                        + "while it cools down is refused right there, with nothing sent";
            } else if (which == Which.JAVA_GAS) {
                prefab = com.lowdragmc.entitystudio.gui.editor.example.JavaGasExample
                        .install("JavaGas").toString();
                next = "wear it and press K: /es mount @s body " + prefab + " replace  then K. "
                        + "Each press spends 2 of esjava:vigour and takes attack power minus armour "
                        + "off your health - and NONE of that is a file. /es attr @s shows the "
                        + "attribute set, the ability and the state.swung tag, all of them "
                        + "registered from Java. Open the Resources panel and look: there is no "
                        + "es_effect, no es_ability, no es_calculation and no es_attribute_set for "
                        + "this prefab, only an input action, a context and a two-block script - and "
                        + "that script's Activate Ability pin names something that exists only in "
                        + "code. Compare with /entitystudio_example gas, which is the same layer "
                        + "drawn as assets";
            } else if (which == Which.SWORD_STRAFE) {
                // not oriented to its movement: the body stops turning to face its travel and stays on
                // the camera — which is what makes the character strafe, and what gives Orientation
                // Warping something to do
                var built = SwordCharacterExample.install("hf_man", SwordSet.HF_MAN, "HfManStrafe", false, true);
                prefab = built.prefabRef().toString();
                next = "wear it and compare: /es mount @s body " + prefab + " replace  then F5 and "
                        + "hold A or D. The body stays on the camera and the LEGS turn to where it is "
                        + "going. Then wear the ordinary one (/entitystudio_example sword) and hold A "
                        + "again: same character, same animation, legs still pointing at the camera "
                        + "while it slides sideways. F3+B draws the three directions the warp is "
                        + "arguing about — red where the body goes, green where the legs were put";
            } else if (which == Which.SWORD) {
                var built = SwordCharacterExample.install("hf_man", SwordSet.HF_MAN, "HfMan", true);
                prefab = built.prefabRef().toString();
                // ⚠️ The perspective is part of the instructions, not a footnote: the combat context is
                // live in third person only (SwordInputExample.combat), so in first person the mouse is
                // vanilla's — which is the point, and which looks exactly like the example being broken
                // to somebody who was not told.
                // ⚠️⚠️ And the other half of it, which is the half a player hits first: that context
                // takes BOTH mouse buttons away from vanilla while it is live, so behind the shoulder
                // there is no mining, placing, chest opening or eating. Discovering that by trying to
                // open a door reads as the mod having broken the game.
                next = "press F5 first — in third person left click attacks (chain it), right click is "
                        + "the heavy, R draws and sheathes, V dodges; the mouse belongs to the character "
                        + "there, so mining, placing and using items are off until you press F5 back to "
                        + "first person";
                if (!built.missingClips().isEmpty()) {
                    source.sendSystemMessage(Component.literal(
                            "[es] built without " + built.missingClips() + " — whatever wanted them was left out"));
                }
            } else if (which == Which.ARES_WITHER_QUEEN) {
                var built = com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenExample.install();
                prefab = built.prefabRef().toString();
                next = "press F5 first — third person only. WASD walks four ways (she faces the camera), "
                        + "ctrl runs. Left click: tap four times for Normal A, tap three times then hold for "
                        + "Normal B, hold for the double slash; with ctrl held a tap dashes and a hold throws "
                        + "the scythe, with shift held a tap fires the small laser and a hold the big one. "
                        + "After the double slash, the scythe or the big laser a tap goes straight to the "
                        + "third attack. G is the skill: tap for skill A, ctrl+tap for B, shift+tap for C, "
                        + "hold for the ultimate. Left alt dodges whichever way you are holding, right "
                        + "click blocks while held — with A or D held it parries to that side, and still "
                        + "held the block comes up after. A press during a swing waits for its blow and then "
                        + "follows it; moving walks out of a swing's recovery. Each key's moves are a combo "
                        + "graph — " + com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenExample.PREFIX
                        + "AttacksCombo and " + com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenExample.PREFIX
                        + "SkillsCombo, a box per move and an arrow per way on — played by an ability in the "
                        + com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenExample.PREFIX
                        + "Moves ability set — open one in the editor to see its moves, their montages and their windows; "
                        + "everything of hers is in the " + built.folder() + " folder of each resource "
                        + "panel, her tags with what each means in " + com.lowdragmc.entitystudio.gui.editor
                        .example.AresWitherQueenExample.PREFIX + "Tags. "
                        + "⚠️ The mouse is hers behind the shoulder: mining, placing and using items come "
                        + "back in first person";
            } else if (which == Which.SNOW_SWORD) {
                var built = com.lowdragmc.entitystudio.gui.editor.example.SnowSwordExample.install();
                prefab = built.prefabRef().toString();
                next = "press F5 first — third person only. WASD walks four ways (the body faces the camera), "
                        + "ctrl runs, space jumps two blocks high. Left click: tap four times for the light chain, "
                        + "hold for the light charge — and R while it winds up is the frost night slash. R four "
                        + "times is the heavy chain. The back side button (mouse 4): tap three times for the war "
                        + "arts, hold for the special, which leaves hot blood on you for "
                        + (int) com.lowdragmc.entitystudio.gui.editor.example.SnowSwordMoves.HOT_BLOOD_SECONDS
                        + " s — while it lasts the third war art is the forked one. Right click blocks while held: "
                        + "a blow in its first quarter second is parried (the two parries by turns), and R after a "
                        + "parry is the slash; a blow of "
                        + (int) com.lowdragmc.entitystudio.gui.editor.example.SnowSwordMoves.BIG_IMPACT
                        + " or more throws you back. A press during a swing waits for it and then follows; moving "
                        + "walks out of a swing's recovery. Every move is a Gameplay Ability in the "
                        + com.lowdragmc.entitystudio.gui.editor.example.SnowSwordExample.PREFIX
                        + "Moves ability set; everything of it is in the " + built.folder() + " folder of each "
                        + "resource panel, its tags with what each means in "
                        + com.lowdragmc.entitystudio.gui.editor.example.SnowSwordExample.PREFIX + "Tags. "
                        + "Struck by anything, your camera does not tilt — the hurt sound plays as ever: "
                        + com.lowdragmc.entitystudio.gui.editor.example.SnowSwordExample.PREFIX + "Feel, the first "
                        + "attribute set of its ability system, sets "
                        + com.lowdragmc.entitystudio.core.ability.VanillaRule.HURT_SHAKE.attribute() + " to 0. "
                        + "⚠️ The mouse is the blade's behind the shoulder: mining, placing and using items come "
                        + "back in first person";
            } else if (which == Which.ARES_WITHER_QUEEN_BOSS) {
                var built = com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenBoss.install();
                prefab = built.prefabRef().toString();
                mount = null;
                spawn = "/es spawn alive ";
                next = "spawn her alive, in survival, on Easy or harder — on Peaceful her blows do nothing and "
                        + "Minecraft takes her skeletons away at once; she passes creative and spectator players over, "
                        + "as Minecraft's mobs do. She sleeps until she sees or hears a player within "
                        + (int) com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenBoss.WAKE_RANGE
                        + " blocks or is struck, then shows her bar and makes her entrance — some twenty seconds, "
                        + "nothing getting through to her — and fights until she has known of nobody for "
                        + (int) com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenBoss.FORGETS_AFTER
                        + " seconds: her chain and her slashes near, the dash and the "
                        + "scythe further, the big laser far, skill B's heal when she is hurt, each skill on its "
                        + "cooldown. No blow staggers her while she moves; "
                        + (int) com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenBoss.MAX_POISE
                        + " damage getting through breaks her, down five seconds. At three fifths of her health she "
                        + "breaks off and summons two wither skeletons; below a quarter she is berserk and casts her "
                        + "ultimate at you. Her brain is the state tree "
                        + com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenBoss.PREFIX + "Brain in the "
                        + built.queen().folder() + " folder — open it to see her states, scores and conditions, and the "
                        + com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenBoss.PREFIX + "* nodes it uses";
            } else if (which == Which.WATCHER) {
                var sword = SwordCharacterExample.install("hf_man", SwordSet.HF_MAN, "HfMan", true);
                var built = PerceptionExample.install("hf_man", SwordSet.HF_MAN, "Watcher", sword);
                prefab = built.prefabRef().toString();
                mount = null;
                spawn = "/es spawn alive ";
                next = "spawn it alive — don't wear it: it is an NPC, and a living body, so a hit hurts it. It goes "
                        + "for players only. Walk into its view (" + (int) PerceptionExample.SIGHT_RADIUS + " blocks, "
                        + "60 degrees either side of where it faces) and it comes to you; get "
                        + (int) PerceptionExample.LOSE_SIGHT_RADIUS + " blocks away or out of sight and it goes to "
                        + "where it last saw you; make a noise behind it — break or place a block, or just walk, "
                        + "within 16 blocks — and it goes to look; hit it and it comes for you. F3+E on it draws its view cone, its "
                        + "hearing ring and what it perceives";
            } else {
                var built = CharacterExample.install("mc_man", ClipSet.MC_MAN, "McMan", true);
                prefab = built.prefabRef().toString();
                next = "WASD walks, space jumps, left click attacks";
            }
            source.sendSystemMessage(Component.literal("[es] built " + prefab));
            if (mount != null) {
                source.sendSystemMessage(Component.literal(
                        "[es] wear it:  /es mount @s body " + prefab + " " + mount));
                source.sendSystemMessage(Component.literal("[es] or spawn one to look at:  " + spawn + prefab));
            } else {
                source.sendSystemMessage(Component.literal("[es] spawn one:  " + spawn + prefab));
            }
            source.sendSystemMessage(Component.literal("[es] then: " + next));
            return 1;
        } catch (RuntimeException e) {
            // ⚠️ The message, not the stack: every way this fails is something the person can fix —
            // the source model is not in the project, or it has no clip for a role the recipe needs.
            source.sendFailure(Component.literal("[es] could not build the example: " + e.getMessage()));
            return 0;
        }
    }
}
