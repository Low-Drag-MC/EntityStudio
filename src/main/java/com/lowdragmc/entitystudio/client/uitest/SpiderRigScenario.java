package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.debug.DebugSection;
import com.lowdragmc.entitystudio.client.debug.DebuggerWindow;
import com.lowdragmc.entitystudio.client.debug.builtin.ControlRigDebugSection;
import com.lowdragmc.entitystudio.client.render.ControlRigDebugRenderer;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ControlRigNode;
import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.RigDrawing;
import com.lowdragmc.entitystudio.core.controlrig.RigGraphLogic;
import com.lowdragmc.entitystudio.core.controlrig.locomotion.RigLocomotor;
import com.lowdragmc.entitystudio.core.controlrig.locomotion.RigWalkUnits;
import com.lowdragmc.entitystudio.core.controlrig.locomotion.WalkingRig;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.ESAnimGraphView;
import com.lowdragmc.entitystudio.gui.editor.controlrig.RigDebugSession;
import com.lowdragmc.entitystudio.gui.editor.controlrig.RigRunView;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigEditorGraph;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphNode;
import com.lowdragmc.entitystudio.gui.editor.example.SpiderExample;
import com.lowdragmc.entitystudio.gui.editor.example.SpiderRigExample;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphPanel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.Arrays;
import java.util.UUID;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>A spider walked by a Control Rig, driven by a person.</b> {@link SpiderRigExample} is built, worn and walked
 * with W along a one-block ledge while the rig is read every frame.
 *
 * <p>What it is here to catch is each link between "a rig written in Java" and "legs that walk in the world": the
 * rig named by the node is found and runs, it finds all six legs, the feet step (a rig whose world transform never
 * moved would stand still and pass every check about sliding), a planted foot stays where it was planted, the legs
 * reach the feet they are given, and the feet over the ledge come down a block higher than the ones beside it.
 *
 * <p>What it cannot say is whether it looks like walking: the screenshots are for that.
 *
 * <p>Read from the client thread between frames, and only what the walker keeps as plain numbers: the rig's
 * hierarchy works out transforms as they are asked for, so asking from here would be writing to it.
 */
@LDLRegisterClient(
        name = "es_spider_rig",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SpiderRigScenario implements UIScenario {

    private static final String NAME = "SpiderRigTest";
    private static final String PREFAB = "es.spider_rig.prefab";
    private static final String START_POS = "es.spider_rig.start";
    private static final String STATS = "es.spider_rig.stats";
    private static final String NPC_STATS = "es.spider_rig.npc_stats";
    private static final String GRAPH_PREFAB = "es.spider_rig.graph_prefab";
    private static final String GRAPH_STATS = "es.spider_rig.graph_stats";
    private static final String MARKS_BEFORE = "es.spider_rig.marks_before";
    private static final int LEGS = 6;
    /** The height the player stands at on the course: the top of its floor. Set when the course is laid. */
    private static final int[] FLOOR_Y = {0};

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "world", "runtime", "animation", "control_rig")
                .guiScale(2)
                .scenarioTimeoutMs(600_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.timeoutMs(60_000).waitUntil("the library can see the spider's clips", ctx -> SpiderExample.clipsReady());
        s.settleMs(1500).step("build the spider whose legs a rig walks", ctx -> {
            ctx.put(PREFAB, SpiderRigExample.install(NAME).toString());
            // the rig as a file in the library, which the game then reads back and compiles
            ctx.put(GRAPH_PREFAB, SpiderRigExample.installGraph(NAME + "Graph").toString());
            ctx.log("prefab " + ctx.get(PREFAB) + ", and with its rig a graph " + ctx.get(GRAPH_PREFAB));
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        s.server("stand the player on open ground", sc -> {
            var player = sc.player();
            double x = player.getX() - 240, z = player.getZ() + 240;
            int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
            // the chunk first, or the heightmap answers the world's floor, not this column's
            sc.level().getChunk(bx >> 4, bz >> 4);
            int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
            player.connection.teleport(x, y, z, 180f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });
        // A floor to walk on that is a block up under the right legs and a ditch two deep under the left ones, the
        // whole way: on flat ground alone a foot dropped onto the ground and a foot left at the height it started at
        // are the same foot, and a foot that looks for ground only a block down hangs over the ditch.
        s.server("lay a floor with a ledge along the right-hand side and a ditch along the left", sc -> {
            var player = sc.player();
            int px = (int) Math.floor(player.getX());
            int pz = (int) Math.floor(player.getZ());
            int py = (int) Math.floor(player.getY());
            FLOOR_Y[0] = py;
            // the player faces north (yaw 180) and walks toward −Z; its right hand is −X
            for (int dz = -34; dz <= 6; dz++) {
                for (int dx = -9; dx <= 9; dx++) {
                    for (int up = -3; up <= 5; up++) {
                        boolean ditch = dx >= 2;
                        boolean solid = ditch ? up <= -2 : up <= 0 || (up == 1 && dx <= -2);
                        sc.level()
                                .setBlock(
                                        new BlockPos(px + dx, py + up - 1, pz + dz),
                                        solid ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(),
                                        3);
                    }
                }
            }
        });
        s.setGameMode(GameType.CREATIVE).server("wear the spider", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es mount @s body " + sc.<String>get(PREFAB) + " replace"));
        s.step("look at it from behind", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));

        s.group("walking it with W", g -> {
            g.timeoutMs(30_000).waitUntil("the rig the node names runs, all six legs of it", ctx -> {
                WalkingRig rig = walking(EsUiTest.blueprintOf(ctx.mc().player));
                return rig != null && rig.legCount() == LEGS && rig.locomotor().footCount() == LEGS;
            });
            g.settleMs(600).screenshot("10_rig_spider_standing");
            g.step("remember where it stands", ctx -> {
                var player = ctx.mc().player;
                ctx.put(START_POS, new Vector3f((float) player.getX(), 0f, (float) player.getZ()));
            });
            g.step("hold W", ctx -> HeldKeys.forward(ctx.mc().player));
            // Not measured from the first step: a body that is walked turns to face the way it goes as it sets
            // off, which for one just put on may be most of a turn, and its feet are that far from their homes
            // until they have stepped round. How it sets off is RigLocomotorTest's.
            g.timeoutMs(20_000).waitUntil("it has set off: three blocks", ctx -> walked(ctx, ctx.mc().player) > 3.0);
            g.step("start counting", ctx -> ctx.put(STATS, new Stats()));
            // Measured first and photographed after, not both at once: a screenshot holds a frame for a third of a
            // second, the body covers a block in it, and the feet planted through it are a block behind for the
            // step it takes them to catch up. True, and a hitch's doing rather than the walk's.
            g.timeoutMs(20_000)
                    .waitUntil(
                            "it has walked ten blocks, the rig read every frame",
                            ctx -> sampleWalk(ctx, ctx.mc().player, STATS) > 10.0);
            g.step("say what the walk looked like", ctx -> ctx.log(String.valueOf(ctx.<Stats>get(STATS))));
            g.screenshot("20_rig_spider_walking");
            g.timeoutMs(20_000).waitUntil("on to thirteen blocks", ctx -> walked(ctx, ctx.mc().player) > 13.0);
            g.screenshot("21_rig_spider_walking");
            g.timeoutMs(20_000).waitUntil("and fifteen", ctx -> walked(ctx, ctx.mc().player) > 15.0);
            g.step("let go of W", ctx -> HeldKeys.release(ctx.mc().player));
            g.settleMs(800).screenshot("30_rig_spider_after_walking");

            g.check("it was read while it walked", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null && stats.frames > 40 && stats.bodySpeedMax > 2f;
            });
            g.check("every leg stepped, more than once", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null && stats.minSteps() >= 2;
            });
            g.check("a planted foot stayed where it was planted", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null && stats.plantedFrames > 100 && stats.plantedDriftMax < 0.02f;
            });
            g.check("the legs reached the feet they were given", ctx -> {
                Stats stats = ctx.get(STATS);
                ctx.log("a planted foot missed by at most " + (stats == null ? null : stats.reachMissPlantedMax));
                return stats != null && stats.reachMissPlantedMax < 0.15f;
            });
            g.check("the feet over the ledge came down a block above the ones beside it", ctx -> {
                Stats stats = ctx.get(STATS);
                if (stats == null) {
                    return false;
                }
                ctx.log("feet planted between y " + stats.plantedYMin + " and y " + stats.plantedYMax);
                return stats.plantedYMax > FLOOR_Y[0] + 0.8f;
            });
            // two blocks down, which the legs are long enough for: a foot that looked for ground only a block down
            // was planted in the air at the height of the floor beside the ditch
            g.check("and the feet over the ditch came down to its floor, two blocks below", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null && stats.plantedYMin < FLOOR_Y[0] - 1.7f;
            });
            // Measured: these legs end about a third of a block above the floor of a ditch that starts two blocks
            // from the middle of the body. Reached as near as they reach, and not left hanging at the floor's height.
            g.check("and the legs went down as far as they are long", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null && stats.reachMissDitchMax > 0f && stats.reachMissDitchMax < 0.4f;
            });
            // Planted, a foot is never further from its home than the ground the body covers in a stride and the
            // little it comes down ahead by; a foot left behind (a walker slower than the body, a speed that was
            // never the body's) is blocks away.
            g.check("the feet kept up with the body", ctx -> {
                Stats stats = ctx.get(STATS);
                return stats != null && stats.homeDistanceMax < 2.2f;
            });
        });
        // unmount: "es mount @s body clear" would mount a prefab called "clear"
        s.server("take the spider off", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es unmount @s body"));

        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("spawn one to look at", sc -> sc.server()
                        .getCommands()
                        .performPrefixedCommand(
                                sc.player()
                                        .createCommandSourceStack()
                                        .withPermission(4)
                                        .withSuppressedOutput(),
                                "es spawn " + sc.<String>get(PREFAB)))
                .timeoutMs(20_000)
                .waitUntil("the entity reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null);
        s.group("walking itself, seen from the side", g -> {
            g.timeoutMs(30_000).waitUntil("its rig runs too", ctx -> {
                WalkingRig rig = walking(EsUiTest.studioBlueprint(ctx));
                return rig != null && rig.legCount() == LEGS;
            });
            frame(g, 0, 7.5, 2.4, 14f);
            g.settleMs(600).screenshot("50_rig_spider_npc");
            g.step("start counting", ctx -> ctx.put(NPC_STATS, new Stats()));
            EsUiTest.esCommand(g, "walk 2.5");
            g.timeoutMs(20_000)
                    .waitUntil(
                            "every leg of it has stepped three times",
                            ctx -> sampleWalk(ctx, EsUiTest.studioEntity(ctx), NPC_STATS) >= 0
                                    && ctx.<Stats>get(NPC_STATS).minSteps() >= 3);
            g.step("say what its walk looked like", ctx -> ctx.log(String.valueOf(ctx.<Stats>get(NPC_STATS))));
            frame(g, 0, 7.5, 2.4, 14f);
            g.screenshot("60_rig_spider_npc_walking");
            g.settleMs(700);
            frame(g, 5, 3, 2.2, 16f);
            g.screenshot("61_rig_spider_npc_from_behind");
            g.check("its planted feet stayed put too", ctx -> {
                Stats stats = ctx.get(NPC_STATS);
                return stats != null && stats.plantedFrames > 60 && stats.plantedDriftMax < 0.02f;
            });
            g.check("and its legs reached them", ctx -> {
                Stats stats = ctx.get(NPC_STATS);
                ctx.log("a planted foot missed by at most " + (stats == null ? null : stats.reachMissPlantedMax));
                return stats != null && stats.reachMissPlantedMax < 0.15f;
            });
        });

        // The same animal with its rig a graph of nodes, run by the graph executor. The unit tests say the two do
        // the same to the bit on a small skeleton; this is that the graph one is found, compiled and run on the real
        // one in the world, where the ground under each foot is the world's.
        EsUiTest.clearSubjects(s);
        // Down from where the last one was looked at: a body is spawned where the player is, and one spawned in the
        // air takes its stance, and plants its feet, while it falls.
        s.server("stand on the ground to spawn the next from", sc -> {
            var player = sc.player();
            int bx = (int) Math.floor(player.getX());
            int bz = (int) Math.floor(player.getZ());
            int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
            player.connection.teleport(player.getX(), y, player.getZ(), player.getYRot(), 0f);
        });
        s.settleMs(500)
                .server("spawn the one whose rig is a graph", sc -> sc.server()
                        .getCommands()
                        .performPrefixedCommand(
                                sc.player()
                                        .createCommandSourceStack()
                                        .withPermission(4)
                                        .withSuppressedOutput(),
                                "es spawn " + sc.<String>get(GRAPH_PREFAB)))
                .timeoutMs(20_000)
                .waitUntil("the entity reaches the client", ctx -> EsUiTest.studioEntity(ctx) != null);
        s.group("the rig as a graph, walking itself", g -> {
            g.timeoutMs(30_000).waitUntil("its rig is the compiled graph, and runs all six legs", ctx -> {
                ControlRig rig = rig(EsUiTest.studioBlueprint(ctx));
                RigWalkUnits.Walk walk = rig == null ? null : WalkingRig.walkOf(rig);
                return rig != null
                        && rig.logic() instanceof RigGraphLogic
                        && walk != null
                        && walk.footCount() == LEGS
                        && walk.locomotor().footCount() == LEGS;
            });
            g.timeoutMs(10_000).waitUntil("and it stands on the ground", ctx -> {
                var entity = EsUiTest.studioEntity(ctx);
                return entity != null && entity.onGround();
            });
            g.settleMs(800).step("start counting", ctx -> ctx.put(GRAPH_STATS, new Stats()));
            EsUiTest.esCommand(g, "walk 2.5");
            g.timeoutMs(20_000)
                    .waitUntil(
                            "every leg of it has stepped three times",
                            ctx -> sampleWalk(ctx, EsUiTest.studioEntity(ctx), GRAPH_STATS) >= 0
                                    && ctx.<Stats>get(GRAPH_STATS).minSteps() >= 3);
            g.step("say what its walk looked like", ctx -> ctx.log(String.valueOf(ctx.<Stats>get(GRAPH_STATS))));
            frame(g, 0, 7.5, 2.4, 14f);
            g.screenshot("70_graph_rig_spider_walking");
            g.check("its planted feet stayed put", ctx -> {
                Stats stats = ctx.get(GRAPH_STATS);
                return stats != null && stats.plantedFrames > 60 && stats.plantedDriftMax < 0.02f;
            });
            g.check("and the rig has had nothing to complain of", ctx -> {
                ControlRig rig = rig(EsUiTest.studioBlueprint(ctx));
                if (rig == null) {
                    return false;
                }
                ctx.log("messages " + rig.context().messages());
                return !rig.hasFailed() && rig.context().messages().isEmpty();
            });
        });
        // ---- the same rig, looked at in the debugger
        s.group("the rig in the debugger", g -> {
            g.check("nobody watches the rig, and it is drawn for nobody", ctx -> {
                ControlRig rig = rig(EsUiTest.studioBlueprint(ctx));
                return rig != null
                        && rig.logic() instanceof RigGraphLogic logic
                        && logic.debug() == null
                        && !ControlRigDebugRenderer.isShown(rig);
            });
            frame(g, 0, 5.5, 2.0, 16f);
            g.settleMs(600).step("count what is on the screen in the markers' colours, unwatched", ctx -> {});
            g.step("counted", ctx -> ctx.put(MARKS_BEFORE, marksOnScreen()));
            g.step("open the debugger window", ctx -> ctx.log("opened " + DebuggerWindow.open()));
            g.teardown("close any debugger window", ctx -> DebuggerWindow.closeAll());
            EsUiTest.openInDebugger(g, "the spider's blueprint", EsUiTest::studioBlueprint);
            g.timeoutMs(8_000)
                    .waitUntil("its Control Rig section says what the rig is and what a frame of it costs", ctx -> {
                        String said = rigSection(ctx);
                        return said.contains(" elements: ")
                                && said.contains(" instructions · ")
                                && said.contains("µs a frame")
                                && said.contains("Variables");
                    });
            g.step("say what it says", ctx -> ctx.log(rigSection(ctx)));
            g.check("looked at, the rig is watched and is drawn in the world", ctx -> {
                ControlRig rig = rig(EsUiTest.studioBlueprint(ctx));
                return rig != null
                        && rig.logic() instanceof RigGraphLogic logic
                        && logic.debug() != null
                        && ControlRigDebugRenderer.isShown(rig);
            });
            frame(g, 0, 5.5, 2.0, 16f);
            g.settleMs(600).step("let it draw", ctx -> rigSection(ctx));
            g.check("what is drawn of it is a marker at each of its six feet, near the body", ctx -> {
                ControlRig rig = rig(EsUiTest.studioBlueprint(ctx));
                Entity body = EsUiTest.studioEntity(ctx);
                int[] points = new int[1];
                float[] furthest = new float[1];
                RigDrawing.drawn(rig, new RigDrawing.Sink() {
                    @Override
                    public void segment(Vector3f from, Vector3f to, int argb) {}

                    @Override
                    public void point(Vector3f at, float size, int argb) {
                        points[0]++;
                        furthest[0] = Math.max(furthest[0], (float)
                                body.position().distanceTo(new net.minecraft.world.phys.Vec3(at.x, at.y, at.z)));
                    }
                });
                ctx.log(points[0] + " points, the furthest " + furthest[0] + " from the body");
                return points[0] == LEGS && furthest[0] > 1f && furthest[0] < 6f;
            });
            g.check("and the markers are on the screen, over the body they are inside", ctx -> {
                rigSection(ctx);
                int before = ctx.<Integer>get(MARKS_BEFORE);
                int now = marksOnScreen();
                ctx.log("pixels in the markers' colours: " + now + " (unwatched " + before + ")");
                // six markers of a dozen GUI pixels each, most of each over a foot or the body
                return now > before + 500;
            });
            g.screenshot("71_graph_rig_drawn_for_the_debugger");
            // the rig on its graphs, as the editor shows the rig its viewport runs
            g.timeoutMs(8_000)
                    .waitUntil("the section shows the rig's graphs, lit by the body's rig as it runs", ctx -> {
                        RigDebugSession run = debuggerRun(ctx);
                        if (run == null || !run.isShown()) {
                            return false;
                        }
                        UUID walk = nodeNamed(run.document().mainGraph(), "walk.locomotor");
                        return walk != null && run.ran(walk);
                    });
            g.step("stop the body's rig after its walking node, from the debugger", ctx -> {
                RigDebugSession run = debuggerRun(ctx);
                run.runTo(nodeNamed(run.document().mainGraph(), "walk.locomotor"));
            });
            g.timeoutMs(5_000).waitUntil("the rig in the world is stopped there", ctx -> {
                RigDebugSession run = debuggerRun(ctx);
                return run != null && run.isHalted();
            });
            g.settleMs(400).step("let the graphs draw", ctx -> rigSection(ctx));
            g.screenshot("72_graph_rig_stopped_in_the_debugger");
            g.step("let it go", ctx -> debuggerRun(ctx).resume());
            g.timeoutMs(5_000).waitUntil("and it runs through again", ctx -> {
                RigDebugSession run = debuggerRun(ctx);
                return run != null && !run.isStopping() && !run.isHalted();
            });
            g.step("close the debugger", ctx -> DebuggerWindow.closeAll());
            g.timeoutMs(5_000).waitUntil("closed, nobody watches the rig and it is drawn for nobody", ctx -> {
                ControlRig rig = rig(EsUiTest.studioBlueprint(ctx));
                return rig != null
                        && rig.logic() instanceof RigGraphLogic logic
                        && logic.debug() == null
                        && !ControlRigDebugRenderer.isShown(rig);
            });
            g.check("and it walks on unwatched", ctx -> !rig(EsUiTest.studioBlueprint(ctx))
                    .hasFailed());
        });
        s.group("the Details of the debugger's graphs", g -> {
            openDebuggerGraph(g);
            g.check("a blueprint opened after it has them open, as before", ctx -> {
                ESAnimGraphView edited = new ESAnimGraphView();
                edited.loadGraph(new AnimGraph(true));
                return !edited.isInspectorCollapsed();
            });
            g.step(
                    "open them by their arrow",
                    ctx -> EsUiTest.descendantsOfType(debuggerGraph(ctx), GraphPanel.class).stream()
                            .filter(panel -> panel.getSelectedTool() == debuggerGraph(ctx).inspector)
                            .forEach(panel -> panel.collapseToggle.setOn(false, true)));
            g.settleMs(200).step("let it be remembered", SpiderRigScenario::tickDebugger);
            g.check("open", ctx -> !debuggerGraph(ctx).isInspectorCollapsed());
            g.step("close the debugger", ctx -> DebuggerWindow.closeAll());
            g.settleMs(200);
            openDebuggerGraph(g);
        });
        EsUiTest.clearSubjects(s);
    }

    /**
     * How much of the screen is in the two colours the walk marks its feet with (one for a foot on the ground, one
     * for a foot in the air): what the rig draws, when anything draws it.
     */
    private static int marksOnScreen() {
        return EsUiTest.countPixelsOnScreen(0xFF40FF80, 40) + EsUiTest.countPixelsOnScreen(0xFFFFC040, 40);
    }

    /**
     * What the debugger's Control Rig section says of the spawned spider, or nothing while there is no such
     * section. The window is ticked by hand: a second window is never presented in a run with no screen, and it is
     * presenting that ticks it.
     */
    private static String rigSection(TestContext ctx) {
        ControlRigDebugSection<?> section = rigDebugSection(ctx);
        return section == null ? "" : section.linesForTests();
    }

    /** The node of a graph that is a node of the library's, by the library's id for it; null for none. */
    @Nullable
    private static UUID nodeNamed(RigEditorGraph graph, String unit) {
        for (AbstractNodeModel model : graph.graphModel.getNodeModels()) {
            if (model instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof RigGraphNode node
                    && node.ref().equals(unit)) {
                return model.getUid();
            }
        }
        return null;
    }

    /** The debugger window's Control Rig section for the spider's blueprint, brought up to date; null for none. */
    @Nullable
    private static ControlRigDebugSection<?> rigDebugSection(TestContext ctx) {
        AnimationBlueprintComponent blueprint = EsUiTest.studioBlueprint(ctx);
        if (blueprint == null || DebuggerWindow.openDebuggers().isEmpty()) {
            return null;
        }
        DebuggerWindow window = DebuggerWindow.openDebuggers().getFirst();
        window.refreshForTests();
        for (DebugSection section : window.sectionsForTests(ComponentAddress.of(blueprint))) {
            if (section instanceof ControlRigDebugSection<?> rig) {
                return rig;
            }
        }
        return null;
    }

    /** Opens the debugger on the spider's blueprint, up to a graph of it that has its Details folded. */
    private static void openDebuggerGraph(ScenarioBuilder g) {
        g.step("open the debugger window", ctx -> ctx.log("opened " + DebuggerWindow.open()));
        EsUiTest.openInDebugger(g, "the spider's blueprint", EsUiTest::studioBlueprint);
        g.timeoutMs(8_000).waitUntil("a graph of it is shown", ctx -> {
            tickDebugger(ctx);
            return debuggerGraph(ctx) != null;
        });
        g.settleMs(200).step("let it settle", SpiderRigScenario::tickDebugger);
        g.check("its Details are folded", ctx -> debuggerGraph(ctx).isInspectorCollapsed());
    }

    /** By hand: a second window is never presented in a run with no screen, and it is presenting that ticks it. */
    private static void tickDebugger(TestContext ctx) {
        ModularUI ui = DebuggerWindow.openDebuggers().getFirst().getModularUI();
        DebuggerWindow.openDebuggers().getFirst().refreshForTests();
        ui.tick();
    }

    @Nullable
    private static ESAnimGraphView debuggerGraph(TestContext ctx) {
        UIElement root = DebuggerWindow.openDebuggers().getFirst().getModularUI().ui.rootElement;
        for (ESAnimGraphView view : EsUiTest.descendantsOfType(root, ESAnimGraphView.class)) {
            if (view.getGraph() != null) {
                return view;
            }
        }
        return null;
    }

    /** The rig's run as the debugger's graphs show it; null while there are no graphs. */
    @Nullable
    private static RigDebugSession debuggerRun(TestContext ctx) {
        ControlRigDebugSection<?> section = rigDebugSection(ctx);
        RigRunView view = section == null ? null : section.runViewForTests();
        return view == null ? null : view.debug();
    }

    /** Stands the camera beside, behind and above the spawned spider, looking at it. */
    private static void frame(ScenarioBuilder g, double back, double side, double up, float pitch) {
        g.server("stand where all six legs are in shot", sc -> {
            for (var entity : sc.level().getEntities().getAll()) {
                if (entity instanceof StudioEntity studio) {
                    double yaw = Math.toRadians(studio.getYRot());
                    // a body at yaw faces (-sin yaw, 0, cos yaw), and its right is (cos yaw, 0, sin yaw)
                    double fx = -Math.sin(yaw);
                    double fz = Math.cos(yaw);
                    double x = studio.getX() - fx * back + Math.cos(yaw) * side;
                    double z = studio.getZ() - fz * back + Math.sin(yaw) * side;
                    double dx = studio.getX() - x;
                    double dz = studio.getZ() - z;
                    float look = (float) Math.toDegrees(Math.atan2(-dx, dz));
                    sc.player().connection.teleport(x, studio.getY() + up, z, look, pitch);
                    return;
                }
            }
        });
    }

    /** What the rig said, frame by frame. Everything is in world units. */
    private static final class Stats {
        int frames;
        int plantedFrames;
        final int[] steps = new int[LEGS];
        final boolean[] wasPlanted = new boolean[LEGS];
        final Vector3f[] plantedAt = new Vector3f[LEGS];
        /** The furthest a foot moved between the frame it was planted and the frame it lifted. */
        float plantedDriftMax;
        /** The furthest the end of a leg was from its foot while that foot was planted, on the floor or the ledge. */
        float reachMissPlantedMax;
        /** The same for a foot planted in the ditch. */
        float reachMissDitchMax;
        /** The same, in the air included. */
        float reachMissMax;

        float plantedYMin = Float.POSITIVE_INFINITY;
        float plantedYMax = Float.NEGATIVE_INFINITY;
        /** The furthest a planted foot was from its home: where it would stand with the body at rest. */
        float homeDistanceMax;
        /** Which foot that was, and when: a red run's first question. */
        String furthest = "";

        float bodySpeedMax;
        /** The fastest the rig took the body to be going, which is what it steps ahead by. */
        float believedSpeedMax;

        /**
         * @param java the rig's logic when it is the one written in Java, which keeps how near each leg got; null
         *             for the one that is a graph, whose legs' reach is then not read
         */
        void sample(RigWalkUnits.Walk walk, @Nullable WalkingRig java, float worldPerRigUnit, Entity entity) {
            frames++;
            RigLocomotor locomotor = walk.locomotor();
            believedSpeedMax = Math.max(believedSpeedMax, walk.bodyVelocity().length());
            for (int i = 0; i < LEGS; i++) {
                RigLocomotor.Foot foot = locomotor.foot(i);
                Vector3f at = foot.currentWorld().translation;
                float miss = java == null ? 0f : java.reachError(i) * worldPerRigUnit;
                reachMissMax = Math.max(reachMissMax, miss);
                if (foot.isInSwingPhase()) {
                    if (wasPlanted[i]) {
                        steps[i]++;
                    }
                    wasPlanted[i] = false;
                    continue;
                }
                plantedFrames++;
                // across the ground: a home is put down on the ground under it, which at the ditch's edge is two
                // blocks below a foot planted a hand's breadth away on the floor
                Vector3f home = foot.homeWorld().translation;
                float fromHome = (float) Math.hypot(at.x - home.x, at.z - home.z);
                if (fromHome > homeDistanceMax) {
                    homeDistanceMax = fromHome;
                    furthest = "foot " + i + " on frame " + frames + " at " + at + ", home "
                            + foot.homeWorld().translation + ", phase " + foot.phase() + ", body " + entity.position();
                }
                if (at.y < FLOOR_Y[0] - 1f) {
                    // in the ditch, two blocks below the floor right beside the body: further than these legs go
                    reachMissDitchMax = Math.max(reachMissDitchMax, miss);
                } else {
                    reachMissPlantedMax = Math.max(reachMissPlantedMax, miss);
                }
                plantedYMin = Math.min(plantedYMin, at.y);
                plantedYMax = Math.max(plantedYMax, at.y);
                if (wasPlanted[i]) {
                    plantedDriftMax = Math.max(plantedDriftMax, at.distance(plantedAt[i]));
                } else {
                    plantedAt[i] = new Vector3f(at);
                    wasPlanted[i] = true;
                }
            }
            // from the entity's own velocity: this samples every frame and the body moves once a tick
            bodySpeedMax =
                    Math.max(bodySpeedMax, (float) entity.getDeltaMovement().horizontalDistance() * 20f);
        }

        int totalSteps() {
            return Arrays.stream(steps).sum();
        }

        int minSteps() {
            return Arrays.stream(steps).min().orElse(0);
        }

        @Override
        public String toString() {
            return "frames " + frames + ", planted " + plantedFrames + ", steps " + Arrays.toString(steps)
                    + ", planted drift " + plantedDriftMax + ", reach miss planted " + reachMissPlantedMax
                    + " / in the ditch " + reachMissDitchMax + " / any "
                    + reachMissMax + ", planted y " + plantedYMin + "…" + plantedYMax + ", furthest from home "
                    + homeDistanceMax + " (" + furthest + "), body speed " + bodySpeedMax + " believed "
                    + believedSpeedMax;
        }
    }

    /** One frame into the statistics; how far the entity is from where it started, or -1 with nothing to read. */
    private static double sampleWalk(TestContext ctx, @Nullable Entity entity, String statsKey) {
        AnimationBlueprintComponent blueprint = entity == null ? null : EsUiTest.blueprintOf(entity);
        ControlRig rig = rig(blueprint);
        Stats stats = ctx.get(statsKey);
        RigWalkUnits.Walk walk = rig == null ? null : WalkingRig.walkOf(rig);
        if (entity == null || rig == null || stats == null || walk == null) {
            return -1;
        }
        if (walk.footCount() != LEGS || walk.locomotor().footCount() != LEGS) {
            return -1;
        }
        stats.sample(
                walk,
                rig.logic() instanceof WalkingRig java ? java : null,
                Math.abs(rig.context().toWorldTransform().scale.y),
                entity);
        return walked(ctx, entity);
    }

    /** How far the entity is from where the walk started, nothing read off the rig. */
    private static double walked(TestContext ctx, @Nullable Entity entity) {
        Vector3f from = ctx.get(START_POS);
        return from == null || entity == null
                ? 0
                : new Vector3f((float) entity.getX(), 0f, (float) entity.getZ()).distance(from);
    }

    @Nullable
    private static WalkingRig walking(@Nullable AnimationBlueprintComponent graph) {
        ControlRig rig = rig(graph);
        return rig != null && rig.logic() instanceof WalkingRig walking ? walking : null;
    }

    /** The rig the blueprint's Control Rig node runs, once it has run. */
    @Nullable
    private static ControlRig rig(@Nullable AnimationBlueprintComponent graph) {
        AnimGraphInstance instance = graph == null ? null : graph.instance();
        if (instance == null) {
            return null;
        }
        var nodes = instance.nodesOf(ControlRigNode.class);
        if (nodes.isEmpty() || !nodes.getFirst().hasEvaluated(instance)) {
            return null;
        }
        return nodes.getFirst().rig(instance);
    }
}
