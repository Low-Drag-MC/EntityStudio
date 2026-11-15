package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.example.PhysicsAssetExample;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.minebox3d.mc.sync.SyncedBodies;
import com.lowdragmc.minebox3d.physics.Body;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * <b>The physics example's barrel, in the world</b> (doc 56 §21.7): spawned three blocks ahead it falls onto the ground,
 * its entity and its drawn barrel following MineBox3D's copy of the server's body; walked into, it is pushed along.
 */
@LDLRegisterClient(
        name = "es_rigid_crate",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class RigidCrateScenario implements UIScenario {

    private static final String CRATE = "es.rigid_crate.prefab";
    private static final String GROUND = "es.rigid_crate.ground";
    private static final String BEFORE = "es.rigid_crate.before";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "physics", "rigid_body")
                .guiScale(2)
                .scenarioTimeoutMs(180_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        // before the player is taken home: a barrel left behind in an unloaded chunk is a later scenario's subject
        s.teardownServer("discard the barrel", EsUiTest::discardAllSubjects);
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        s.step(
                "the example's barrel",
                ctx -> ctx.log("built " + ctx.put(CRATE, PhysicsAssetExample.installCrate("ExampleCrate"))));
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.CREATIVE)
                .server("out to open ground, looking ahead and a little down", sc -> {
                    var player = sc.player();
                    double x = player.getX() + 220, z = player.getZ() + 180;
                    int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
                    sc.level().getChunk(bx >> 4, bz >> 4);
                    int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
                    sc.put(GROUND, (double) y);
                    player.connection.teleport(x, y, z, 0f, 20f);
                    player.setDeltaMovement(0, 0, 0);
                })
                .server("the barrel, three blocks ahead and two up", sc -> {
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(
                                    sc.player()
                                            .createCommandSourceStack()
                                            .withPermission(4)
                                            .withSuppressedOutput(),
                                    "es spawn " + sc.get(CRATE));
                    for (var entity : sc.level()
                            .getEntities(
                                    sc.player(), sc.player().getBoundingBox().inflate(6))) {
                        if (entity instanceof StudioEntity studio) {
                            studio.setPos(studio.getX(), studio.getY() + 2, studio.getZ());
                        }
                    }
                });
        s.timeoutMs(20_000)
                .waitUntil("on this client: a barrel drawn, following MineBox3D's copy of the server's body", ctx -> {
                    RigidBodyComponent body = body(ctx);
                    Body copy = body == null ? null : body.currentBody();
                    return copy != null && SyncedBodies.isReplica(copy) && barrel(ctx) != null;
                });
        s.timeoutMs(10_000).settleMs(500).waitUntil("it fell onto the ground and lies still", ctx -> {
            StudioEntity crate = EsUiTest.nearestStudioEntity(ctx);
            Body copy = body(ctx).currentBody();
            double ground = ctx.<Double>get(GROUND);
            return Math.abs(crate.getY() - ground) < 0.1
                    && copy.linearVelocity(new Vector3f()).length() < 0.05;
        });
        s.check("its root object is where its entity is: drawn where the body is", ctx -> {
            StudioEntity crate = EsUiTest.nearestStudioEntity(ctx);
            Vector3d at = body(ctx).currentBody().position(new Vector3d());
            float off = body(ctx)
                    .owner()
                    .transform()
                    .levelPosition()
                    .distance((float) crate.getX(), (float) crate.getY(), (float) crate.getZ());
            ctx.log("the barrel's entity at " + crate.position() + ", the copy at " + at + ", its object " + off
                    + " off");
            return crate.position().distanceToSqr(at.x, at.y, at.z) < 1e-4 && off < 0.02;
        });
        s.screenshot("rigid_crate_00_landed");

        s.group("walked into, it is pushed along", g -> {
            g.step("where it is", ctx -> {
                ctx.put(BEFORE, EsUiTest.nearestStudioEntity(ctx).position());
                ctx.log("the player at " + ctx.mc().player.position() + ", flying "
                        + ctx.mc().player.getAbilities().flying + ", the barrel at "
                        + EsUiTest.nearestStudioEntity(ctx).position());
            });
            g.step("walk forward, and keep walking", ctx -> HeldKeys.hold(ctx.mc().player, 1f, 0f, false));
            // ⚠️ held through the wait: a fixed time walked was reached, at a headless run's pace, only as the player
            // came
            // up to the barrel
            g.timeoutMs(15_000).waitUntil("the barrel pushed half a block on ahead of the player", ctx -> {
                Vec3 before = ctx.get(BEFORE);
                double moved = EsUiTest.nearestStudioEntity(ctx)
                        .position()
                        .subtract(before)
                        .horizontalDistance();
                return moved > 0.5;
            });
            g.step("stop", ctx -> {
                ctx.log("the player at " + ctx.mc().player.position() + ", the barrel at "
                        + EsUiTest.nearestStudioEntity(ctx).position());
                HeldKeys.release(ctx.mc().player);
            });
            g.check(
                    "pushed ahead of the player, not passed through",
                    ctx -> EsUiTest.nearestStudioEntity(ctx).getZ()
                                    - ctx.mc().player.getZ()
                            > 0.7);
            g.screenshot("rigid_crate_01_pushed");
        });
        s.teardown("release the keys, take the barrel away", ctx -> {
            if (ctx.mc().player != null) {
                HeldKeys.release(ctx.mc().player);
            }
        });
    }

    @Nullable
    private static RigidBodyComponent body(TestContext ctx) {
        StudioEntity crate = EsUiTest.nearestStudioEntity(ctx);
        ESEntityRuntime runtime = crate == null ? null : ESEntityRuntime.of(crate);
        if (runtime == null) {
            return null;
        }
        for (PrefabInstance tree : runtime.all()) {
            RigidBodyComponent found = tree.root().getComponent(RigidBodyComponent.class);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    @Nullable
    private static BlockRendererComponent barrel(TestContext ctx) {
        RigidBodyComponent body = body(ctx);
        return body == null ? null : body.owner().getComponentInChildren(BlockRendererComponent.class);
    }
}
