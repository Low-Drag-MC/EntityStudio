package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A body whose tick another mod leaves out on the client goes where the server's does all the same
 * ({@code ClientLevelMixin}); one whose tick was cancelled stands still. A listener stands in for the mod: the tick
 * cancelled, and marked as never reached.
 */
@LDLRegisterClient(
        name = "es_left_out_tick",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class LeftOutTickScenario implements UIScenario {

    private static final String PREFAB = "LeftOutTickBody";
    private static final String FLOOR = "es.left_out_tick.floor";
    private static final String BODY = "es.left_out_tick.body";
    private static final String FROM = "es.left_out_tick.from";
    private static final String STOOD = "es.left_out_tick.stood";
    private static final String COUNTED = "es.left_out_tick.counted";

    private enum Ticks {
        AS_THEY_ARE,
        LEFT_OUT,
        CANCELLED
    }

    private static Ticks ticks = Ticks.AS_THEY_ARE;
    private static int leftOut;

    private static final Consumer<EntityTickEvent.Pre> OTHER_MOD = event -> {
        Entity entity = event.getEntity();
        if (ticks == Ticks.AS_THEY_ARE || !entity.level().isClientSide || !(entity instanceof StudioEntity)) {
            return;
        }
        event.setCanceled(true);
        if (ticks == Ticks.LEFT_OUT) {
            IESEntity.of(entity).esSetTickReached(false);
            leftOut++;
        }
    };

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world")
                .guiScale(2)
                .scenarioTimeoutMs(90_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("ticks as they are", ctx -> {
            ticks = Ticks.AS_THEY_ARE;
            NeoForge.EVENT_BUS.unregister(OTHER_MOD);
            EsFixtures.deletePrefabNamed(ctx, PREFAB);
        });
        s.teardownServer("the body gone", EsUiTest::discardAllSubjects);
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.CREATIVE).server("a floor in the sky, the player at its end", sc -> {
            var player = sc.player();
            BlockPos at = BlockPos.containing(player.getX() + 500, 200, player.getZ());
            for (int x = -4; x <= 4; x++) {
                for (int z = -4; z <= 28; z++) {
                    sc.level().setBlock(at.offset(x, -1, z), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
            sc.put(FLOOR, at);
            player.connection.teleport(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });
        EsUiTest.untilEntitiesTick(s, 20).server("a body five blocks ahead", sc -> {
            BlockPos at = sc.get(FLOOR);
            Entity body = StudioEntities.spawn(
                    sc.level(),
                    EsFixtures.writePrefab(PREFAB, body()),
                    new Vec3(at.getX() + 0.5, at.getY(), at.getZ() + 5.5),
                    new Quaternionf(),
                    StudioEntities.Options.DEFAULT,
                    null);
            sc.put(BODY, body.getId());
        });
        s.timeoutMs(10_000).waitUntil("on this client, its mover driving it", ctx -> {
            Entity body = body(ctx);
            return body != null && ESEntityRuntime.drivingMover(body) != null;
        });

        s.step("another mod leaves its tick out", ctx -> {
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, true, EntityTickEvent.Pre.class, OTHER_MOD);
            ticks = Ticks.LEFT_OUT;
            leftOut = 0;
            ctx.put(COUNTED, body(ctx).tickCount);
        });
        pushed(s, 6f);
        s.timeoutMs(5_000)
                .waitUntil(
                        "the client's went with it", ctx -> body(ctx).position().distanceTo(there(ctx)) < 0.2);
        s.check("each tick left out counted once", ctx -> {
            int counted = body(ctx).tickCount - ctx.<Integer>get(COUNTED);
            ctx.log(leftOut + " ticks left out, " + counted + " counted");
            return leftOut > 10 && counted == leftOut;
        });

        s.step("another mod cancels its tick instead", ctx -> {
            ticks = Ticks.CANCELLED;
            ctx.put(STOOD, body(ctx).position());
        });
        pushed(s, -6f);
        s.check("the client's stands where it was", ctx -> {
            ctx.log("stood at " + ctx.get(STOOD) + ", at " + body(ctx).position() + ", the server's at " + there(ctx));
            return body(ctx).position().distanceTo(ctx.get(STOOD)) < 0.01
                    && body(ctx).position().distanceTo(there(ctx)) > 4;
        });
        s.step("and lets it tick again", ctx -> ticks = Ticks.AS_THEY_ARE);
        s.timeoutMs(5_000)
                .waitUntil(
                        "the client's comes after it",
                        ctx -> body(ctx).position().distanceTo(there(ctx)) < 0.2);
    }

    /** The server's body pushed for a second and come to a stand. */
    private static void pushed(ScenarioBuilder s, float speed) {
        s.server("the body pushed at " + speed + " blocks a second", sc -> {
            Entity body = serverBody(sc);
            sc.put(FROM, body.position());
            ESEntityRuntime.drivingMover(body)
                    .queueLayeredMove(
                            LinearVelocityMove.push(new Vector3f(0f, 0f, speed), 1f, MoveMixMode.OVERRIDE_VELOCITY));
        });
        Vec3[] last = new Vec3[1];
        long[] lastTick = new long[1];
        s.timeoutMs(10_000).waitUntilServer("gone five blocks on the server, and standing", sc -> {
            // asked more than once in a tick, in which nothing moves
            long tick = sc.level().getGameTime();
            if (tick == lastTick[0]) {
                return false;
            }
            lastTick[0] = tick;
            Vec3 at = serverBody(sc).position();
            boolean stands = at.equals(last[0]) && at.distanceTo(sc.get(FROM)) > 5;
            last[0] = at;
            return stands;
        });
        s.server("where that is", sc -> sc.put(FROM, serverBody(sc).position()));
    }

    private static Vec3 there(TestContext ctx) {
        return ctx.get(FROM);
    }

    private static Entity serverBody(ServerContext sc) {
        return sc.level().getEntity(sc.<Integer>get(BODY));
    }

    private static Entity body(TestContext ctx) {
        return ctx.mc().level.getEntity(ctx.<Integer>get(BODY));
    }

    private static ESObject body() {
        ESObject root = new ESObject(PREFAB);
        root.addComponent(new CharacterMovementComponent());
        ESObject look = new ESObject("Look");
        look.transform().localPosition(0f, 1f, 0f);
        BlockRendererComponent block = new BlockRendererComponent();
        block.setBlockState(Blocks.IRON_BLOCK.defaultBlockState());
        look.addComponent(block);
        root.addChild(look);
        return root;
    }
}
