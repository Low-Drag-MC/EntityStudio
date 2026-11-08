package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.prefab.VanillaDrawing;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.client.CameraType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Set;

/**
 * <b>What a prop is culled by is what it draws</b> (doc 62): a prop with no box of its own — a gold block and a diamond
 * block ten blocks apart — is culled by the two together (it was never culled before), and while it is drawn, the block out
 * of view is skipped, as Unreal culls a primitive at a time.
 */
@LDLRegisterClient(name = "es_render_bounds", group = "entitystudio", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class RenderBoundsScenario implements UIScenario {

    private static final String PAIR = "es.render_bounds.pair";
    private static final String DRAWN = "es.render_bounds.drawn";
    private static final String FRAMES = "es.render_bounds.frames";
    private static final String GOLD = "Gold";
    private static final String DIAMOND = "Diamond";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "render").guiScale(2).scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        s.step("a prop of two blocks ten apart", ctx -> ctx.put(PAIR, EsFixtures.writePrefab("RenderBoundsPair", pair())
                .toString()));
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.CREATIVE)
                .server("out to open ground", sc -> {
                    var player = sc.player();
                    double x = player.getX() + 300, z = player.getZ() - 150;
                    int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
                    sc.level().getChunk(bx >> 4, bz >> 4);
                    int y = sc.level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, bx, bz);
                    player.connection.teleport(x, y, z, 0f, 0f);
                    player.setDeltaMovement(0, 0, 0);
                })
                .server("the prop, three blocks ahead", sc -> command(sc, "es spawn " + sc.get(PAIR)));
        s.step("first person", ctx -> ctx.mc().options.setCameraType(CameraType.FIRST_PERSON));
        s.timeoutMs(10_000).waitUntil("on this client: the prop built", ctx -> place(ctx, GOLD) != null);
        // where the two are, worked out from Minecraft's own conventions rather than from the transform the culling uses:
        // spawned facing south (yaw 0), a model turned its half turn puts a local x of −5 at the world's +5
        s.check("the blocks are where a prop facing south draws them", ctx -> {
            StudioEntity prop = EsUiTest.nearestStudioEntity(ctx);
            Vec3 gold = place(ctx, GOLD).subtract(prop.position());
            Vec3 diamond = place(ctx, DIAMOND).subtract(prop.position());
            ctx.log("facing " + prop.getYRot() + ", gold at " + gold + ", diamond at " + diamond);
            return Math.abs(prop.getYRot()) < 0.01 && gold.distanceTo(new Vec3(5, 1, 0)) < 0.01
                    && diamond.distanceTo(new Vec3(-6, 1, -2)) < 0.01;
        });
        s.check("it has no box of its own, and is culled by what it draws: both blocks", ctx -> {
            StudioEntity prop = EsUiTest.nearestStudioEntity(ctx);
            AABB box = RenderBounds.cullingBox(prop);
            ctx.log("no box " + !prop.hasBox() + ", culled by " + box);
            return !prop.hasBox() && box.getXsize() > 11 && box.getZsize() > 2;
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
            return middle.z - ctx.mc().player.getZ() > 14 && Math.abs(net.minecraft.util.Mth.wrapDegrees(
                    ctx.mc().player.getYRot() - 180f)) < 1f;
        });
        s.waitUntil("ten frames on", ctx -> frames(ctx) >= 10);
        s.step("when it was last drawn", ctx -> {
            ctx.put(DRAWN, handle(ctx).lastDrawnNanos());
            ctx.put(FRAMES, 0);
        });
        s.waitUntil("ten frames more", ctx -> frames(ctx) >= 10);
        s.check("not drawn at all: culled, where it never was before", ctx ->
                handle(ctx).lastDrawnNanos() == ctx.<Long>get(DRAWN));

        s.teardown("stop recording", ctx -> VanillaDrawing.recordDraws(false));
        s.teardownServer("the prop gone", EsUiTest::discardAllSubjects);
    }

    /** Recording from here, ten frames drawn with {@code block} among them: a poll is a frame. */
    private static void drawnOver(ScenarioBuilder s, String what, String block) {
        s.step("record from here", ctx -> {
            VanillaDrawing.recordDraws(true);
            ctx.put(FRAMES, 0);
        });
        s.timeoutMs(5_000).waitUntil(what + ": ten frames drawn, the " + block + " in them",
                ctx -> frames(ctx) >= 10 && drew(VanillaDrawing.recordedDraws(), block));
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
        root.addComponent(new com.lowdragmc.entitystudio.runtime.camera.CameraComponent());
        return root;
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
                Matrix4f world = tree.hostToWorld(new Matrix4f(), 1f).mul(found.transform().localToWorld());
                Vector3f at = world.getTranslation(new Vector3f());
                return new Vec3(at.x, at.y, at.z);
            }
        }
        return null;
    }

    private static void command(ServerContext sc, String command) {
        sc.server().getCommands().performPrefixedCommand(
                sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(), command);
    }
}
