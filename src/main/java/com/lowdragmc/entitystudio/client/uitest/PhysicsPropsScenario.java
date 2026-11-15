package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.example.PhysicsAssetExample;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsConstraintComponent;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.test.mptest.EsMpFixtures;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.minebox3d.physics.Body;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * <b>The physics example's props, as a player tries them</b> (doc 56 §21.11.4): the lamp post walked into by an ES
 * character stands (her mover pushes no rigid body); knocked over, it stays leaning — its plasticity the server's, heard
 * here; and the turnstile turns on its motor.
 */
@LDLRegisterClient(
        name = "es_physics_props",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PhysicsPropsScenario implements UIScenario {

    private static final String POST = "es.physics_props.post";
    private static final String TURNSTILE = "es.physics_props.turnstile";
    private static final String LEANED = "es.physics_props.leaned";
    private static final String TURNED = "es.physics_props.turned";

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
        // before the player is taken home: a prop left behind in an unloaded chunk is a later scenario's subject
        s.teardownServer("discard the props, take the character off", sc -> {
            EsUiTest.discardAllSubjects(sc);
            command(sc, "es unmount @s " + EsMpFixtures.MOUNT);
        });
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        s.step("the example's props, and a character to walk as", ctx -> {
            ctx.put(POST, PhysicsAssetExample.installBentPost("ExampleLampPost"));
            ctx.put(TURNSTILE, PhysicsAssetExample.installTurnstile("ExampleTurnstile"));
            EsMpFixtures.install();
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.CREATIVE)
                .server("out to open ground, looking ahead", sc -> {
                    var player = sc.player();
                    double x = player.getX() + 260, z = player.getZ() - 190;
                    int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
                    sc.level().getChunk(bx >> 4, bz >> 4);
                    int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
                    player.connection.teleport(x, y, z, 0f, 10f);
                    player.setDeltaMovement(0, 0, 0);
                })
                .server(
                        "walk as an ES character",
                        sc -> command(
                                sc,
                                "es mount @s " + EsMpFixtures.MOUNT + " " + EsMpFixtures.STRAFE_LOCKED + " replace"))
                .server("the lamp post, three blocks ahead", sc -> spawn(sc, sc.get(POST)));
        s.timeoutMs(20_000).settleMs(500).waitUntil("on this client: the post standing on its joint", ctx -> {
            PhysicsConstraintComponent foot = joint(ctx, "Foot");
            return foot != null && foot.joint() != null && lean(ctx) < 3;
        });
        s.screenshot("physics_props_00_post");

        s.group("walked into as an ES character, it stands: she stops at it", g -> {
            // ⚠️ settleMs is the wait after its step: two seconds walked into it
            g.settleMs(2000)
                    .step("walk forward, and keep walking", ctx -> HeldKeys.hold(ctx.mc().player, 1f, 0f, false));
            g.step("stop", ctx -> HeldKeys.release(ctx.mc().player));
            g.check("it stands", ctx -> {
                ctx.log("leaning " + lean(ctx) + "° after being walked into");
                return lean(ctx) < 3;
            });
            g.check("she stopped at it, short of where it stands", ctx -> {
                StudioEntity post = EsUiTest.nearestStudioEntity(ctx);
                double apart = post == null
                        ? Double.NaN
                        : Math.hypot(
                                post.getX() - ctx.mc().player.getX(),
                                post.getZ() - ctx.mc().player.getZ());
                ctx.log("she is " + apart + " blocks from the post");
                // her half width and the pole's, and a little: stopped against it, not short of it
                return apart > 0.3 && apart < 0.6;
            });
        });

        s.group("knocked over (a blast, a blow), it stays leaning where it was left", g -> {
            g.server("put over forty degrees", sc -> {
                Body post = serverPost(sc);
                sc.check("the post's body on the server", post != null);
                Vector3d at = post.position(new Vector3d());
                post.setTransform(
                        at.x,
                        at.y,
                        at.z,
                        post.rotation(new Quaternionf())
                                .premul(new Quaternionf().rotationAxis((float) Math.toRadians(40), 1, 0, 0)));
                post.setLinearVelocity(0, 0, 0);
                post.setAngularVelocity(0, 0, 0);
            });
            // ⚠️ settleMs is the wait after its step: two seconds left to spring back, then the checks
            g.timeoutMs(15_000).settleMs(2000).waitUntil("on this client: leaned over", ctx -> lean(ctx) > 20);
            g.step("note the lean", ctx -> ctx.put(LEANED, lean(ctx)));
            g.check("it stays leaning where it was left, less what it springs back", ctx -> {
                ctx.log("leaning " + ctx.<Double>get(LEANED) + "° two seconds after it was put over");
                return ctx.<Double>get(LEANED) > 15;
            });
            g.check("the server's joint stayed bent, and this client was told", ctx -> {
                PhysicsConstraintComponent foot = joint(ctx, "Foot");
                return foot != null
                        && foot.plasticDeformations() > 0
                        && Math.abs(foot.profile().orientationTarget.w) < Math.cos(Math.toRadians(5));
            });
            g.screenshot("physics_props_01_bent");
        });

        s.group("the turnstile turns on its motor", g -> {
            g.server("the post away, the turnstile ahead", sc -> {
                discardAll(sc);
                spawn(sc, sc.get(TURNSTILE));
            });
            g.timeoutMs(20_000).settleMs(1000).waitUntil("on this client: its joint made", ctx -> {
                PhysicsConstraintComponent pivot = joint(ctx, "Pivot");
                RigidBodyComponent body = root(ctx);
                if (pivot == null || pivot.joint() == null || body == null || body.currentBody() == null) {
                    return false;
                }
                ctx.put(TURNED, body.currentBody().rotation(new Quaternionf()));
                return true;
            });
            g.check("a second on, turned some quarter turn about the upright", ctx -> {
                Quaternionf was = ctx.get(TURNED);
                Body body = root(ctx).currentBody();
                Quaternionf now = body.rotation(new Quaternionf());
                float turned = (float)
                        Math.toDegrees(was.difference(now, new Quaternionf()).angle());
                Vector3f up = now.transform(new Vector3f(0, 1, 0));
                ctx.log("turned " + turned + "° in a second, its up " + up);
                return turned > 60 && turned < 120 && up.y > 0.99f;
            });
            g.screenshot("physics_props_02_turnstile");
        });

        // ⚠️ a vanilla player's push is worked out on its own client against a replica, which is kinematic: pushed
        // where
        // the replica's own centre is — its origin, the post's foot, the joint — it never bent (MineBox3D massCenter)
        s.group("walked into as a vanilla player, it bends and stays bent", g -> {
            g.server("the character off, a post ahead on fresh ground", sc -> {
                discardAll(sc);
                command(sc, "es unmount @s " + EsMpFixtures.MOUNT);
                var player = sc.player();
                double x = player.getX() + 40, z = player.getZ();
                int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
                sc.level().getChunk(bx >> 4, bz >> 4);
                int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
                player.connection.teleport(x, y, z, 0f, 10f);
                player.setDeltaMovement(0, 0, 0);
                spawn(sc, sc.get(POST));
            });
            g.timeoutMs(20_000).settleMs(1000).waitUntil("on this client: the post standing on its joint", ctx -> {
                PhysicsConstraintComponent foot = joint(ctx, "Foot");
                return foot != null && foot.joint() != null && lean(ctx) < 3;
            });
            g.settleMs(2500).step("walk into it", ctx -> HeldKeys.hold(ctx.mc().player, 1f, 0f, false));
            g.settleMs(2000).step("stop", ctx -> HeldKeys.release(ctx.mc().player));
            g.check("it stays bent where it was pushed", ctx -> {
                ctx.log("leaning " + lean(ctx) + "° two seconds after a vanilla player walked into it");
                return lean(ctx) > 20;
            });
        });
        s.teardown("release the keys", ctx -> {
            if (ctx.mc().player != null) {
                HeldKeys.release(ctx.mc().player);
            }
        });
    }

    private static void spawn(ServerContext sc, String prefab) {
        command(sc, "es spawn " + prefab);
    }

    private static void command(ServerContext sc, String command) {
        sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(), command);
    }

    private static void discardAll(ServerContext sc) {
        for (var entity :
                sc.level().getEntities(sc.player(), sc.player().getBoundingBox().inflate(32))) {
            if (entity instanceof StudioEntity) {
                entity.discard();
            }
        }
    }

    /** The rigid body of the prop nearest the player on the server: the one that simulates. */
    @Nullable
    private static Body serverPost(ServerContext sc) {
        Body nearest = null;
        double best = Double.POSITIVE_INFINITY;
        for (var entity :
                sc.level().getEntities(sc.player(), sc.player().getBoundingBox().inflate(32))) {
            ESEntityRuntime runtime = entity instanceof StudioEntity studio ? ESEntityRuntime.of(studio) : null;
            if (runtime == null || entity.distanceToSqr(sc.player()) >= best) {
                continue;
            }
            for (PrefabInstance tree : runtime.all()) {
                RigidBodyComponent body = tree.root().getComponent(RigidBodyComponent.class);
                if (body != null && body.currentBody() != null) {
                    nearest = body.currentBody();
                    best = entity.distanceToSqr(sc.player());
                }
            }
        }
        return nearest;
    }

    @Nullable
    private static ESObject tree(TestContext ctx) {
        StudioEntity prop = EsUiTest.nearestStudioEntity(ctx);
        ESEntityRuntime runtime = prop == null ? null : ESEntityRuntime.of(prop);
        if (runtime == null) {
            return null;
        }
        for (PrefabInstance tree : runtime.all()) {
            return tree.root();
        }
        return null;
    }

    @Nullable
    private static RigidBodyComponent root(TestContext ctx) {
        ESObject root = tree(ctx);
        return root == null ? null : root.getComponent(RigidBodyComponent.class);
    }

    @Nullable
    private static PhysicsConstraintComponent joint(TestContext ctx, String object) {
        ESObject root = tree(ctx);
        ESObject found = root == null
                ? null
                : root.findAllByName(object).stream().findFirst().orElse(null);
        return found == null ? null : found.getComponent(PhysicsConstraintComponent.class);
    }

    /** How far the post leans from upright here, degrees; 90 with no body yet. */
    private static double lean(TestContext ctx) {
        RigidBodyComponent body = root(ctx);
        Body copy = body == null ? null : body.currentBody();
        if (copy == null) {
            return 90;
        }
        Vector3f up = copy.rotation(new Quaternionf()).transform(new Vector3f(0, 1, 0));
        return Math.toDegrees(Math.acos(Math.min(1f, up.y)));
    }
}
