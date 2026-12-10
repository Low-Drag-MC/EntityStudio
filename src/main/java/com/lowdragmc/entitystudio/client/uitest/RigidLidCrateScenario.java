package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.client.debug.builtin.PhysicsConstraintDebugger;
import com.lowdragmc.entitystudio.client.debug.builtin.RigidBodyDebugger;
import com.lowdragmc.entitystudio.client.render.OutlineView;
import com.lowdragmc.entitystudio.client.render.PhysicsBodyOutlines;
import com.lowdragmc.entitystudio.core.collision.CollisionEnabled;
import com.lowdragmc.entitystudio.gui.editor.example.PhysicsAssetExample;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsConstraintComponent;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.*;
import com.lowdragmc.minebox3d.mc.sync.SyncedBodies;
import com.lowdragmc.minebox3d.physics.Body;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * <b>The physics example's barrel with a lid</b> (doc 56 §21.7 #8, 6b-2): on this client its hinge joins MineBox3D's copy of
 * the server's barrel to this client's own lid; F3+B draws both bodies; the debugger says what each is; knocked over on
 * the server, the barrel tips on this client and its lid stays on its hinge here.
 */
@LDLRegisterClient(
        name = "es_rigid_lid_crate",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class RigidLidCrateScenario implements UIScenario {

    private static final String CRATE = "es.rigid_lid_crate.prefab";
    private static final String BASELINE = "es.rigid_lid_crate.baseline";
    private static final String HEARD = "es.rigid_lid_crate.heard";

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
                "the example's barrel with a lid",
                ctx -> ctx.log("built " + ctx.put(CRATE, PhysicsAssetExample.installLidCrate("ExampleLidCrate"))));
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.CREATIVE)
                .server("out to open ground, looking ahead and down", sc -> {
                    var player = sc.player();
                    double x = player.getX() + 260, z = player.getZ() + 140;
                    int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
                    sc.level().getChunk(bx >> 4, bz >> 4);
                    int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
                    player.connection.teleport(x, y, z, 0f, 30f);
                    player.setDeltaMovement(0, 0, 0);
                })
                // as one sent with its chunk before the server first ticks it: the copy of its body comes some
                // ticks after this client has the tree — here held back until switched on below
                .server("the barrel, three blocks ahead, its body not made on the server yet", sc -> {
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(
                                    sc.player()
                                            .createCommandSourceStack()
                                            .withPermission(4)
                                            .withSuppressedOutput(),
                                    "es spawn " + sc.get(CRATE));
                    int switched = 0;
                    for (Entity entity : sc.level()
                            .getEntities(
                                    sc.player(), sc.player().getBoundingBox().inflate(8))) {
                        if (entity instanceof StudioEntity && entity.tickCount == 0) {
                            ESLevelRuntime.buildNow(entity);
                            RigidBodyComponent barrel = root(entity);
                            if (barrel != null) {
                                shell(barrel).setCollisionEnabled(CollisionEnabled.QUERY_ONLY);
                                switched++;
                            }
                        }
                    }
                    sc.check("the new barrel's physics switched off", switched == 1, 1, switched);
                });
        s.timeoutMs(10_000)
                .settleMs(1000)
                .waitUntil("here, the barrel's tree and no copy of its body: the lid waits for it", ctx -> {
                    RigidBodyComponent barrel = body(ctx, null);
                    RigidBodyComponent lid = body(ctx, "Lid");
                    return barrel != null && barrel.currentBody() == null && lid != null && lid.currentBody() == null;
                });
        s.check("a second on, still no body of its own, and its lid where it was placed", ctx -> {
            RigidBodyComponent barrel = body(ctx, null);
            RigidBodyComponent lid = body(ctx, "Lid");
            float off = lidOff(ctx);
            ctx.log("the lid's back edge is " + off + " from the barrel's");
            return barrel.currentBody() == null && lid.currentBody() == null && off < 0.01f;
        });
        s.server("the barrel's physics on, on the server", sc -> {
            for (Entity entity : sc.level()
                    .getEntities(sc.player(), sc.player().getBoundingBox().inflate(8))) {
                RigidBodyComponent barrel = entity instanceof StudioEntity ? root(entity) : null;
                if (barrel != null) {
                    shell(barrel).setCollisionEnabled(CollisionEnabled.QUERY_AND_PHYSICS);
                }
            }
        });
        s.timeoutMs(20_000)
                .waitUntil("on this client the hinge joins MineBox3D's copy of the barrel to its own lid", ctx -> {
                    RigidBodyComponent barrel = body(ctx, null);
                    RigidBodyComponent lid = body(ctx, "Lid");
                    PhysicsConstraintComponent hinge = hinge(ctx);
                    Body copy = barrel == null ? null : barrel.currentBody();
                    Body own = lid == null ? null : lid.currentBody();
                    return copy != null
                            && SyncedBodies.isReplica(copy)
                            && own != null
                            && !SyncedBodies.isReplica(own)
                            && hinge != null
                            && hinge.joint() != null;
                });
        // ⚠️ 0.08 as the tipped check below: at rest the joint holds them 0.007 apart, but the lid is drawn where its
        // own body is and the hinge where the barrel's tree is — measured 0.043 apart, and at 0.05 one run in ten
        // timed out
        s.timeoutMs(10_000)
                .settleMs(1000)
                .waitUntil(
                        "it lies still, its lid shut on it",
                        ctx -> lidOff(ctx) < 0.08f
                                && root(ctx).hostEntity().getDeltaMovement().lengthSqr() < 1e-4);
        s.screenshot("rigid_lid_crate_00_landed");

        s.group("F3+B draws both bodies, the debugger says what they are", g -> {
            g.step("hitboxes hidden", ctx -> {
                ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(false);
                OutlineView.set(OutlineView.PHYSICS);
            });
            g.settleMs(400).step("their colours with nothing drawn", ctx -> ctx.put(BASELINE, bodyPixels()));
            g.step(
                    "hitboxes shown, physics only",
                    ctx -> ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(true));
            g.timeoutMs(5_000).waitUntil("the bodies are drawn", ctx -> {
                ctx.log(bodyPixels() + " against " + ctx.get(BASELINE));
                return bodyPixels() > ctx.<Integer>get(BASELINE) + 40;
            });
            g.screenshot("rigid_lid_crate_01_bodies");
            g.check("the barrel's section: MineBox3D's copy, simulating on the server", ctx -> {
                String text = text(lines -> RigidBodyDebugger.INSTANCE.describe(
                        DebugContext.<RigidBodyComponent>of(body(ctx, null)), lines));
                ctx.log(text);
                return text.contains("MineBox3D's copy")
                        && text.contains("simulating on the server")
                        && text.contains("the entity goes where it goes");
            });
            g.check("the lid's: this client's own; the hinge's: holding", ctx -> {
                String lid = text(lines -> RigidBodyDebugger.INSTANCE.describe(
                        DebugContext.<RigidBodyComponent>of(body(ctx, "Lid")), lines));
                String hinge = text(lines -> PhysicsConstraintDebugger.INSTANCE.describe(
                        DebugContext.<PhysicsConstraintComponent>of(hinge(ctx)), lines));
                ctx.log(lid + hinge);
                return lid.contains("this side's own") && hinge.contains("holding");
            });
            g.step("hitboxes hidden, the view back", ctx -> {
                ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(false);
                OutlineView.set(OutlineView.ALL);
            });
        });

        s.group("knocked over on the server, it tips here and its lid stays on its hinge", g -> {
            g.server("tip the barrel over", sc -> {
                for (Entity entity : sc.level()
                        .getEntities(sc.player(), sc.player().getBoundingBox().inflate(8))) {
                    RigidBodyComponent barrel = entity instanceof StudioEntity ? root(entity) : null;
                    if (barrel != null) {
                        // hard enough for Minecraft's gravity, some three times the Earth's
                        barrel.setPhysicsAngularVelocityInDegrees(new Vector3f(0, 0, 900), false);
                        barrel.addImpulse(new Vector3f(0, 4, 0), true);
                    }
                }
            });
            g.timeoutMs(10_000)
                    .waitUntil(
                            "tipped on this client", ctx -> up(body(ctx, null).owner()).y < 0.5f);
            g.settleMs(1500).check("its lid on its hinge here", ctx -> {
                float off = lidOff(ctx);
                ctx.log("the lid's back edge is " + off + " from the barrel's");
                return off < 0.08f;
            });
            g.screenshot("rigid_lid_crate_02_tipped");
        });
        // so is where the joint stays bent: a client's own lid never feels the server's pushes
        s.group("bent on the server, its targets taken here", g -> {
            g.step("listen for it here", ctx -> {
                PhysicsConstraintComponent hinge = hinge(ctx);
                ctx.require("the hinge here", hinge != null);
                List<PhysicsConstraintComponent.PlasticDeformation> heard = new ArrayList<>();
                PhysicsConstraintComponent.ON_PLASTIC_DEFORMATION.listen(hinge, heard::add);
                ctx.put(HEARD, heard);
            });
            g.server(
                    "a drive on the hinge, plasticity, and the lid flung round",
                    sc -> forHinge(sc, (hinge, lid) -> {
                        hinge.profile().slerpDrive.positionDrive = true;
                        hinge.profile().slerpDrive.velocityDrive = true;
                        hinge.setAngularPlasticity(true, 10);
                        Vector3f axis = lid.owner()
                                .levelMatrix(new Matrix4f(), 1f)
                                .transformDirection(new Vector3f(1, 0, 0))
                                .normalize();
                        lid.setPhysicsAngularVelocityInDegrees(axis.mul(1800), false);
                    }));
            g.timeoutMs(5_000).waitUntil("here, the hinge's target moved and it was heard", ctx -> {
                PhysicsConstraintComponent hinge = hinge(ctx);
                List<?> heard = ctx.get(HEARD);
                return hinge != null && Math.abs(hinge.profile().orientationTarget.w) < 0.999f && !heard.isEmpty();
            });
        });
        // the server says when it broke: a client's joint never breaks by itself (doc 56 §21.11.1 M2)
        s.group("broken on the server, broken here too", g -> {
            g.step("listen for a break here", ctx -> {
                PhysicsConstraintComponent hinge = hinge(ctx);
                ctx.require("the hinge here", hinge != null);
                List<PhysicsConstraintComponent.ConstraintBroken> heard = new ArrayList<>();
                PhysicsConstraintComponent.ON_CONSTRAINT_BROKEN.listen(hinge, heard::add);
                ctx.put(HEARD, heard);
            });
            g.server("break the hinge", sc -> {
                for (Entity entity : sc.level()
                        .getEntities(sc.player(), sc.player().getBoundingBox().inflate(8))) {
                    ESEntityRuntime runtime = entity instanceof StudioEntity ? ESEntityRuntime.of(entity) : null;
                    if (runtime == null) {
                        continue;
                    }
                    for (PrefabInstance tree : runtime.all()) {
                        tree.root().findAllByName("Hinge").forEach(hinge -> {
                            PhysicsConstraintComponent constraint =
                                    hinge.getComponent(PhysicsConstraintComponent.class);
                            if (constraint != null) {
                                constraint.breakConstraint();
                            }
                        });
                    }
                }
            });
            // ⚠️ settleMs is the wait after its step: half a second here, then the check
            g.timeoutMs(5_000).settleMs(500).waitUntil("broken on this client, its joint gone", ctx -> {
                PhysicsConstraintComponent hinge = hinge(ctx);
                return hinge != null && hinge.isBroken() && hinge.joint() == null;
            });
            g.check("and not made again", ctx -> {
                PhysicsConstraintComponent hinge = hinge(ctx);
                return hinge != null && hinge.isBroken() && hinge.joint() == null;
            });
            // Break Constraint is no Constraint Broken (Unreal's), here as there
            g.check("let go by a script: no Constraint Broken here", ctx -> ((List<?>) ctx.get(HEARD)).isEmpty());
        });
        // joined again where they are then, as the server's frames are worked out again: here too
        s.group("joined again on the server, joined here too", g -> {
            g.step("here, the lid a block off its hinge, weightless", ctx -> {
                RigidBodyComponent lid = body(ctx, "Lid");
                ctx.require("the lid's body here", lid != null && lid.currentBody() != null);
                lid.setEnableGravity(false);
                var body = lid.currentBody();
                Vector3d at = body.position(new Vector3d());
                body.setTransform(at.x, at.y + 1, at.z, body.rotation(new Quaternionf()));
            });
            g.server(
                    "give the hinge its two again",
                    sc -> forHinge(
                            sc,
                            (hinge, lid) -> hinge.setComponents(
                                    lid, lid.owner().root().getComponent(RigidBodyComponent.class))));
            // ⚠️ settleMs is the wait after its step: a second held, then the check
            g.timeoutMs(5_000).settleMs(1000).waitUntil("whole here, its joint made again", ctx -> {
                PhysicsConstraintComponent hinge = hinge(ctx);
                return hinge != null && !hinge.isBroken() && hinge.joint() != null;
            });
            g.check(
                    "held where it was when joined, not pulled back onto where it first was",
                    ctx -> lidOff(ctx) > 0.5f);
        });
        s.teardown("hitboxes hidden", ctx -> {
            ctx.mc().getEntityRenderDispatcher().setRenderHitBoxes(false);
            OutlineView.set(OutlineView.ALL);
        });
    }

    /** The server's barrel with a lid near the player: its hinge and its lid's rigid body. */
    private static void forHinge(ServerContext sc, BiConsumer<PhysicsConstraintComponent, RigidBodyComponent> use) {
        for (Entity entity :
                sc.level().getEntities(sc.player(), sc.player().getBoundingBox().inflate(8))) {
            ESEntityRuntime runtime = entity instanceof StudioEntity ? ESEntityRuntime.of(entity) : null;
            if (runtime == null) {
                continue;
            }
            for (PrefabInstance tree : runtime.all()) {
                ESObject hinge =
                        tree.root().findAllByName("Hinge").stream().findFirst().orElse(null);
                ESObject lid =
                        tree.root().findAllByName("Lid").stream().findFirst().orElse(null);
                if (hinge != null && lid != null) {
                    use.accept(
                            hinge.getComponent(PhysicsConstraintComponent.class),
                            lid.getComponent(RigidBodyComponent.class));
                }
            }
        }
    }

    private static int bodyPixels() {
        return EsUiTest.countPixelsOnScreen(PhysicsBodyOutlines.SIMULATING, 12)
                + EsUiTest.countPixelsOnScreen(PhysicsBodyOutlines.ASLEEP, 12);
    }

    private static String text(Consumer<List<DebugLine>> describe) {
        List<DebugLine> lines = new ArrayList<>();
        describe.accept(lines);
        StringBuilder text = new StringBuilder();
        lines.forEach(line -> text.append(line.text()).append('\n'));
        return text.toString();
    }

    /** How far the lid's back edge is from the barrel's hinge, here. */
    private static float lidOff(TestContext ctx) {
        RigidBodyComponent lid = body(ctx, "Lid");
        PhysicsConstraintComponent hinge = hinge(ctx);
        if (lid == null || hinge == null) {
            return Float.MAX_VALUE;
        }
        Vector3f edge = lid.owner()
                .levelMatrix(new Matrix4f(), 1f)
                .transformPosition(new Vector3f(0, -PhysicsAssetExample.LID_HALF, -0.5f));
        Vector3f at = hinge.owner().levelMatrix(new Matrix4f(), 1f).transformPosition(new Vector3f());
        return edge.distance(at);
    }

    private static Vector3f up(ESObject object) {
        return object.levelMatrix(new Matrix4f(), 1f)
                .transformDirection(new Vector3f(0, 1, 0))
                .normalize();
    }

    /**
     * The barrel with a lid's tree: the nearest one with a Hinge. ⚠️ Not the first StudioEntity — another scenario's barrel,
     * taken away on the server, can still be on this client when this one starts (es_rigid_crate run just before it); nor
     * the first with a Hinge — one an earlier run left out here comes back with its chunk.
     */
    @Nullable
    private static ESObject root(TestContext ctx) {
        var crates = new ArrayList<>(EsUiTest.studioEntities(ctx));
        crates.sort(Comparator.comparingDouble(crate -> crate.distanceToSqr(ctx.mc().player)));
        for (StudioEntity crate : crates) {
            ESEntityRuntime runtime = ESEntityRuntime.of(crate);
            if (runtime == null) {
                continue;
            }
            for (PrefabInstance tree : runtime.all()) {
                if (!tree.root().findAllByName("Hinge").isEmpty()) {
                    return tree.root();
                }
            }
        }
        return null;
    }

    @Nullable
    private static RigidBodyComponent root(Entity entity) {
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        if (runtime == null) {
            return null;
        }
        for (PrefabInstance tree : runtime.all()) {
            return tree.root().getComponent(RigidBodyComponent.class);
        }
        return null;
    }

    private static ColliderComponent shell(RigidBodyComponent barrel) {
        return barrel.owner().getComponent(ColliderComponent.class);
    }

    @Nullable
    private static RigidBodyComponent body(TestContext ctx, @Nullable String object) {
        ESObject root = root(ctx);
        if (root == null) {
            return null;
        }
        ESObject at = object == null
                ? root
                : root.findAllByName(object).stream().findFirst().orElse(null);
        return at == null ? null : at.getComponent(RigidBodyComponent.class);
    }

    @Nullable
    private static PhysicsConstraintComponent hinge(TestContext ctx) {
        ESObject root = root(ctx);
        ESObject hinge = root == null
                ? null
                : root.findAllByName("Hinge").stream().findFirst().orElse(null);
        return hinge == null ? null : hinge.getComponent(PhysicsConstraintComponent.class);
    }
}
