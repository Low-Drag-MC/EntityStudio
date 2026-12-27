package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.far.FarCopies;
import com.lowdragmc.entitystudio.client.far.FarDrawing;
import com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.far.FarVisibilityComponent;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.client.CameraType;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A body seen from further than Minecraft shows it</b> (doc 99 §2.3), on a render distance of five chunks: a gold
 * tower 250 blocks off is drawn, its chunk loaded or gone; walked up to and away from again, every frame draws it once,
 * by its stand-in or by itself; one that walks is seen walking, and stands once its chunk is gone; blinded, nothing is
 * seen of it; ended, it goes.
 */
@LDLRegisterClient(
        name = "es_far_visibility",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class FarVisibilityScenario implements UIScenario {

    static final ResourceLocation TOWER = ResourceLocation.fromNamespaceAndPath("estest", "far_tower");
    private static final ResourceLocation WALKER = ResourceLocation.fromNamespaceAndPath("estest", "far_walker");

    static final String EYE = "es.far.eye";
    private static final String RENDER_DISTANCE = "es.far.render_distance";
    private static final String CLOUDS = "es.far.clouds";
    private static final String PICTURE = "es.far.picture";
    private static final String WALKED = "es.far.walked";

    static final double AWAY = 250;
    private static final float DISTANCE = 512f;
    /** Over any hill. */
    static final double HEIGHT = 200;

    static {
        Prefabs.register(TOWER, () -> {
            ESObject root = seen("tower");
            root.addChild(block(Blocks.GOLD_BLOCK, 16));
            return root;
        });
        Prefabs.register(WALKER, () -> {
            ESObject root = seen("walker");
            root.addComponent(new CharacterMovementComponent());
            WalkForwardComponent walk = new WalkForwardComponent();
            walk.setSpeed(4f);
            root.addComponent(walk);
            root.addChild(block(Blocks.EMERALD_BLOCK, 6));
            return root;
        });
    }

    /** The body watched, how many frames were drawn since, and in how many of them it was drawn other than once. */
    @Nullable
    private static UUID watched;

    private static int frames;
    private static int missed;
    private static int twice;
    private static final List<Drawn> BEFORE = new ArrayList<>();
    /** What there was in the first frames that did not draw it once. */
    private static final List<String> ODD = new ArrayList<>();

    private record Drawn(ESEntityRuntime trees, long at) {}

    private static final Consumer<RenderLevelStageEvent> WATCH = event -> {
        if (watched == null) {
            return;
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            BEFORE.clear();
            for (Entity each : new Entity[] {FarCopies.of(watched), real(watched)}) {
                ESEntityRuntime trees = each == null ? null : ESEntityRuntime.of(each);
                if (trees != null) {
                    BEFORE.add(new Drawn(trees, trees.lastDrawnNanos()));
                }
            }
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            int drawn = 0;
            for (Drawn each : BEFORE) {
                drawn += each.trees.lastDrawnNanos() == each.at ? 0 : 1;
            }
            frames++;
            missed += drawn == 0 ? 1 : 0;
            twice += drawn > 1 ? 1 : 0;
            if (drawn != 1 && ODD.size() < 12) {
                ODD.add("frame " + frames + " drawn " + drawn + ": stand-in " + describe(FarCopies.of(watched))
                        + ", itself " + describe(real(watched)));
            }
        }
    };

    private static String describe(@Nullable Entity body) {
        if (body == null) {
            return "none";
        }
        ESEntityRuntime trees = ESEntityRuntime.of(body);
        double away = body.position()
                .distanceTo(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition());
        return "#" + body.getId() + " of " + body.tickCount + " ticks, " + Math.round(away) + " off, "
                + (trees == null || trees.isEmpty()
                        ? "no trees"
                        : "seen from " + visibility(body).distance());
    }

    private static void watch(@Nullable UUID body) {
        watched = body;
        frames = 0;
        missed = 0;
        twice = 0;
        ODD.clear();
    }

    static ESObject seen(String name) {
        ESObject root = new ESObject(name);
        FarVisibilityComponent far = new FarVisibilityComponent();
        far.setDistance(DISTANCE);
        root.addComponent(far);
        return root;
    }

    static ESObject block(Block block, float size) {
        ESObject object = new ESObject("block");
        object.transform().localPosition(-size / 2, 0f, -size / 2);
        object.transform().localScale(size, size, size);
        BlockRendererComponent look = new BlockRendererComponent();
        look.setBlockState(block.defaultBlockState());
        object.addComponent(look);
        return object;
    }

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "render")
                .guiScale(2)
                .scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    /** A render distance of five chunks, the player up in the air and the chunk of {@link #towerAt} loaded and ticking. */
    static void begin(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        s.teardownServer("the bodies gone, no chunk forced", FarVisibilityScenario::cleanUp);
        EsUiTest.restorePlayerOnTeardown(s);
        s.teardown("the render distance and the clouds back", ctx -> {
            NeoForge.EVENT_BUS.unregister(WATCH);
            watch(null);
            if (ctx.get(RENDER_DISTANCE) != null) {
                ctx.mc().options.renderDistance().set(ctx.<Integer>get(RENDER_DISTANCE));
                ctx.mc().options.cloudStatus().set(ctx.<CloudStatus>get(CLOUDS));
            }
        });

        s.step("a render distance of five chunks, no clouds", ctx -> {
            ctx.put(RENDER_DISTANCE, ctx.mc().options.renderDistance().get());
            ctx.put(CLOUDS, ctx.mc().options.cloudStatus().get());
            ctx.mc().options.renderDistance().set(5);
            ctx.mc().options.cloudStatus().set(CloudStatus.OFF);
            ctx.mc().options.setCameraType(CameraType.FIRST_PERSON);
            ctx.mc().setScreen(null);
            NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderLevelStageEvent.class, WATCH);
        });
        // who stays up where they are put
        s.setGameMode(GameType.SPECTATOR).server("up in the air, noon, the tower's chunk loaded", sc -> {
            var player = sc.player();
            Vec3 eye = new Vec3(Math.floor(player.getX()) + 1200.5, HEIGHT, Math.floor(player.getZ()) + 900.5);
            sc.put(EYE, eye);
            sc.level().setDayTime(6000);
            daylight(sc, false);
            player.connection.teleport(eye.x, eye.y, eye.z, 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
            force(sc, towerAt(eye), true);
        });
        s.timeoutMs(20_000).waitUntilServer("it ticks", sc -> sc.level()
                .isPositionEntityTicking(BlockPos.containing(towerAt(eye(sc)))));
    }

    @Override
    public void define(ScenarioBuilder s) {
        begin(s);
        s.settleMs(1500).step("the empty sky", ctx -> aim(ctx, towerAt(eye(ctx)).add(0, 8, 0)));
        s.step("a picture of it", ctx -> ctx.put(PICTURE, EsUiTest.screenSnapshot()));

        s.server("the tower", sc -> sc.put(TOWER.toString(), put(sc, TOWER, towerAt(eye(sc)))));
        s.timeoutMs(10_000)
                .waitUntil(
                        "on this client: something stands for it", ctx -> trees(FarCopies.of(id(ctx, TOWER))) != null);
        s.check("Minecraft does not send it", ctx -> real(id(ctx, TOWER)) == null);
        seenEachFrame(s, TOWER, "250 blocks off");
        s.screenshot("far_tower_loaded");
        s.check("⭐ and it is on the screen", ctx -> {
            int other = EsUiTest.pixelsDiffering(ctx.get(PICTURE), EsUiTest.screenSnapshot(), 24);
            ctx.log("differs in " + other + " pixels; the projection reaches " + FarDrawing.depthFar());
            // sixteen blocks at 250; one who flies sees a tenth more than the 70° of the options
            double side = 16
                    / AWAY
                    / (2 * Math.tan(Math.toRadians(70 * 1.1 / 2)))
                    * ctx.mc().getWindow().getHeight();
            return other > side * side * 0.8 && other < side * side * 1.4;
        });

        // its state, as one of its watchers
        s.server("seen from further", sc -> visibility(body(sc, TOWER)).setDistance(600f));
        s.timeoutMs(3_000)
                .waitUntil(
                        "⭐ told so",
                        ctx -> visibility(FarCopies.of(id(ctx, TOWER))).distance() == 600f);
        s.server("moved four blocks up", sc -> body(sc, TOWER)
                .setPos(body(sc, TOWER).position().add(0, 4, 0)));
        s.timeoutMs(3_000)
                .waitUntil("⭐ and there", ctx -> FarCopies.of(id(ctx, TOWER)).getY() == HEIGHT + 4);

        // its chunk goes
        s.step("watch each frame", ctx -> watch(id(ctx, TOWER)));
        s.server("its chunk let go", sc -> force(sc, towerAt(eye(sc)), false));
        s.timeoutMs(20_000).waitUntilServer("unloaded", sc -> sc.level().getEntity(id(sc, TOWER)) == null);
        s.waitUntil("sixty frames on", ctx -> frames > 60);
        onceEachFrame(s, "through its chunk going");
        s.screenshot("far_tower_unloaded");

        // up to it, and away
        s.step("watch each frame", ctx -> watch(id(ctx, TOWER)));
        stand(s, "to thirty blocks from it", AWAY - 30);
        s.timeoutMs(20_000).waitUntil("the tower itself is here", ctx -> real(id(ctx, TOWER)) != null);
        s.timeoutMs(10_000)
                .waitUntil("⭐ and nothing stands for it any more", ctx -> FarCopies.of(id(ctx, TOWER)) == null);
        s.waitUntil("sixty frames on", ctx -> frames > 60);
        onceEachFrame(s, "walked up to");
        s.screenshot("far_tower_near");
        s.step("watch each frame", ctx -> watch(id(ctx, TOWER)));
        stand(s, "sixty blocks from it: in the level's fog", AWAY - 60);
        s.waitUntil("sixty frames on", ctx -> frames > 60);
        s.check("it is sent there", ctx -> {
            ctx.log("stand-in " + describe(FarCopies.of(id(ctx, TOWER))) + ", itself "
                    + describe(real(id(ctx, TOWER))));
            return real(id(ctx, TOWER)) != null && FarCopies.of(id(ctx, TOWER)) == null;
        });
        onceEachFrame(s, "in the level's fog");
        s.screenshot("far_tower_in_fog");
        for (int round = 1; round <= 3; round++) {
            s.step("watch each frame", ctx -> watch(id(ctx, TOWER)));
            stand(s, "a hundred blocks from it: no longer sent", AWAY - 100);
            s.timeoutMs(10_000)
                    .waitUntil("⭐ something stands for it again", ctx -> FarCopies.of(id(ctx, TOWER)) != null);
            s.waitUntil("a hundred frames on", ctx -> frames > 100);
            onceEachFrame(s, "walked away from, " + round);
            if (round < 3) {
                stand(s, "near again", AWAY - 40);
                s.timeoutMs(20_000)
                        .waitUntil(
                                "the tower itself is here",
                                ctx -> real(id(ctx, TOWER)) != null && FarCopies.of(id(ctx, TOWER)) == null);
            }
        }
        s.screenshot("far_tower_hundred");
        s.step("watch each frame", ctx -> watch(id(ctx, TOWER)));
        stand(s, "back", 0);
        s.waitUntil("a hundred frames on", ctx -> frames > 100);
        onceEachFrame(s, "further off");

        s.settleMs(2_500).server("blinded", sc -> sc.player()
                .addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 20_000, 0, false, false)));
        s.step("watch each frame", ctx -> watch(id(ctx, TOWER)));
        s.waitUntil("ten frames on", ctx -> frames > 10);
        s.check("⭐ blinded, nothing is seen of it", ctx -> {
            ctx.log(frames + " frames, not drawn in " + missed);
            return missed == frames;
        });
        s.settleMs(1_500).server("seeing again", sc -> sc.player().removeAllEffects());
        // for as long as it takes to see as far in it as one can: on five chunks, no less far than out of it
        s.settleMs(3_500).server("the eyes in water", sc -> sc.level()
                .setBlock(
                        eyes(sc),
                        Blocks.BARRIER.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true),
                        Block.UPDATE_CLIENTS));
        s.step("watch each frame", ctx -> watch(id(ctx, TOWER)));
        s.waitUntil("ten frames on", ctx -> frames > 10);
        s.check("⭐ in water, nothing is seen of it", ctx -> {
            var camera = ctx.mc().gameRenderer.getMainCamera();
            ctx.log(frames + " frames in " + camera.getFluidInCamera() + ", not drawn in " + missed + "; it could see "
                    + ctx.mc().player.getWaterVision());
            return camera.getFluidInCamera() == FogType.WATER && missed == frames;
        });
        s.settleMs(500).server("out of it", sc -> sc.level()
                .setBlock(eyes(sc), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS));
        stand(s, "to where it fades", -170);
        seenEachFrame(s, TOWER, "420 of 512 blocks off");
        s.screenshot("far_tower_fading");
        stand(s, "to near the end of how far it is seen", -250);
        seenEachFrame(s, TOWER, "500 of 512 blocks off");
        s.screenshot("far_tower_at_its_end");
        stand(s, "past it", -300);
        s.timeoutMs(5_000).waitUntil("⭐ too far: nothing stands for it", ctx -> FarCopies.of(id(ctx, TOWER)) == null);
        stand(s, "back", 0);
        s.timeoutMs(5_000).waitUntil("something stands for it again", ctx -> FarCopies.of(id(ctx, TOWER)) != null);

        // one that walks
        s.server("a walk of planks up there", sc -> {
            Vec3 from = walkFrom(eye(sc));
            for (int z = -4; z <= 60; z += 16) {
                force(sc, from.add(0, 0, z), true);
            }
            force(sc, from.add(0, 0, 60), true);
            for (int x = -2; x <= 2; x++) {
                for (int z = -4; z <= 60; z++) {
                    sc.level()
                            .setBlockAndUpdate(
                                    BlockPos.containing(from.add(x, -1, z)), Blocks.OAK_PLANKS.defaultBlockState());
                }
            }
        });
        s.timeoutMs(20_000)
                .waitUntilServer(
                        "it ticks",
                        sc -> sc.level().isPositionEntityTicking(BlockPos.containing(walkFrom(eye(sc))))
                                && sc.level()
                                        .isPositionEntityTicking(BlockPos.containing(
                                                walkFrom(eye(sc)).add(0, 0, 60))));
        s.server("a walker on it", sc -> sc.put(WALKER.toString(), put(sc, WALKER, walkFrom(eye(sc)))));
        s.timeoutMs(10_000)
                .waitUntil(
                        "on this client: something stands for it, walking",
                        ctx -> trees(FarCopies.of(id(ctx, WALKER))) != null && speed(ctx) > 3);
        s.settleMs(1_000).step("where it is", ctx -> {
            aim(ctx, FarCopies.of(id(ctx, WALKER)).position());
            ctx.put(WALKED, FarCopies.of(id(ctx, WALKER)).position());
        });
        seenEachFrame(s, WALKER, "walking");
        s.check("⭐ it walked on, as fast as it walks", ctx -> {
            Vec3 now = FarCopies.of(id(ctx, WALKER)).position();
            double far = now.distanceTo(ctx.get(WALKED));
            ctx.log("walked " + far + " blocks, at " + speed(ctx) + " a second");
            return far > 3 && Math.abs(speed(ctx) - 4) < 0.5;
        });
        s.screenshot("far_walker");
        s.step("watch each frame", ctx -> watch(id(ctx, WALKER)));
        s.server("its chunks let go", sc -> {
            Vec3 from = walkFrom(eye(sc));
            for (int z = -4; z <= 76; z += 8) {
                force(sc, from.add(0, 0, Math.min(z, 60)), false);
            }
        });
        s.settleMs(800)
                .timeoutMs(20_000)
                .waitUntilServer("unloaded", sc -> sc.level().getEntity(id(sc, WALKER)) == null);
        s.settleMs(800)
                .step(
                        "where it stands",
                        ctx -> ctx.put(WALKED, FarCopies.of(id(ctx, WALKER)).position()));
        s.check("⭐ it stands there, and does not walk where it stands", ctx -> {
            Vec3 now = FarCopies.of(id(ctx, WALKER)).position();
            ctx.log("moved " + now.distanceTo(ctx.get(WALKED)) + ", at " + speed(ctx) + " a second");
            return now.distanceTo(ctx.get(WALKED)) < 1e-3 && speed(ctx) < 1e-3;
        });
        onceEachFrame(s, "through its chunk going");

        s.server("the tower's chunk loaded again", sc -> force(sc, towerAt(eye(sc)), true));
        s.settleMs(500)
                .timeoutMs(20_000)
                .waitUntilServer("the tower back", sc -> sc.level().getEntity(id(sc, TOWER)) != null);
        s.server("and ended", sc -> body(sc, TOWER).discard());
        s.timeoutMs(3_000).waitUntil("⭐ gone from this client too", ctx -> FarCopies.of(id(ctx, TOWER)) == null);
    }

    static void cleanUp(ServerContext sc) {
        EsUiTest.discardAllSubjects(sc);
        sc.player().removeAllEffects();
        for (long chunk : sc.level().getForcedChunks().toLongArray()) {
            sc.level().setChunkForced(ChunkPos.getX(chunk), ChunkPos.getZ(chunk), false);
        }
        daylight(sc, true);
    }

    /** It is drawn, by whatever stands for it, in each of thirty frames. */
    static void seenEachFrame(ScenarioBuilder s, ResourceLocation prefab, String how) {
        s.step("watch each frame", ctx -> watch(id(ctx, prefab)));
        s.waitUntil("thirty frames on", ctx -> frames > 30);
        onceEachFrame(s, how);
    }

    private static void onceEachFrame(ScenarioBuilder s, String how) {
        s.check("⭐ " + how + ": every frame drew it, once", ctx -> {
            ctx.log(frames + " frames, not drawn in " + missed + ", twice in " + twice);
            ODD.forEach(ctx::log);
            return missed == 0 && twice == 0;
        });
    }

    static void stand(ScenarioBuilder s, String where, double ahead) {
        s.server(where, sc -> {
            Vec3 at = eye(sc).add(0, 0, ahead);
            var player = sc.player();
            player.connection.teleport(at.x, at.y, at.z, player.getYRot(), player.getXRot());
            player.setDeltaMovement(0, 0, 0);
        });
        s.timeoutMs(5_000).waitUntil("there", ctx -> Math.abs(ctx.mc().player.getZ() - eye(ctx).z - ahead) < 0.5);
    }

    private static BlockPos eyes(ServerContext sc) {
        return BlockPos.containing(sc.player().getEyePosition());
    }

    static Vec3 towerAt(Vec3 eye) {
        return eye.add(0, 0, AWAY);
    }

    private static Vec3 walkFrom(Vec3 eye) {
        return eye.add(40, 0, AWAY - 60);
    }

    static Vec3 eye(TestContext ctx) {
        return ctx.get(EYE);
    }

    static Vec3 eye(ServerContext sc) {
        return sc.get(EYE);
    }

    static UUID id(TestContext ctx, ResourceLocation prefab) {
        return ctx.get(prefab.toString());
    }

    static UUID id(ServerContext sc, ResourceLocation prefab) {
        return sc.get(prefab.toString());
    }

    static UUID put(ServerContext sc, ResourceLocation prefab, Vec3 at) {
        StudioEntity body = ESEntities.STUDIO_ENTITY.get().create(sc.level());
        body.setPos(at);
        body.setPrefabRef(prefab);
        sc.level().addFreshEntity(body);
        return body.getUUID();
    }

    static Entity body(ServerContext sc, ResourceLocation prefab) {
        Entity body = sc.level().getEntity(id(sc, prefab));
        if (body == null) {
            throw new IllegalStateException("no " + prefab + " in the level");
        }
        return body;
    }

    private static void daylight(ServerContext sc, boolean goesOn) {
        sc.level()
                .getGameRules()
                .getRule(GameRules.RULE_DAYLIGHT)
                .set(goesOn, sc.level().getServer());
    }

    static void force(ServerContext sc, Vec3 at, boolean on) {
        BlockPos pos = BlockPos.containing(at);
        sc.level().setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, on);
    }

    @Nullable
    static Entity real(UUID id) {
        for (Entity each : Minecraft.getInstance().level.entitiesForRendering()) {
            if (each.getUUID().equals(id)) {
                return each;
            }
        }
        return null;
    }

    @Nullable
    static ESEntityRuntime trees(@Nullable Entity body) {
        ESEntityRuntime trees = body == null ? null : ESEntityRuntime.of(body);
        return trees == null || trees.isEmpty() ? null : trees;
    }

    private static FarVisibilityComponent visibility(Entity body) {
        return trees(body).findAllCached(FarVisibilityComponent.class).getFirst();
    }

    /** How fast this client has the walker walking, blocks per second. */
    private static double speed(TestContext ctx) {
        Entity copy = FarCopies.of(id(ctx, WALKER));
        MovementComponent mover = copy == null ? null : ESEntityRuntime.drivingMover(copy);
        return mover == null ? 0 : mover.state().velocity.length();
    }

    static void aim(TestContext ctx, Vec3 at) {
        var player = ctx.mc().player;
        Vec3 to = at.subtract(player.getEyePosition());
        player.setYRot((float) Math.toDegrees(Math.atan2(-to.x, to.z)));
        player.setXRot((float) -Math.toDegrees(Math.atan2(to.y, Math.hypot(to.x, to.z))));
        player.yRotO = player.getYRot();
        player.xRotO = player.getXRot();
    }
}
