package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.client.prefab.StaticBatches;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.IPoseSource;
import com.lowdragmc.entitystudio.runtime.prefab.LightSampling;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.Util;
import net.minecraft.client.CloudStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Static batching draws what drawing every part on its own draws, from the very frame anything changes</b> (doc 86):
 * a prop of seventeen mesh renderers marked static, in four blocks (two walls big enough to take light at each vertex, a
 * grid of red and blue cubes with a two-section mesh, a cube hung from an object and two pyramids squashed, sheared and
 * mirrored among them, two cubes that cast no shadow) and one cube not marked, held up in the sky before the camera.
 *
 * <p>Each change is made and the very next frame read back, the batch on; then the same state drawn with the batch
 * off: the two pictures are the same to within a few pixels along edges. A part hidden, a section hidden, a renderer
 * switched off and the root moved stay merged; a part moved within the prop, its material swapped, custom data set,
 * its flag taken off, or hidden and shown again and again is drawn by its renderer from then on. That the renderers of
 * the parts merged are not drawn at all is read off their meshes' buffers: deleted, and not made again while merged.
 * Two copies share one merge; every merge is deleted once no copy is left. Turned away for hundreds of frames, the prop
 * keeps its batch; a cube of it moved into another tree meanwhile is drawn there from the first frame. At night, a
 * light by one wall makes its light differ across it, so the pictures tell a wall lit at each vertex from one lit at
 * one place.
 */
@LDLRegisterClient(
        name = "es_static_batching",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class StaticBatchingScenario implements UIScenario {

    private static final String PLACED = "es.static_batching.placed";
    private static final String SECOND = "es.static_batching.second";
    private static final String BATCHING_WAS = "es.static_batching.batching_was";
    private static final String CLOUDS_WAS = "es.static_batching.clouds_was";
    private static final String FRAME = "es.static_batching.frame";
    private static final String BLOCK_MESHES = "es.static_batching.block_meshes";
    private static final String MERGED_AT_SCALE = "es.static_batching.merged_at_scale";
    private static final String REFS = "es.static_batching.refs";
    private static final String AWAY_BLOCKS = "es.static_batching.away_blocks";
    private static final String AWAY_SINCE = "es.static_batching.away_since";
    private static final String OTHER = "es.static_batching.other";
    private static final String MOVED = "es.static_batching.moved";
    private static final String LIGHT_AT = "es.static_batching.light_at";
    private static final String LIGHT_WAS = "es.static_batching.light_was";
    private static final String DAYLIGHT_WAS = "es.static_batching.daylight_was";

    private static final String CUBE_MESH = "StaticBatchingCube";
    private static final String TWO_MESH = "StaticBatchingTwo";
    private static final String LOOSE_MESH = "StaticBatchingLoose";
    private static final String PYRAMID_MESH = "StaticBatchingPyramid";
    private static final String GREY = "StaticBatchingGrey";
    private static final String RED = "StaticBatchingRed";
    private static final String BLUE = "StaticBatchingBlue";

    private static final String TWO = "Two";
    private static final String ARM = "Arm";
    private static final String SWING = "Swing";
    private static final String LOOSE = "Loose";

    private static final int STATIC_RENDERERS = 17;
    static final int PARTS = 18;
    static final int BLOCKS = 4;
    /** Per channel, on a picture drawn twice the same way. */
    private static final int TOLERANCE = 4;

    @Nullable
    private static Runnable armed, running;

    private static boolean caught;

    /** Pictures and the batch's stats, by name, each read at the end of the first whole frame after a step. */
    private static final Map<String, int[]> SHOTS = new HashMap<>();

    private static final Map<String, StaticBatches.Stats> STATS = new HashMap<>();

    /** What {@link StaticBatches#clear} left, read at the end of the frame after it. */
    private static int buildsAfterClear;

    private static long bytesAfterClear;
    private static boolean markedAfterClear;

    /** The cube moved into another tree, read at the end of the frame after: still marked, drawn. */
    private static boolean movedMarked, movedDrawn;

    private static final Consumer<RenderFrameEvent.Pre> FRAME_START = event -> {
        running = armed;
        armed = null;
    };

    private static final Consumer<RenderFrameEvent.Post> FRAME_END = event -> {
        Runnable then = running;
        running = null;
        if (then != null) {
            then.run();
            caught = true;
        }
    };

    private static void afterNextFrame(Runnable then) {
        caught = false;
        running = null;
        armed = then;
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "render")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        PackScenes.restoreTimeOnTeardown(s);
        s.teardown("the props gone, the switch and the clouds as they were, nothing watched", ctx -> {
            NeoForge.EVENT_BUS.unregister(FRAME_START);
            NeoForge.EVENT_BUS.unregister(FRAME_END);
            armed = null;
            running = null;
            SHOTS.clear();
            STATS.clear();
            LocalPrefabs.destroy(ctx.get(PLACED));
            LocalPrefabs.destroy(ctx.get(SECOND));
            LocalPrefabs.destroy(ctx.get(OTHER));
            Boolean batching = ctx.get(BATCHING_WAS);
            ESClientConfig.setStaticBatching(batching == null || batching);
            CloudStatus clouds = ctx.get(CLOUDS_WAS);
            if (clouds != null) {
                ctx.mc().options.cloudStatus().set(clouds);
            }
        });
        s.teardown("the prop's assets out of the library", StaticBatchingScenario::removeAssets);
        s.teardownServer("the light's place and the day's cycle as they were", sc -> {
            BlockPos at = sc.get(LIGHT_AT);
            BlockState was = sc.get(LIGHT_WAS);
            if (at != null && was != null) {
                sc.level().setBlockAndUpdate(at, was);
            }
            Boolean daylight = sc.get(DAYLIGHT_WAS);
            if (daylight != null) {
                sc.level().getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(daylight, sc.server());
            }
        });
        EsUiTest.clearSubjects(s);

        upIntoTheSky(s);
        s.settleMs(2000).step("the batch off, no clouds; the prop held up before the camera", ctx -> {
            ctx.put(BATCHING_WAS, ESClientConfig.staticBatching());
            ESClientConfig.setStaticBatching(false);
            StaticBatches.clear(); // a scenario's before this one is kept for a while, and the merges are counted
            ctx.put(CLOUDS_WAS, ctx.mc().options.cloudStatus().get());
            ctx.mc().options.cloudStatus().set(CloudStatus.OFF);
            NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderFrameEvent.Pre.class, FRAME_START);
            NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, RenderFrameEvent.Post.class, FRAME_END);
            writeAssets(ctx);
            ctx.put(PLACED, place(ctx, 0f));
        });
        waitResolved(s, PLACED);
        frames(s, "drawn a while", 20);
        shoot(s, "off", ctx -> {});
        shoot(s, "bare", ctx -> tree(ctx, PLACED).root().setVisible(false));
        shoot(s, "off again", ctx -> tree(ctx, PLACED).root().setVisible(true));
        s.check("the prop is in the picture, the sky still behind it", ctx -> {
            int prop = differing("off", "bare");
            int noise = differing("off", "off again");
            ctx.log("the prop covers " + prop + " pixel(s); " + noise + " moved between two frames drawn alike");
            return prop > 20_000 && noise <= 8;
        });

        s.step("the batch on", ctx -> ESClientConfig.setStaticBatching(true));
        waitLive(s, "the prop merged", PLACED, PARTS, 1);
        s.check("four blocks; every renderer marked static drawn by them alone, the one not marked by itself", ctx -> {
            StaticBatches.Stats stats = StaticBatches.stats(tree(ctx, PLACED));
            ctx.log("stats " + stats + ", blocks drawn last frame " + StaticBatches.drawnLastFrame()
                    + ", merged meshes " + StaticBatches.gpuBytes() + " byte(s)");
            int whole = 0;
            for (MeshRendererComponent renderer : renderers(tree(ctx, PLACED))) {
                if (renderer.isStaticBatching() && renderer.isStaticBatchedWhole()) {
                    whole++;
                }
            }
            return stats.blocks() == BLOCKS
                    && stats.drawn() == BLOCKS
                    && stats.ownMeshes() == 0
                    && stats.sharedWith() == 1
                    && StaticBatches.drawnLastFrame() == BLOCKS
                    && StaticBatches.builds() == 1
                    && StaticBatches.gpuBytes() > 0
                    && whole == STATIC_RENDERERS
                    && renderer(ctx, PLACED, LOOSE).staticBatchedSections() == 0;
        });

        // two copies, one merge
        s.step("a second copy, behind the first", ctx -> ctx.put(SECOND, place(ctx, 12f)));
        waitLive(s, "the second merged", SECOND, PARTS, 2);
        s.check("the two share one merge", ctx -> {
            List<Mesh> first = StaticBatches.blockMeshes(tree(ctx, PLACED));
            List<Mesh> second = StaticBatches.blockMeshes(tree(ctx, SECOND));
            ctx.log("blocks " + first.size() + " and " + second.size() + ", merges " + StaticBatches.builds());
            boolean same = first.size() == BLOCKS && first.size() == second.size();
            for (int i = 0; same && i < first.size(); i++) {
                same = first.get(i) == second.get(i);
            }
            ctx.put(BLOCK_MESHES, new ArrayList<>(first));
            return same
                    && StaticBatches.builds() == 1
                    && StaticBatches.stats(tree(ctx, PLACED)).sharedWith() == 2;
        });
        s.step("the second taken away", ctx -> LocalPrefabs.destroy(ctx.get(SECOND)));
        s.timeoutMs(10_000)
                .waitUntil(
                        "its batch let go of; the merge kept for the first",
                        ctx -> StaticBatches.stats(tree(ctx, SECOND)) == null
                                && StaticBatches.stats(tree(ctx, PLACED)).sharedWith() == 1
                                && StaticBatches.builds() == 1);

        s.step("the meshes' buffers deleted", ctx -> {
            MeshRenderCache.release(renderer(ctx, PLACED, "Cube_0_0").mesh());
            MeshRenderCache.release(renderer(ctx, PLACED, TWO).mesh());
        });
        frames(s, "drawn a few frames since", 5);
        s.check("not made again: no renderer marked static was drawn; the one not marked was", ctx -> {
            boolean cube =
                    MeshRenderCache.peek(renderer(ctx, PLACED, "Cube_0_0").mesh()) != null;
            boolean two = MeshRenderCache.peek(renderer(ctx, PLACED, TWO).mesh()) != null;
            boolean loose = MeshRenderCache.peek(renderer(ctx, PLACED, LOOSE).mesh()) != null;
            ctx.log("buffers made since: cube " + cube + ", two " + two + ", loose " + loose);
            return !cube && !two && loose;
        });
        // turned away for hundreds of frames: the batch kept, and drawn again as it was
        s.step("the prop moved behind the camera", ctx -> {
            PrefabInstance tree = tree(ctx, PLACED);
            ctx.put(AWAY_BLOCKS, StaticBatches.blockMeshes(tree));
            ctx.put(AWAY_SINCE, Util.getMillis());
            ctx.put(FRAME, ESFrameDriver.drawnFrame());
            tree.root().transform().localPosition(0f, 0f, -200f);
        });
        s.timeoutMs(60_000)
                .waitUntil(
                        "not drawn for 700 frames and three seconds",
                        ctx -> ESFrameDriver.drawnFrame() - ctx.<Integer>get(FRAME) >= 700
                                && Util.getMillis() - ctx.<Long>get(AWAY_SINCE) >= 3000);
        s.check("none of it drawn, its batch kept", ctx -> {
            StaticBatches.Stats stats = StaticBatches.stats(tree(ctx, PLACED));
            ctx.log("stats " + stats + ", blocks drawn last frame " + StaticBatches.drawnLastFrame());
            return StaticBatches.drawnLastFrame() == 0 && merged(stats, 0);
        });
        change(
                s,
                "the prop back before the camera",
                ctx -> tree(ctx, PLACED).root().transform().localPosition(0f, 0f, 0f),
                stats -> merged(stats, 0));
        s.check("drawn by the blocks it had, not merged again", ctx -> StaticBatches.blockMeshes(tree(ctx, PLACED))
                .equals(ctx.get(AWAY_BLOCKS)));

        // a renderer it merged taken into another tree while it is not drawn: what it marked on the renderer is not
        // read there, where it is drawn by itself from the first frame
        String moved = "the prop behind the camera again, a cube of it put into another tree before the camera";
        s.step(moved, ctx -> {
            PrefabInstance tree = tree(ctx, PLACED);
            tree.root().transform().localPosition(0f, 0f, -200f);
            ESObject cube = object(ctx, "Cube_1_2");
            MeshRendererComponent renderer = cube.getComponent(MeshRendererComponent.class);
            ESObject other = new ESObject("StaticBatchingOther");
            other.addChild(cube);
            ctx.put(MOVED, cube);
            MeshRenderCache.release(renderer.mesh());
            afterNextFrame(() -> {
                movedMarked = renderer.staticBatchedSections() != 0 || renderer.isStaticBatchedWhole();
                movedDrawn = MeshRenderCache.peek(renderer.mesh()) != null;
            });
            ctx.put(
                    OTHER,
                    LocalPrefabs.spawn(ctx.mc().level, other, tree.placedPosition(), tree.placedRotation(), null));
        });
        s.timeoutMs(5_000).waitUntil(moved + ": the next frame drawn", ctx -> caught);
        s.check("the very next frame: drawn by its renderer, marked by no batch", ctx -> {
            ctx.log("marked " + movedMarked + ", drawn " + movedDrawn);
            return !movedMarked && movedDrawn;
        });
        s.step("the cube back in the prop, the other tree gone, the prop before the camera", ctx -> {
            PrefabInstance tree = tree(ctx, PLACED);
            tree.root().addChild(ctx.get(MOVED));
            LocalPrefabs.destroy(ctx.get(OTHER));
            tree.root().transform().localPosition(0f, 0f, 0f);
        });
        waitLive(s, "read again, the cube merged with the rest", PLACED, PARTS, 1);

        shoot(s, "merged", ctx -> {});
        sameAsOff(
                s,
                "merged",
                ctx -> ctx.require(
                        "with the batch off, the cube's renderer drew it again",
                        MeshRenderCache.peek(renderer(ctx, PLACED, "Cube_0_0").mesh()) != null));
        waitLive(s, "merged again", PLACED, PARTS, 1);

        // what stays merged: taken out of its block's triangles, or the whole drawn somewhere else
        change(s, "a cube hidden", ctx -> object(ctx, "Cube_1_1").setVisible(false), stats -> merged(stats, 1));
        sameAsOff(s, "a cube hidden", null);
        change(s, "and shown", ctx -> object(ctx, "Cube_1_1").setVisible(true), stats -> merged(stats, 0));
        sameAsOff(s, "and shown", null);
        change(
                s,
                "the two's second section hidden",
                ctx -> renderer(ctx, PLACED, TWO).showSection(1, false),
                stats -> merged(stats, 1));
        sameAsOff(s, "the two's second section hidden", null);
        change(
                s,
                "and the section shown",
                ctx -> renderer(ctx, PLACED, TWO).showSection(1, true),
                stats -> merged(stats, 0));
        change(
                s,
                "a cube's renderer switched off",
                ctx -> renderer(ctx, PLACED, "Cube_0_1").setEnabled(false),
                stats -> merged(stats, 1));
        sameAsOff(s, "a cube's renderer switched off", null);
        change(s, "and on", ctx -> renderer(ctx, PLACED, "Cube_0_1").setEnabled(true), stats -> merged(stats, 0));
        change(
                s,
                "the root moved and turned",
                ctx -> {
                    var root = tree(ctx, PLACED).root().transform();
                    root.localPosition(0.5f, -0.25f, 0.5f);
                    root.localRotation(new Quaternionf().rotationZ((float) Math.toRadians(12)));
                },
                stats -> merged(stats, 0));
        sameAsOff(s, "the root moved and turned", null);
        // longest axis as the 1.05 below: every part still lit as it was merged
        change(
                s,
                "the root squashed",
                ctx -> tree(ctx, PLACED).root().transform().localScale(1.05f, 0.9f, 1f),
                stats -> merged(stats, 0));
        sameAsOff(
                s,
                "the root squashed",
                ctx -> tree(ctx, PLACED).root().transform().localScale(1f, 1f, 1f));

        // what is drawn by its renderer from then on
        change(
                s,
                "the arm the swing hangs from moved",
                ctx -> object(ctx, ARM).transform().localPosition(9.3f, 5.6f, 13.5f),
                stats -> dropped(stats, 1));
        s.check(
                "the swing's renderer draws it",
                ctx -> renderer(ctx, PLACED, SWING).staticBatchedSections() == 0);
        sameAsOff(s, "the arm the swing hangs from moved", null);
        change(
                s,
                "a cube's material swapped",
                ctx -> renderer(ctx, PLACED, "Cube_2_2").setMaterials(new String[] {ref(ctx, 5)}),
                stats -> dropped(stats, 1));
        sameAsOff(s, "a cube's material swapped", null);
        change(
                s,
                "custom data set on a cube",
                ctx -> renderer(ctx, PLACED, "Cube_0_0").setCustomPrimitiveDataFloat(0, 1f),
                stats -> dropped(stats, 1));
        // set back before it is read again: alone in its key, it would be merged with nothing
        sameAsOff(s, "custom data set on a cube", ctx -> renderer(ctx, PLACED, "Cube_0_0")
                .resetCustomPrimitiveData());
        change(
                s,
                "a cube given a max draw distance",
                ctx -> renderer(ctx, PLACED, "Cube_0_2").setCullDistance(256f),
                stats -> dropped(stats, 1));
        sameAsOff(s, "a cube given a max draw distance", ctx -> renderer(ctx, PLACED, "Cube_0_2")
                .setCullDistance(0f));
        String armNear = "the arm the swing hangs from seen from four blocks";
        change(s, armNear, ctx -> object(ctx, ARM).setVisibleDistance(4f), stats -> dropped(stats, 1));
        s.check("the swing gone from the picture", ctx -> differing("a cube given a max draw distance", armNear) > 100);
        sameAsOff(s, armNear, ctx -> object(ctx, ARM).setVisibleDistance(0f));
        // the whole tree's distance takes no part out of a block
        change(
                s,
                "the prop seen from four blocks",
                ctx -> tree(ctx, PLACED).root().setVisibleDistance(4f),
                stats -> merged(stats, 0));
        s.check("none of it drawn", ctx -> StaticBatches.drawnLastFrame() == 0);
        String propFar = "the prop seen from further than it is";
        change(s, propFar, ctx -> tree(ctx, PLACED).root().setVisibleDistance(64f), stats -> merged(stats, 0));
        sameAsOff(s, propFar, ctx -> tree(ctx, PLACED).root().setVisibleDistance(0f));
        change(
                s,
                "a cube put on a joint",
                ctx -> object(ctx, "Cube_2_1").transform().bindToJoint(new NoPose(), 0),
                stats -> dropped(stats, 1));
        sameAsOff(s, "a cube put on a joint", ctx -> object(ctx, "Cube_2_1")
                .transform()
                .bindToJoint(null, -1));
        // at night with a light by the left wall's lower corner, the walls lit at each vertex look otherwise than lit
        // at one place: the pictures below tell which way a merge lit them
        s.step("night falls, a light by the left wall: where", ctx -> ctx.put(LIGHT_AT, besideTheLeftWall(ctx)));
        s.server("night falls, the day's cycle stopped, the light set", sc -> {
            BlockPos at = sc.get(LIGHT_AT);
            sc.put(LIGHT_WAS, sc.level().getBlockState(at));
            sc.put(DAYLIGHT_WAS, sc.level().getGameRules().getBoolean(GameRules.RULE_DAYLIGHT));
            sc.level().getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, sc.server());
            PackScenes.command(sc, "time set 18000");
            sc.level().setBlockAndUpdate(at, Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 15));
        });
        s.timeoutMs(10_000)
                .waitUntil(
                        "the night and the light on the client",
                        ctx -> ctx.mc().level.getDayTime() % 24000 > 13000
                                && ctx.mc().level.getBrightness(LightLayer.BLOCK, ctx.get(LIGHT_AT)) == 15);
        frames(s, "lit a while", 20);
        String eachVertex = "night: the walls lit at each vertex, the batch off";
        String onePlace = "night: the walls lit at one place";
        shoot(s, eachVertex, ctx -> ESClientConfig.setStaticBatching(false));
        shoot(s, onePlace, ctx -> walls(ctx, LightSampling.POINT));
        s.check("the walls lit at one place look otherwise", ctx -> {
            int differ = differing(eachVertex, onePlace);
            ctx.log(differ + " pixel(s) differ");
            return differ > 2_000;
        });
        s.step("the walls lit as their size says again, the batch on", ctx -> {
            walls(ctx, LightSampling.AUTO);
            ESClientConfig.setStaticBatching(true);
        });
        waitLive(s, "merged at night", PLACED, PARTS, 1);
        shoot(s, "merged at night", ctx -> {});
        sameAsOff(s, "merged at night", null);

        s.step(
                "the blocks as merged at the prop's scale",
                ctx -> ctx.put(MERGED_AT_SCALE, StaticBatches.blockMeshes(tree(ctx, PLACED))));
        change(
                s,
                "the prop scaled up a little: every part lit as before",
                ctx -> tree(ctx, PLACED).root().transform().localScale(1.05f, 1.05f, 1.05f),
                stats -> merged(stats, 0));
        frames(s, "a few frames on", 5);
        s.check("not merged again", ctx -> StaticBatches.blockMeshes(tree(ctx, PLACED))
                .equals(ctx.get(MERGED_AT_SCALE)));
        String scaled = "the prop scaled down: its walls lit at one place now, as drawn alone";
        s.step(scaled, ctx -> tree(ctx, PLACED).root().transform().localScale(0.85f, 0.85f, 0.85f));
        s.timeoutMs(15_000).waitUntil(scaled + ": merged again", ctx -> {
            StaticBatches.Stats stats = StaticBatches.stats(tree(ctx, PLACED));
            return stats != null
                    && "LIVE".equals(stats.state())
                    && stats.merged() == PARTS
                    && !StaticBatches.blockMeshes(tree(ctx, PLACED)).equals(ctx.get(MERGED_AT_SCALE));
        });
        shoot(s, scaled, ctx -> {});
        sameAsOff(s, scaled, ctx -> tree(ctx, PLACED).root().transform().localScale(1f, 1f, 1f));
        s.server("noon again, the light taken away", sc -> {
            sc.level().setBlockAndUpdate(sc.get(LIGHT_AT), sc.get(LIGHT_WAS));
            sc.state().remove(LIGHT_WAS);
            sc.level().getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(sc.<Boolean>get(DAYLIGHT_WAS), sc.server());
            PackScenes.command(sc, "time set 6000");
        });
        s.timeoutMs(10_000)
                .waitUntil(
                        "noon and no light on the client",
                        ctx -> ctx.mc().level.getDayTime() % 24000 < 12000
                                && ctx.mc().level.getBrightness(LightLayer.BLOCK, ctx.get(LIGHT_AT)) < 15);
        frames(s, "lit by day a while", 20);
        change(
                s,
                "a cube's flag taken off",
                ctx -> renderer(ctx, PLACED, "Cube_2_0").setStaticBatching(false),
                stats -> dropped(stats, 1));
        s.check(
                "its renderer draws it",
                ctx -> renderer(ctx, PLACED, "Cube_2_0").staticBatchedSections() == 0);
        sameAsOff(s, "a cube's flag taken off", null);
        s.check(
                "read with the flag off: merged without it",
                ctx -> StaticBatches.stats(tree(ctx, PLACED)).parts() == PARTS - 1);
        s.step("and put back", ctx -> renderer(ctx, PLACED, "Cube_2_0").setStaticBatching(true));
        waitLive(s, "read again, merged with it", PLACED, PARTS, 1);
        for (int i = 1; i <= 5; i++) {
            boolean hide = i % 2 == 1;
            boolean last = i == 5;
            change(
                    s,
                    "a cube " + (hide ? "hidden" : "shown") + ", time " + i,
                    ctx -> object(ctx, "Cube_1_0").setVisible(!hide),
                    stats -> last ? dropped(stats, 1) : merged(stats, hide ? 1 : 0));
        }
        change(
                s,
                "and shown, drawn by its renderer",
                ctx -> object(ctx, "Cube_1_0").setVisible(true),
                stats -> dropped(stats, 1));
        sameAsOff(s, "and shown, drawn by its renderer", null);

        String cleared = "every merge let go of, as leaving the world does";
        s.step(cleared, ctx -> {
            PrefabInstance tree = tree(ctx, PLACED);
            afterNextFrame(() -> {
                SHOTS.put(cleared, EsUiTest.screenSnapshot());
                buildsAfterClear = StaticBatches.builds();
                bytesAfterClear = StaticBatches.gpuBytes();
                markedAfterClear = !noneMarked(tree);
            });
            StaticBatches.clear();
        });
        s.timeoutMs(5_000).waitUntil(cleared + ": the next frame drawn", ctx -> caught);
        s.check("the very next frame: nothing kept, every part drawn by its renderer", ctx -> {
            ctx.log("merges " + buildsAfterClear + ", " + bytesAfterClear + " byte(s), any marked " + markedAfterClear);
            return buildsAfterClear == 0 && bytesAfterClear == 0 && !markedAfterClear;
        });
        sameAsOff(s, cleared, null);
        waitLive(s, "merged afresh", PLACED, PARTS, 1);

        s.step("the prop taken away", ctx -> LocalPrefabs.destroy(ctx.get(PLACED)));
        s.timeoutMs(60_000)
                .waitUntil(
                        "every merge deleted once no tree has used it for a while", ctx -> StaticBatches.builds() == 0);
        s.check("their buffers gone", ctx -> {
            List<Mesh> meshes = ctx.get(BLOCK_MESHES);
            for (Mesh mesh : meshes) {
                if (MeshRenderCache.peek(mesh) != null) {
                    return false;
                }
            }
            ctx.log("merged meshes left " + StaticBatches.gpuBytes() + " byte(s)");
            return StaticBatches.gpuBytes() == 0;
        });
    }

    // ---- steps

    private static void frames(ScenarioBuilder s, String what, int count) {
        s.step(what + ": counting", ctx -> ctx.put(FRAME, ESFrameDriver.drawnFrame()));
        s.timeoutMs(10_000).waitUntil(what, ctx -> ESFrameDriver.drawnFrame() - ctx.<Integer>get(FRAME) >= count);
    }

    /** {@code change} made; the picture and the batch's stats read at the end of the next whole frame. */
    private static void shoot(ScenarioBuilder s, String name, Consumer<TestContext> change) {
        s.step(name, ctx -> {
            PrefabInstance tree = ctx.get(PLACED);
            afterNextFrame(() -> {
                SHOTS.put(name, EsUiTest.screenSnapshot());
                StaticBatches.Stats stats = tree == null ? null : StaticBatches.stats(tree);
                if (stats != null) {
                    STATS.put(name, stats);
                } else {
                    STATS.remove(name);
                }
            });
            change.accept(ctx);
        });
        s.timeoutMs(5_000).waitUntil(name + ": the next frame drawn", ctx -> caught);
    }

    /** {@link #shoot}, the very next frame's stats as {@code expected} says. */
    private static void change(
            ScenarioBuilder s, String what, Consumer<TestContext> change, Predicate<StaticBatches.Stats> expected) {
        shoot(s, what, change);
        s.check(what + ": the very next frame", ctx -> {
            StaticBatches.Stats stats = STATS.get(what);
            ctx.log("stats " + stats);
            return expected.test(stats);
        });
    }

    /**
     * The batch off; the next frame's picture the same as the one shot {@code name} with it on; {@code beforeOn}; the
     * batch on again and the tree merged afresh.
     */
    private static void sameAsOff(ScenarioBuilder s, String name, @Nullable Consumer<TestContext> beforeOn) {
        String off = name + " (the batch off)";
        shoot(s, off, ctx -> ESClientConfig.setStaticBatching(false));
        s.check(name + ": drawn as every part on its own draws it", ctx -> {
            int prop = differing("off", "bare");
            int moved = differing(name, off);
            int allowed = Math.max(8, prop / 1000);
            ctx.log(moved + " pixel(s) differ, of the prop's " + prop + " (at most " + allowed + ")");
            return moved <= allowed && STATS.get(off) == null && noneMarked(tree(ctx, PLACED));
        });
        s.step(name + ": the batch on again", ctx -> {
            if (beforeOn != null) {
                beforeOn.accept(ctx);
            }
            ESClientConfig.setStaticBatching(true);
        });
        waitLive(s, name + ": merged again", PLACED, -1, 1);
    }

    /** The tree's batch live and its blocks drawn: {@code parts} parts, all merged ({@code -1}: any). */
    static void waitLive(ScenarioBuilder s, String what, String key, int parts, int trees) {
        s.timeoutMs(15_000).waitUntil(what, ctx -> {
            StaticBatches.Stats stats = StaticBatches.stats(tree(ctx, key));
            return stats != null
                    && "LIVE".equals(stats.state())
                    && (parts < 0 || stats.parts() == parts && stats.merged() == parts)
                    && stats.dropped() == 0
                    && StaticBatches.drawnLastFrame() >= trees * stats.drawn();
        });
    }

    private static boolean merged(@Nullable StaticBatches.Stats stats, int ownMeshes) {
        return stats != null
                && "LIVE".equals(stats.state())
                && stats.merged() == stats.parts()
                && stats.dropped() == 0
                && stats.ownMeshes() == ownMeshes;
    }

    private static boolean dropped(@Nullable StaticBatches.Stats stats, int count) {
        return stats != null
                && "LIVE".equals(stats.state())
                && stats.dropped() == count
                && stats.merged() == stats.parts() - count;
    }

    private static int differing(String a, String b) {
        int[] one = SHOTS.get(a), two = SHOTS.get(b);
        if (one == null || two == null) {
            return Integer.MAX_VALUE;
        }
        return EsUiTest.pixelsDiffering(one, two, TOLERANCE);
    }

    private static void walls(TestContext ctx, LightSampling sampling) {
        renderer(ctx, PLACED, "WallL").setLightSampling(sampling);
        renderer(ctx, PLACED, "WallR").setLightSampling(sampling);
    }

    /** In the level, just before the left wall's lower outer corner. */
    private static BlockPos besideTheLeftWall(TestContext ctx) {
        PrefabInstance tree = tree(ctx, PLACED);
        Vector3f at = tree.root().transform().localToWorld().transformPosition(new Vector3f(0.5f, 0.5f, 14f));
        tree.placedRotation().transform(at);
        Vec3 placed = tree.placedPosition();
        return BlockPos.containing(placed.x + at.x, placed.y + at.y, placed.z + at.z);
    }

    private static boolean noneMarked(PrefabInstance tree) {
        for (MeshRendererComponent renderer : renderers(tree)) {
            if (renderer.staticBatchedSections() != 0 || renderer.isStaticBatchedWhole()) {
                return false;
            }
        }
        return true;
    }

    // ---- the prop, which the shader pack's scenario places too

    /** High up at noon, looking 40 degrees up into the sky: nothing but sky behind the prop. */
    static void upIntoTheSky(ScenarioBuilder s) {
        s.setGameMode(GameType.SPECTATOR).server("high up, at noon, looking up into the sky", sc -> {
            var player = sc.player();
            if (sc.get(PackScenes.DAY_TIME) == null) {
                sc.put(PackScenes.DAY_TIME, sc.level().getDayTime());
            }
            PackScenes.command(sc, "time set 6000");
            player.connection.teleport(
                    Math.floor(player.getX()) + 400.5, player.getY() + 60, Math.floor(player.getZ()) + 0.5, 0f, -40f);
        });
        PackScenes.waitUntilThere(s);
    }

    static void writeAssets(TestContext ctx) {
        ctx.put(REFS, new String[] {
            CharacterExample.writeAsset(MeshResource.INSTANCE, CUBE_MESH, EsFixtures.propCube()),
            CharacterExample.writeAsset(MeshResource.INSTANCE, TWO_MESH, twoSections()),
            CharacterExample.writeAsset(MeshResource.INSTANCE, LOOSE_MESH, EsFixtures.propCube()),
            CharacterExample.writeAsset(MaterialResource.INSTANCE, GREY, tinted(GREY, 0.6f, 0.6f, 0.6f)),
            CharacterExample.writeAsset(MaterialResource.INSTANCE, RED, tinted(RED, 1f, 0f, 0f)),
            CharacterExample.writeAsset(MaterialResource.INSTANCE, BLUE, tinted(BLUE, 0f, 0f, 1f)),
            CharacterExample.writeAsset(MeshResource.INSTANCE, PYRAMID_MESH, EsFixtures.propPyramid())
        });
    }

    static void removeAssets(TestContext ctx) {
        EsFixtures.removeAsset(ctx, MeshResource.INSTANCE, CUBE_MESH);
        EsFixtures.removeAsset(ctx, MeshResource.INSTANCE, TWO_MESH);
        EsFixtures.removeAsset(ctx, MeshResource.INSTANCE, LOOSE_MESH);
        EsFixtures.removeAsset(ctx, MaterialResource.INSTANCE, GREY);
        EsFixtures.removeAsset(ctx, MaterialResource.INSTANCE, RED);
        EsFixtures.removeAsset(ctx, MaterialResource.INSTANCE, BLUE);
        EsFixtures.removeAsset(ctx, MeshResource.INSTANCE, PYRAMID_MESH);
    }

    static void waitResolved(ScenarioBuilder s, String key) {
        s.timeoutMs(10_000).waitUntil("every renderer's mesh there", ctx -> {
            for (MeshRendererComponent renderer : renderers(tree(ctx, key))) {
                if (renderer.mesh() == null) {
                    return false;
                }
            }
            return true;
        });
    }

    /**
     * Placed {@code back} blocks further along the camera's view than the first, turned so its +z runs along the view:
     * everything of it in one cell of a merge, x from 0 to 10, y from 0 to 9, z from 12 to 15.5.
     */
    static PrefabInstance place(TestContext ctx, float back) {
        String cube = ref(ctx, 0), two = ref(ctx, 1), loose = ref(ctx, 2);
        String grey = ref(ctx, 3), red = ref(ctx, 4), blue = ref(ctx, 5);
        ESObject root = new ESObject("StaticBatchingProp");
        root.addChild(part("WallL", cube, 2.45f, 4.5f, 15.25f, 4.9f, 9f, 0.5f, true, grey));
        root.addChild(part("WallR", cube, 7.55f, 4.5f, 15.25f, 4.9f, 9f, 0.5f, true, grey));
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 3; c++) {
                root.addChild(part(
                        "Cube_" + r + "_" + c,
                        cube,
                        1.5f + 3 * c,
                        1.5f + 3 * r,
                        14f,
                        1.2f,
                        1.2f,
                        1.2f,
                        true,
                        (r + c) % 2 == 0 ? red : blue));
            }
        }
        root.addChild(part(TWO, two, 9.3f, 1f, 13.5f, 1f, 1f, 1f, true, red, blue));
        ESObject arm = new ESObject(ARM);
        arm.transform().localPosition(9.3f, 5f, 13.5f);
        arm.addChild(part(SWING, cube, 0f, 0f, 0f, 0.8f, 0.8f, 0.8f, true, red));
        root.addChild(arm);
        root.addChild(part(LOOSE, loose, 9.3f, 7.5f, 13.5f, 0.8f, 0.8f, 0.8f, false, red));
        ESObject shadeless = part("ShadelessA", cube, 9.3f, 3.3f, 13.5f, 0.6f, 0.6f, 0.6f, true, red);
        shadeless.getComponent(MeshRendererComponent.class).setCastShadow(false);
        root.addChild(shadeless);
        shadeless = part("ShadelessB", cube, 0.5f, 8.6f, 13f, 0.6f, 0.6f, 0.6f, true, red);
        shadeless.getComponent(MeshRendererComponent.class).setCastShadow(false);
        root.addChild(shadeless);
        // slanted faces under a non-uniform scale, sheared by a turn beneath it, and mirrored: lit by the inverse
        // transpose whether merged or drawn alone
        String pyramid = ref(ctx, 6);
        ESObject squashed = new ESObject("Squashed");
        squashed.transform().localPosition(3f, 3f, 12.8f);
        squashed.transform().localScale(1.8f, 0.6f, 1f);
        ESObject tilted = part("Tilted", pyramid, 0f, 0f, 0f, 0.8f, 1.6f, 0.8f, true, red);
        tilted.transform().localRotation(new Quaternionf().rotationZ((float) Math.toRadians(35)));
        squashed.addChild(tilted);
        root.addChild(squashed);
        root.addChild(part("Mirrored", pyramid, 6f, 6f, 12.8f, -1.2f, 1.6f, 0.8f, true, blue));

        Quaternionf view = new Quaternionf().rotationX((float) Math.toRadians(-40));
        Vec3 eye = ctx.mc().player.getEyePosition();
        Vector3f corner = view.transform(new Vector3f(-5f, -4.5f, back));
        return LocalPrefabs.spawn(ctx.mc().level, root, eye.add(corner.x, corner.y, corner.z), view, null);
    }

    private static ESObject part(
            String name,
            String mesh,
            float x,
            float y,
            float z,
            float sx,
            float sy,
            float sz,
            boolean merged,
            String... materials) {
        ESObject object = new ESObject(name);
        object.transform().localPosition(x, y, z);
        object.transform().localScale(sx, sy, sz);
        MeshRendererComponent renderer = object.addComponent(new MeshRendererComponent());
        renderer.setMeshName(mesh);
        renderer.setMaterials(materials);
        renderer.setStaticBatching(merged);
        return object;
    }

    /** The prop cube, and the same a block higher in a second slot. */
    private static Mesh twoSections() {
        SubMesh cube = EsFixtures.propCube().submesh(0);
        float[] above = cube.positions().clone();
        for (int i = 1; i < above.length; i += 3) {
            above[i] += 1f;
        }
        return new Mesh(TWO_MESH, new String[0], new Matrix4f[0], new SubMesh[] {
            cube, new SubMesh(1, above, cube.normals(), cube.uv0(), null, null, null, cube.indices())
        });
    }

    private static MaterialData tinted(String name, float r, float g, float b) {
        return MaterialData.defaultMaterial(name).withParam(BuiltinShaders.TINT, MaterialValue.color(r, g, b, 1f));
    }

    /** The assets written for the prop: cube, two, loose, grey, red, blue, pyramid. */
    private static String ref(TestContext ctx, int which) {
        String[] refs = ctx.get(REFS);
        return refs[which];
    }

    static PrefabInstance tree(TestContext ctx, String key) {
        PrefabInstance tree = ctx.get(key);
        ctx.require("the prop is placed", tree != null);
        return tree;
    }

    private static ESObject object(TestContext ctx, String name) {
        for (ESObject found : tree(ctx, PLACED).root().findAllByName(name)) {
            return found;
        }
        throw new IllegalStateException("no " + name + " in the prop");
    }

    private static MeshRendererComponent renderer(TestContext ctx, String key, String name) {
        for (ESObject found : tree(ctx, key).root().findAllByName(name)) {
            return found.getComponent(MeshRendererComponent.class);
        }
        throw new IllegalStateException("no " + name + " in the prop");
    }

    private static List<MeshRendererComponent> renderers(PrefabInstance tree) {
        List<MeshRendererComponent> out = new ArrayList<>();
        collect(tree.root(), out);
        return out;
    }

    private static void collect(ESObject object, List<MeshRendererComponent> out) {
        MeshRendererComponent renderer = object.getComponent(MeshRendererComponent.class);
        if (renderer != null) {
            out.add(renderer);
        }
        for (ESObject child : object.childObjects()) {
            collect(child, out);
        }
    }

    /** A rig that poses nothing: an object put on one of its joints stays where it stands. */
    private static final class NoPose implements IPoseSource {
        @Override
        public Skeleton poseSkeleton() {
            return null;
        }

        @Override
        public ModelPose modelPose() {
            return null;
        }

        @Override
        public ESObject poseRoot() {
            return null;
        }

        @Override
        public int poseVersion() {
            return 0;
        }
    }
}
