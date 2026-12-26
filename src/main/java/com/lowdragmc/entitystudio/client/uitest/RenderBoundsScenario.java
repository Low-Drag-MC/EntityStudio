package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent;
import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.prefab.VanillaDrawing;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BoundsSettings;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.client.CameraType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>What a prop is culled by is what it draws</b> (doc 62): a prop with no box of its own — a gold block and a diamond
 * block ten blocks apart, and an effect given a box of its own — is culled by them together (it was never culled before),
 * and while it is drawn, the block out of view is skipped, as Unreal culls a primitive at a time. Then each renderer's own
 * settings (§7): draw distances, never culled by distance, a box of its own, bounds scale, never culled, and an effect
 * hidden as a whole past its draw distance.
 */
@LDLRegisterClient(
        name = "es_render_bounds",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class RenderBoundsScenario implements UIScenario {

    private static final String PAIR = "es.render_bounds.pair";
    private static final String DRAWN = "es.render_bounds.drawn";
    private static final String FRAMES = "es.render_bounds.frames";
    private static final String GOLD = "Gold";
    private static final String DIAMOND = "Diamond";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "render")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        // before the player is taken home: a prop left behind in an unloaded chunk is a later scenario's subject
        s.teardownServer("the prop gone", EsUiTest::discardAllSubjects);
        EsUiTest.restorePlayerOnTeardown(s);
        s.teardown("the prefabs out of the library", ctx -> {
            for (String name : new String[] {"RenderBoundsPair", "RenderBoundsEditorPair", "RenderBoundsHat"}) {
                EsFixtures.deletePrefabNamed(ctx, name);
            }
        });
        s.step(
                "a prop of two blocks ten apart",
                ctx -> ctx.put(
                        PAIR, EsFixtures.writePrefab("RenderBoundsPair", pair()).toString()));

        // an editor's view culls a renderer at a time by its own frustum, as the level does (doc 79 §6.7). The two
        // blocks alone: an effect or a camera would draw the scene a second way (its preview). The level still draws
        // behind the editor, so nothing may stand in it that draws either block
        EsUiTest.clearSubjects(s);
        EsUiTest.openEditorWithProject(s);
        s.settleMs(1500).step("the two blocks alone, open in the editor", ctx -> ESEditor.current()
                .openPrefab(EsFixtures.writePrefab("RenderBoundsEditorPair", editorPair())));
        editorLooksAt(s, GOLD, 0f);
        s.check("the editor's camera on the gold block, the diamond block behind it", ctx -> {
            float gold = editorDepth(ctx, GOLD), diamond = editorDepth(ctx, DIAMOND);
            ctx.log("in front of the camera: gold " + gold + ", diamond " + diamond);
            return gold > 2 && diamond < -2;
        });
        drawnOver(s, "the editor looking at the gold block", "gold_block");
        s.check("and never the diamond block, behind its camera", ctx -> {
            ctx.log("drawn " + VanillaDrawing.recordedDraws());
            return !drew(VanillaDrawing.recordedDraws(), "diamond_block");
        });
        editorLooksAt(s, DIAMOND, 180f);
        s.check("the editor's camera on the diamond block, the gold block behind it", ctx -> {
            float gold = editorDepth(ctx, GOLD), diamond = editorDepth(ctx, DIAMOND);
            ctx.log("in front of the camera: gold " + gold + ", diamond " + diamond);
            return diamond > 2 && gold < -2;
        });
        drawnOver(s, "the editor looking at the diamond block", "diamond_block");
        s.check("and never the gold block", ctx -> {
            ctx.log("drawn " + VanillaDrawing.recordedDraws());
            return !drew(VanillaDrawing.recordedDraws(), "gold_block");
        });
        s.step("close the editor", ctx -> {
            VanillaDrawing.recordDraws(false);
            ctx.mc().setScreen(null);
        });

        s.setGameMode(GameType.CREATIVE).server("out to open ground", sc -> {
            var player = sc.player();
            double x = player.getX() + 300, z = player.getZ() - 150;
            int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
            sc.level().getChunk(bx >> 4, bz >> 4);
            int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
            player.connection.teleport(x, y, z, 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });
        EsUiTest.untilEntitiesTick(s, 3).server("the prop, three blocks ahead, turned south", sc -> {
            command(sc, "es spawn " + sc.get(PAIR));
            // /es spawn turns a prop to face its caller; every place below is worked out for one facing south
            command(sc, "execute as @e[type=es:studio_entity,sort=nearest,limit=1] at @s run tp @s ~ ~ ~ 0 0");
        });
        s.step("first person", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
        s.timeoutMs(10_000)
                .waitUntil(
                        "on this client: the prop built, facing south",
                        ctx -> place(ctx, GOLD) != null
                                && Math.abs(EsUiTest.nearestStudioEntity(ctx).getYRot()) < 0.01);
        // where the two are, worked out from Minecraft's own conventions rather than from the transform the culling
        // uses: spawned facing south (yaw 0), a model turned its half turn puts a local x of −5 at the world's +5
        s.check("the blocks are where a prop facing south draws them", ctx -> {
            StudioEntity prop = EsUiTest.nearestStudioEntity(ctx);
            Vec3 gold = place(ctx, GOLD).subtract(prop.position());
            Vec3 diamond = place(ctx, DIAMOND).subtract(prop.position());
            ctx.log("facing " + prop.getYRot() + ", gold at " + gold + ", diamond at " + diamond);
            return Math.abs(prop.getYRot()) < 0.01
                    && gold.distanceTo(new Vec3(5, 1, 0)) < 0.01
                    && diamond.distanceTo(new Vec3(-6, 1, -2)) < 0.01;
        });
        s.check("it has no box of its own, and is culled by what it draws: both blocks", ctx -> {
            StudioEntity prop = EsUiTest.nearestStudioEntity(ctx);
            AABB box = RenderBounds.cullingBox(prop);
            ctx.log("no box " + !prop.hasBox() + ", culled by " + box);
            return !prop.hasBox() && box.getXsize() > 11 && box.getZsize() > 2;
        });
        // vanilla's own question, which other mods cull by: EntityCulling hides what is behind a wall by its answer
        s.waitUntil("and by that same box for whoever else asks", ctx -> {
            StudioEntity prop = EsUiTest.nearestStudioEntity(ctx);
            return prop.getBoundingBoxForCulling().equals(RenderBounds.cullingBox(prop));
        });

        lookAt(s, GOLD);
        drawnOver(s, "looking at the gold block", "gold_block");
        s.check("and never the diamond block, out of view", ctx -> {
            ctx.log("drawn " + VanillaDrawing.recordedDraws());
            return !drew(VanillaDrawing.recordedDraws(), "diamond_block");
        });
        lookAt(s, DIAMOND);
        drawnOver(s, "looking at the diamond block", "diamond_block");
        s.check("and never the gold block", ctx -> {
            ctx.log("drawn " + VanillaDrawing.recordedDraws());
            return !drew(VanillaDrawing.recordedDraws(), "gold_block");
        });

        // a renderer's own settings (doc 62 §7), on this client's tree: culling is this client's alone
        lookAt(s, GOLD);
        s.check(
                "the gold block further off than three blocks",
                ctx -> ctx.mc().gameRenderer.getMainCamera().getPosition().distanceTo(place(ctx, GOLD)) > 4);
        s.step("the gold block's max draw distance three blocks", ctx -> settings(ctx, GOLD).maxDrawDistance = 3f);
        notDrawnOver(s, "past its max draw distance", "gold_block");
        s.step("and never culled by distance", ctx -> settings(ctx, GOLD).neverDistanceCull = true);
        drawnOver(s, "never culled by distance, past its max draw distance", "gold_block");
        s.step("its min draw distance twenty blocks instead", ctx -> {
            BoundsSettings gold = settings(ctx, GOLD);
            gold.neverDistanceCull = false;
            gold.maxDrawDistance = 0f;
            gold.minDrawDistance = 20f;
        });
        notDrawnOver(s, "nearer than its min draw distance", "gold_block");
        s.step("a box of its own forty blocks off to its side", ctx -> {
            BoundsSettings gold = settings(ctx, GOLD);
            gold.minDrawDistance = 0f;
            gold.useCustomBounds = true;
            gold.customCenter.set(0f, 0f, 40f);
            gold.customSize.set(1f, 1f, 1f);
        });
        notDrawnOver(s, "culled by its own box, out of view, not by the block in view", "gold_block");
        s.check("and the prop culled by that box", ctx -> {
            AABB box = RenderBounds.cullingBox(EsUiTest.nearestStudioEntity(ctx));
            ctx.log("culled by " + box);
            return box.getZsize() > 38;
        });
        s.step("no box of its own", ctx -> settings(ctx, GOLD).useCustomBounds = false);
        drawnOver(s, "culled by what it draws again", "gold_block");

        s.step("the diamond block's bounds forty times as big", ctx -> settings(ctx, DIAMOND).boundsScale = 40f);
        drawnOver(s, "out of view, but its bounds round the camera", "diamond_block");
        s.check("and the prop culled by them", ctx -> {
            AABB box = RenderBounds.cullingBox(EsUiTest.nearestStudioEntity(ctx));
            ctx.log("culled by " + box);
            return box.getXsize() > 38 && box.getYsize() > 38;
        });
        s.step("as big as it is, and never culled", ctx -> {
            BoundsSettings diamond = settings(ctx, DIAMOND);
            diamond.boundsScale = 1f;
            diamond.neverCulled = true;
        });
        drawnOver(s, "never culled: out of view and drawn", "diamond_block");
        s.check("nor by another mod: its box is too big for any wall to hide", ctx -> {
            AABB box = EsUiTest.nearestStudioEntity(ctx).getBoundingBoxForCulling();
            ctx.log("culled by " + box);
            return box.getSize() > 1.0e6;
        });

        // ⚠️ well off before turning away: vanilla's frustum is moved back to take in the camera's whole 8-block cell
        // (LevelRenderer.offsetFrustum), and a box in that cell is drawn behind the camera as well
        s.server("fifteen blocks north of it, facing away", sc -> {
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY(), player.getZ() - 15, 180f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });
        s.timeoutMs(5_000).waitUntil("there, facing north", ctx -> {
            ctx.put(FRAMES, 0);
            Vec3 middle = place(ctx, GOLD).add(place(ctx, DIAMOND)).scale(0.5);
            return middle.z - ctx.mc().player.getZ() > 14
                    && Math.abs(Mth.wrapDegrees(ctx.mc().player.getYRot() - 180f)) < 1f;
        });
        drawnOver(s, "facing away, the diamond block never culled", "diamond_block");
        s.check("and the gold block not", ctx -> {
            ctx.log("drawn " + VanillaDrawing.recordedDraws());
            return !drew(VanillaDrawing.recordedDraws(), "gold_block");
        });
        s.step("culled like the rest", ctx -> {
            settings(ctx, DIAMOND).neverCulled = false;
            ctx.put(FRAMES, 0);
        });
        s.waitUntil("ten frames on", ctx -> frames(ctx) >= 10);
        s.step("when it was last drawn", ctx -> {
            ctx.put(DRAWN, handle(ctx).lastDrawnNanos());
            ctx.put(FRAMES, 0);
        });
        s.waitUntil("ten frames more", ctx -> frames(ctx) >= 10);
        s.check(
                "not drawn at all: culled, where it never was before",
                ctx -> handle(ctx).lastDrawnNanos() == ctx.<Long>get(DRAWN));

        // a vanilla body wearing a prefab, past its distance: drawn for the hat's renderer never culled by distance
        // alone, not the rest of the hat, not its own model. Past it with Minecraft's Entity Distance at its lowest,
        // which vanilla takes up each frame (LevelRenderer.setupRender)
        s.step("a hat: an iron block never culled by distance, a copper block culled", ctx -> {
            ctx.put(HAT, EsFixtures.writePrefab("RenderBoundsHat", hat()).toString());
            ctx.put(DISTANCE_SCALING, ctx.mc().options.entityDistanceScaling().get());
            ctx.mc().options.entityDistanceScaling().set(0.5);
            ctx.put(FRAMES, 0);
        });
        s.waitUntil("Entity Distance taken up", ctx -> frames(ctx) >= 3);
        s.step("a pig's distance now, and twelve blocks past it", ctx -> {
            double reach = 0.9 * 64 * Entity.getViewScale();
            ctx.log("a pig is drawn " + reach + " blocks off; render distance "
                    + ctx.mc().options.getEffectiveRenderDistance());
            ctx.put(PIG_AWAY, reach + 12);
        });
        s.check(
                "still where the server sends a pig",
                ctx -> ctx.<Double>get(PIG_AWAY) < (ctx.mc().options.getEffectiveRenderDistance() - 1) * 16);
        s.server("a pig that far ahead, wearing it", sc -> {
            var player = sc.player();
            double x = player.getX(), z = player.getZ() - sc.<Double>get(PIG_AWAY);
            int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));
            command(
                    sc,
                    String.format(
                            Locale.ROOT,
                            "summon minecraft:pig %.2f %d %.2f {NoAI:1b,Silent:1b,Tags:[\"%s\"]}",
                            x,
                            y,
                            z,
                            PIG_TAG));
            command(sc, "es mount @e[tag=" + PIG_TAG + ",limit=1] hat " + sc.get(HAT) + " additive");
        });
        s.timeoutMs(10_000).waitUntil("on this client: the pig wearing it", ctx -> pig(ctx) != null);
        s.step("watching the pig's own model, looking at it", ctx -> {
            PIG_DRAWN.set(0);
            NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderLivingEvent.Post.class, WATCH_PIG);
            aim(ctx, pig(ctx).position().add(0, 1.5, 0));
        });
        drawnOver(s, "the pig past its distance, the hat's iron block never culled by distance", "iron_block");
        s.check("and that alone: not the copper block, not the pig's own model", ctx -> {
            ctx.log("drawn " + VanillaDrawing.recordedDraws() + ", the pig " + PIG_DRAWN.get() + " times");
            return !drew(VanillaDrawing.recordedDraws(), "copper_block") && PIG_DRAWN.get() == 0;
        });
        s.step("a pig vanilla never culls", ctx -> {
            pig(ctx).noCulling = true;
            PIG_DRAWN.set(0);
        });
        drawnOver(s, "a pig vanilla never culls, past its distance", "iron_block");
        s.check("the same: not the copper block, not the pig's own model", ctx -> {
            ctx.log("drawn " + VanillaDrawing.recordedDraws() + ", the pig " + PIG_DRAWN.get() + " times");
            return !drew(VanillaDrawing.recordedDraws(), "copper_block") && PIG_DRAWN.get() == 0;
        });
        s.step("Entity Distance as it was", ctx -> {
            ctx.mc().options.entityDistanceScaling().set(ctx.<Double>get(DISTANCE_SCALING));
            pig(ctx).noCulling = false;
            PIG_DRAWN.set(0);
        });
        drawnOver(s, "the pig within its distance", "copper_block");
        s.check(
                "all of it: the iron block, and the pig's own model",
                ctx -> drew(VanillaDrawing.recordedDraws(), "iron_block") && PIG_DRAWN.get() > 0);
        s.check("another mod culls the pig by a box with the hat in it", ctx -> {
            AABB box = pig(ctx).getBoundingBoxForCulling();
            ctx.log("its own box " + pig(ctx).getBoundingBox() + ", culled by " + box);
            return box.maxY > pig(ctx).getBoundingBox().maxY + 2;
        });
        s.step("past its distance again, all of the hat culled by distance", ctx -> {
            ctx.mc().options.entityDistanceScaling().set(0.5);
            hatOf(pig(ctx))
                    .root()
                    .findAllByName("Hat")
                    .getFirst()
                    .getComponent(BlockRendererComponent.class)
                    .boundsSettings()
                    .neverDistanceCull = false;
            ctx.put(FRAMES, 0);
        });
        // nothing is measured out there: a box kept from before would stay where the pig was
        s.waitUntil("another mod culls it by its own box, which moves with it", ctx -> {
            Pig pig = pig(ctx);
            return frames(ctx) >= 3 && pig.getBoundingBoxForCulling().equals(pig.getBoundingBox());
        });
        s.step(
                "Entity Distance back",
                ctx -> ctx.mc().options.entityDistanceScaling().set(ctx.<Double>get(DISTANCE_SCALING)));
        s.waitUntil("and by one with the hat in it again", ctx -> {
            Pig pig = pig(ctx);
            return pig.getBoundingBoxForCulling().maxY > pig.getBoundingBox().maxY + 2;
        });
        s.step("the pig, to be found without its hat", ctx -> ctx.put(PIG, pig(ctx)));
        s.server("the hat off", sc -> command(sc, "es unmount @e[tag=" + PIG_TAG + ",limit=1] hat"));
        s.waitUntil("its own box for good, with nothing mounted", ctx -> {
            Pig pig = ctx.get(PIG);
            return !IESEntity.of(pig).hasESContent()
                    && pig.getBoundingBoxForCulling().equals(pig.getBoundingBox());
        });

        // a tree standing in the level by itself, no entity under it: culled as the prop is (doc 79 §6.7). Laid out as
        // the prop was, three blocks ahead and facing south, so the blocks fall where the prop's did
        s.step(
                "this client's own tree three blocks north: an emerald block and a lapis block, as the prop's two",
                ctx -> {
                    var player = ctx.mc().player;
                    Vec3 at = new Vec3(Math.floor(player.getX()), player.getY(), Math.floor(player.getZ()) - 3);
                    Quaternionf south = new Quaternionf().rotationY((float) Math.PI);
                    ctx.put(PLACED, LocalPrefabs.spawn(ctx.mc().level, placedPair(), at, south, null));
                    aim(ctx, placed(ctx, PLACED, PLACED_EMERALD));
                });
        drawnOver(s, "looking at the placed tree's emerald block", "emerald_block");
        s.check("and never its lapis block, out of view", ctx -> {
            ctx.log("drawn " + VanillaDrawing.recordedDraws());
            return !drew(VanillaDrawing.recordedDraws(), "lapis_block");
        });
        s.step("look at the lapis block", ctx -> aim(ctx, placed(ctx, PLACED, PLACED_LAPIS)));
        drawnOver(s, "looking at the placed tree's lapis block", "lapis_block");
        s.check("and never its emerald block", ctx -> {
            ctx.log("drawn " + VanillaDrawing.recordedDraws());
            return !drew(VanillaDrawing.recordedDraws(), "emerald_block");
        });
        // well off before turning away, as for the prop: vanilla's frustum takes in the camera's whole 8-block cell
        s.server("fifteen blocks south of it, facing away", sc -> {
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY(), player.getZ() + 15, 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });
        s.timeoutMs(5_000).waitUntil("there, facing south", ctx -> {
            Vec3 tree = ctx.<PrefabInstance>get(PLACED).placedPosition();
            return ctx.mc().player.getZ() - tree.z > 14
                    && Math.abs(Mth.wrapDegrees(ctx.mc().player.getYRot())) < 1f;
        });
        s.step("record from here", ctx -> {
            VanillaDrawing.recordDraws(true);
            ctx.put(FRAMES, 0);
        });
        s.waitUntil("facing away from the placed tree: ten frames on", ctx -> frames(ctx) >= 10);
        s.check("neither of its blocks drawn", ctx -> {
            ctx.log("drawn " + VanillaDrawing.recordedDraws());
            return !drew(VanillaDrawing.recordedDraws(), "emerald_block")
                    && !drew(VanillaDrawing.recordedDraws(), "lapis_block");
        });
        // past its distance: a tree a block big is seen as far as a block is, 64 blocks at Entity Distance 100%
        s.step("a one-block tree, a redstone block, half as far again as a block is seen, ahead", ctx -> {
            double reach = 64 * Entity.getViewScale();
            double away = reach * 1.5;
            ctx.log("a block is seen " + reach + " blocks off; the tree " + away + " ahead; the far plane "
                    + ctx.mc().gameRenderer.getDepthFar());
            ctx.require(
                    "in the frustum's depth", away + 4 < ctx.mc().gameRenderer.getDepthFar());
            var player = ctx.mc().player;
            Vec3 at = new Vec3(player.getX(), player.getY(), player.getZ() + away);
            ctx.put(PLACED_FAR, LocalPrefabs.spawn(ctx.mc().level, placedFar(), at, new Quaternionf(), null));
            aim(ctx, placed(ctx, PLACED_FAR, PLACED_REDSTONE));
            VanillaDrawing.recordDraws(true);
            ctx.put(FRAMES, 0);
        });
        s.waitUntil("looking at it past its distance: ten frames on", ctx -> frames(ctx) >= 10);
        s.check("not drawn", ctx -> {
            ctx.log("drawn " + VanillaDrawing.recordedDraws());
            return !drew(VanillaDrawing.recordedDraws(), "redstone_block");
        });
        s.step(
                "its block never culled by distance",
                ctx -> placedSettings(ctx, PLACED_FAR, PLACED_REDSTONE).neverDistanceCull = true);
        drawnOver(s, "never culled by distance: in view, and drawn", "redstone_block");

        s.teardown("stop recording", ctx -> VanillaDrawing.recordDraws(false));
        s.teardown("the placed trees gone", ctx -> {
            LocalPrefabs.destroy(ctx.get(PLACED));
            LocalPrefabs.destroy(ctx.get(PLACED_FAR));
        });
        s.teardown("stop watching the pig, Entity Distance as it was", ctx -> {
            NeoForge.EVENT_BUS.unregister(WATCH_PIG);
            Double scaling = ctx.get(DISTANCE_SCALING);
            if (scaling != null) {
                ctx.mc().options.entityDistanceScaling().set(scaling);
            }
        });
        s.teardownServer("the pig gone", sc -> command(sc, "kill @e[tag=" + PIG_TAG + "]"));
    }

    private static final String PLACED = "es.render_bounds.placed";
    private static final String PLACED_FAR = "es.render_bounds.placed_far";
    private static final String PLACED_EMERALD = "PlacedEmerald";
    private static final String PLACED_LAPIS = "PlacedLapis";
    private static final String PLACED_REDSTONE = "PlacedRedstone";

    /** The prop's two blocks where the prop has them, and nothing else. */
    private static ESObject editorPair() {
        ESObject root = new ESObject("RenderBoundsEditorPair");
        root.addChild(block(GOLD, Blocks.GOLD_BLOCK, -5, 0));
        root.addChild(block(DIAMOND, Blocks.DIAMOND_BLOCK, 6, 2));
        return root;
    }

    /** The editor's camera four blocks off {@code name}'s block, on the side {@code yaw} turns it to, level with it. */
    private static void editorLooksAt(ScenarioBuilder s, String name, float yaw) {
        s.settleMs(300).step("the editor's camera on the " + name + " block", ctx -> {
            var scene = EsUiTest.prefab(ctx).sceneView.sceneEditor.scene;
            scene.setZoom(4f);
            scene.setCenter(editorBlock(name));
            scene.setCameraYawAndPitch(yaw, 0f);
        });
    }

    /** How far in front of the editor's camera {@code name}'s block is; behind it, below zero. */
    private static float editorDepth(TestContext ctx, String name) {
        var camera = EsUiTest.prefab(ctx).sceneView.sceneEditor.scene.getRenderer();
        ctx.require("the viewport has a renderer", camera != null);
        Vector3f eye = new Vector3f(camera.getEyePos());
        Vector3f forward = new Vector3f(camera.getLookAt()).sub(eye).normalize();
        return editorBlock(name).sub(eye).dot(forward);
    }

    /** The middle of {@code name}'s block in the editor, whose scene is the tree's own space. */
    private static Vector3f editorBlock(String name) {
        return GOLD.equals(name) ? new Vector3f(-4.5f, 1.5f, 0.5f) : new Vector3f(6.5f, 1.5f, 2.5f);
    }

    /** The prop's two blocks again, as other blocks, so what the placed tree draws is told from what the prop does. */
    private static ESObject placedPair() {
        ESObject root = new ESObject("RenderBoundsPlaced");
        root.addChild(block(PLACED_EMERALD, Blocks.EMERALD_BLOCK, -5, 0));
        root.addChild(block(PLACED_LAPIS, Blocks.LAPIS_BLOCK, 6, 2));
        return root;
    }

    private static ESObject placedFar() {
        ESObject root = new ESObject("RenderBoundsPlacedFar");
        root.addChild(block(PLACED_REDSTONE, Blocks.REDSTONE_BLOCK, 0, 0));
        return root;
    }

    /** Where an object of the placed tree under {@code key} is in the level. */
    private static Vec3 placed(TestContext ctx, String key, String name) {
        PrefabInstance tree = ctx.get(key);
        ctx.require("the tree " + key + " stands in the level", tree != null && !tree.isDestroyed());
        for (ESObject found : tree.root().findAllByName(name)) {
            Matrix4f world =
                    tree.hostToWorld(new Matrix4f(), 1f).mul(found.transform().localToWorld());
            Vector3f at = world.getTranslation(new Vector3f());
            return new Vec3(at.x, at.y, at.z);
        }
        throw new IllegalStateException("no " + name + " in " + key);
    }

    private static BoundsSettings placedSettings(TestContext ctx, String key, String name) {
        PrefabInstance tree = ctx.get(key);
        for (ESObject found : tree.root().findAllByName(name)) {
            return found.getComponent(BlockRendererComponent.class).boundsSettings();
        }
        throw new IllegalStateException("no " + name + " in " + key);
    }

    private static final String HAT = "es.render_bounds.hat";
    private static final String DISTANCE_SCALING = "es.render_bounds.distance_scaling";
    private static final String PIG_AWAY = "es.render_bounds.pig_away";
    private static final String PIG = "es.render_bounds.pig";
    private static final String PIG_TAG = "es_render_bounds_pig";
    /** How many times the pig's own model was drawn: vanilla posts this after drawing it, and not when it is cancelled */
    private static final AtomicInteger PIG_DRAWN = new AtomicInteger();

    @SuppressWarnings("rawtypes")
    private static final Consumer<RenderLivingEvent.Post> WATCH_PIG = event -> {
        if (event.getEntity() instanceof Pig pig && hatOf(pig) != null) {
            PIG_DRAWN.incrementAndGet();
        }
    };

    /** An iron block a block and a half up, never culled by distance, and a copper block on it that is */
    private static ESObject hat() {
        ESObject root = new ESObject("RenderBoundsHat");
        ESObject iron = block("Hat", Blocks.IRON_BLOCK, 0, 0);
        iron.transform().localPosition(0f, 1.5f, 0f);
        iron.getComponent(BlockRendererComponent.class).boundsSettings().neverDistanceCull = true;
        root.addChild(iron);
        ESObject copper = block("Crown", Blocks.COPPER_BLOCK, 0, 0);
        copper.transform().localPosition(0f, 2.5f, 0f);
        root.addChild(copper);
        return root;
    }

    /** The pig wearing the hat, on this client, once its tree is built. */
    @Nullable
    private static Pig pig(TestContext ctx) {
        var player = ctx.mc().player;
        for (var pig : ctx.mc()
                .level
                .getEntitiesOfClass(Pig.class, player.getBoundingBox().inflate(128))) {
            if (hatOf(pig) != null) {
                return pig;
            }
        }
        return null;
    }

    @Nullable
    private static PrefabInstance hatOf(Entity pig) {
        ESEntityRuntime runtime = ESEntityRuntime.of(pig);
        return runtime == null ? null : runtime.instance("hat");
    }

    /** Recording from here, ten frames drawn with {@code block} among them: a poll is a frame. */
    private static void drawnOver(ScenarioBuilder s, String what, String block) {
        s.step("record from here", ctx -> {
            VanillaDrawing.recordDraws(true);
            ctx.put(FRAMES, 0);
        });
        s.timeoutMs(5_000)
                .waitUntil(
                        what + ": ten frames drawn, the " + block + " in them",
                        ctx -> frames(ctx) >= 10 && drew(VanillaDrawing.recordedDraws(), block));
    }

    /** Recording from here, ten frames in which the prop is drawn and {@code block} is not: a poll is a frame. */
    private static void notDrawnOver(ScenarioBuilder s, String what, String block) {
        s.step("record from here", ctx -> {
            VanillaDrawing.recordDraws(true);
            ctx.put(FRAMES, 0);
            ctx.put(DRAWN, handle(ctx).lastDrawnNanos());
        });
        s.waitUntil(what + ": ten frames on", ctx -> frames(ctx) >= 10);
        s.check(what + ": the prop drawn, the " + block + " not", ctx -> {
            ctx.log("drawn " + VanillaDrawing.recordedDraws());
            return handle(ctx).lastDrawnNanos() != ctx.<Long>get(DRAWN) && !drew(VanillaDrawing.recordedDraws(), block);
        });
    }

    private static int frames(TestContext ctx) {
        int frames = ctx.<Integer>get(FRAMES) + 1;
        ctx.put(FRAMES, frames);
        return frames;
    }

    /** Not mirror images of each other: a culling turned the wrong way would not find the same two */
    private static ESObject pair() {
        ESObject root = new ESObject("RenderBoundsPair");
        root.addChild(block(GOLD, Blocks.GOLD_BLOCK, -5, 0));
        root.addChild(block(DIAMOND, Blocks.DIAMOND_BLOCK, 6, 2));
        // a renderer's kind with nothing to draw: it must not keep the prop from being culled (review 11-08)
        root.addComponent(new CameraComponent());
        // an effect cannot say how far it reaches, and would keep the prop from being culled — but for a box of its own
        PhotonFxPlayerComponent fx = new PhotonFxPlayerComponent();
        fx.setFx("photon:test");
        fx.setLoop(true);
        fx.boundsSettings().useCustomBounds = true;
        fx.boundsSettings().customCenter.set(0f, 0.5f, 0f);
        root.addComponent(fx);
        return root;
    }

    /** The bounds settings of the block renderer on {@code name}, in this client's tree. */
    private static BoundsSettings settings(TestContext ctx, String name) {
        for (PrefabInstance tree : handle(ctx).all()) {
            for (ESObject found : tree.root().findAllByName(name)) {
                return found.getComponent(BlockRendererComponent.class).boundsSettings();
            }
        }
        throw new IllegalStateException("no " + name + " in the prop");
    }

    private static ESObject block(String name, Block block, float x, float z) {
        ESObject object = new ESObject(name);
        object.transform().localPosition(x, 1f, z);
        BlockRendererComponent look = new BlockRendererComponent();
        look.setBlockState(block.defaultBlockState());
        object.addComponent(look);
        return object;
    }

    private static boolean drew(Set<String> drawn, String block) {
        return drawn.stream().anyMatch(line -> line.startsWith("block minecraft:" + block));
    }

    private static void lookAt(ScenarioBuilder s, String block) {
        s.step("look at the " + block, ctx -> aim(ctx, place(ctx, block)));
    }

    /** The player turned to look straight at {@code at}. */
    private static void aim(TestContext ctx, Vec3 at) {
        var player = ctx.mc().player;
        Vec3 eye = player.getEyePosition();
        double dx = at.x - eye.x, dy = at.y - eye.y, dz = at.z - eye.z;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
        player.setYRot(yaw);
        player.setXRot(pitch);
        player.yRotO = yaw;
        player.xRotO = pitch;
    }

    private static ESEntityRuntime handle(TestContext ctx) {
        return ESEntityRuntime.of(EsUiTest.nearestStudioEntity(ctx));
    }

    /** Where an object of the prop is in the level on this client, or null before it is built. */
    @Nullable
    private static Vec3 place(TestContext ctx, String name) {
        StudioEntity prop = EsUiTest.nearestStudioEntity(ctx);
        ESEntityRuntime runtime = prop == null ? null : ESEntityRuntime.of(prop);
        if (runtime == null) {
            return null;
        }
        for (PrefabInstance tree : runtime.all()) {
            for (ESObject found : tree.root().findAllByName(name)) {
                Matrix4f world = tree.hostToWorld(new Matrix4f(), 1f)
                        .mul(found.transform().localToWorld());
                Vector3f at = world.getTranslation(new Vector3f());
                return new Vec3(at.x, at.y, at.z);
            }
        }
        return null;
    }

    private static void command(ServerContext sc, String command) {
        sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(), command);
    }
}
