package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.far.FarCopies;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.audio.SoundPlayback;
import com.lowdragmc.entitystudio.runtime.audio.SoundPlaybacks;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.minebox3d.physics.Body;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * <b>What stands for a body seen from afar, in what else happens to a client</b> (doc 99 §2.3): in a frozen level, the
 * prefabs read again and the resources read again, it is drawn every frame, once; the player born again, something
 * stands for it anew. One the physics laid on its side lies so, with no physics here; one is heard no further off than
 * its sound carries.
 */
@LDLRegisterClient(
        name = "es_far_stand_in",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class FarStandInScenario implements UIScenario {

    private static final ResourceLocation TOWER = FarVisibilityScenario.TOWER;
    private static final ResourceLocation CRATE = ResourceLocation.fromNamespaceAndPath("estest", "far_laid_crate");

    private static final String RELOAD = "es.far_stand_in.reload";
    private static final String STOOD = "es.far_stand_in.stood";

    private static final Quaternionf LAID = new Quaternionf().rotationXYZ(1.2f, 0.3f, -0.7f);
    private static final String SOUND = "minecraft:entity.pig.ambient";

    static {
        Prefabs.register(CRATE, () -> {
            ESObject root = FarVisibilityScenario.seen("crate");
            ColliderComponent box = new ColliderComponent();
            box.shape().kind = EsShape.Kind.BOX;
            box.shape().halfExtents.set(3f, 3f, 3f);
            box.setProfile(CollisionProfiles.PHYSICS_ACTOR);
            root.addComponent(box);
            RigidBodyComponent body = new RigidBodyComponent();
            body.setEnableGravity(false);
            root.addComponent(body);
            root.addChild(FarVisibilityScenario.block(Blocks.DIAMOND_BLOCK, 6));
            return root;
        });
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
        s.teardownServer(
                "the level goes on", sc -> sc.server().tickRateManager().setFrozen(false));
        FarVisibilityScenario.begin(s);
        s.server("the tower, and a crate over it", sc -> {
            Vec3 at = FarVisibilityScenario.towerAt(FarVisibilityScenario.eye(sc));
            sc.put(TOWER.toString(), FarVisibilityScenario.put(sc, TOWER, at));
            sc.put(CRATE.toString(), FarVisibilityScenario.put(sc, CRATE, at.add(0, 30, 0)));
        });
        s.step("look there", ctx -> FarVisibilityScenario.aim(ctx, towerAt(ctx).add(0, 16, 0)));
        s.timeoutMs(10_000)
                .waitUntil("something stands for each", ctx -> trees(ctx, TOWER) != null && trees(ctx, CRATE) != null);

        s.timeoutMs(5_000).waitUntilServer("the crate has a body", sc -> physics(server(sc, CRATE)) != null);
        s.server("laid on its side", sc -> {
            Entity crate = server(sc, CRATE);
            physics(crate).setTransform(crate.getX(), crate.getY(), crate.getZ(), LAID, false);
            physics(crate).setAngularVelocity(0, 0, 0);
        });
        s.timeoutMs(5_000).waitUntil("⭐ it lies so here", ctx -> isLaid(ctx));
        s.check("⭐ and the physics here has nothing of it", ctx -> physics(FarCopies.of(id(ctx, CRATE))) == null);
        FarVisibilityScenario.seenEachFrame(s, CRATE, "a crate on its side");
        s.screenshot("far_stand_in_laid");

        s.check("⭐ a sound of it that carries sixteen blocks is not played at 250", ctx -> !isHeard(ctx, 1f));
        s.check("⭐ one that carries as far is", ctx -> isHeard(ctx, 20f));

        s.server("the level frozen", sc -> sc.server().tickRateManager().setFrozen(true));
        s.settleMs(500).step("what stands here built again", ctx -> ESLevelRuntime.reloadPrefabs(ctx.mc().level));
        s.settleMs(500).check("⭐ still on its side", ctx -> isLaid(ctx));
        s.server("the prefabs read again", sc -> {
            var source = sc.server().createCommandSourceStack();
            sc.server().getCommands().performPrefixedCommand(source, "es reload");
        });
        s.settleMs(500);
        FarVisibilityScenario.seenEachFrame(s, TOWER, "frozen, its prefab read again");
        FarVisibilityScenario.seenEachFrame(s, CRATE, "and the crate");
        s.server("moved four blocks up", sc -> server(sc, TOWER)
                .setPos(server(sc, TOWER).position().add(0, 4, 0)));
        s.timeoutMs(3_000)
                .waitUntil(
                        "⭐ and there", ctx -> FarCopies.of(id(ctx, TOWER)).getY() == FarVisibilityScenario.HEIGHT + 4);
        s.step("watch each frame", ctx -> FarWatch.start(id(ctx, TOWER)));
        FarVisibilityScenario.stand(s, "up to it, the level frozen", FarVisibilityScenario.AWAY - 30);
        s.timeoutMs(20_000)
                .waitUntil(
                        "⭐ the tower itself is here, and nothing stands for it any more",
                        ctx -> FarWatch.itself(id(ctx, TOWER)) != null && FarCopies.of(id(ctx, TOWER)) == null);
        s.waitUntil("sixty frames on", ctx -> FarWatch.frames() > 60);
        s.check("⭐ every frame drew it, once", FarWatch::onceInEach);
        FarVisibilityScenario.stand(s, "back up there", 0);
        s.timeoutMs(10_000)
                .waitUntil(
                        "something stands for each again",
                        ctx -> trees(ctx, TOWER) != null && trees(ctx, CRATE) != null);
        s.server("it goes on", sc -> sc.server().tickRateManager().setFrozen(false));

        s.step("the resources read again", ctx -> ctx.put(RELOAD, ctx.mc().reloadResourcePacks()))
                .timeoutMs(120_000)
                .waitUntil(
                        "read",
                        ctx -> ctx.<CompletableFuture<?>>get(RELOAD).isDone()
                                && ctx.mc().getOverlay() == null);
        s.settleMs(500);
        FarVisibilityScenario.seenEachFrame(s, TOWER, "the resources read again");

        s.step("what stands for it", ctx -> ctx.put(STOOD, FarCopies.of(id(ctx, TOWER))));
        s.server("the player dies", sc -> sc.player().kill());
        s.timeoutMs(5_000).waitUntil("dead here", ctx -> ctx.mc().player.isDeadOrDying());
        s.step("born again", ctx -> {
            ctx.mc().player.respawn();
            ctx.mc().setScreen(null);
        });
        s.timeoutMs(10_000)
                .waitUntil(
                        "alive",
                        ctx -> ctx.mc().player != null && !ctx.mc().player.isDeadOrDying());
        FarVisibilityScenario.stand(s, "back up there", 0);
        s.timeoutMs(10_000).waitUntil("⭐ something stands for it anew", ctx -> {
            Entity now = FarCopies.of(id(ctx, TOWER));
            return trees(ctx, TOWER) != null && now != ctx.<Entity>get(STOOD);
        });
        s.step("look there", ctx -> FarVisibilityScenario.aim(ctx, towerAt(ctx).add(0, 16, 0)));
        FarVisibilityScenario.seenEachFrame(s, TOWER, "born again");
    }

    private static boolean isLaid(TestContext ctx) {
        ESEntityRuntime trees = trees(ctx, CRATE);
        if (trees == null) {
            return false;
        }
        RigidBodyComponent crate = trees.findAllCached(RigidBodyComponent.class).getFirst();
        PrefabInstance tree = trees.all().getFirst();
        Vec3 origin = tree.levelOrigin(1f);
        Quaternionf now = tree.hostToWorld(new Matrix4f(), 1f, origin.x, origin.y, origin.z)
                .mul(crate.owner().transform().localToWorld())
                .getUnnormalizedRotation(new Quaternionf());
        ctx.log("turned " + now + ", laid " + LAID);
        return Math.abs(now.dot(LAID)) > 0.9999f;
    }

    /** Whether a sound of the tower's plays. By the master slider: a category of its own may be turned down. */
    private static boolean isHeard(TestContext ctx, float volume) {
        ESObject tower = trees(ctx, TOWER).all().getFirst().root();
        SoundPlayback.SoundHandle playing =
                SoundPlaybacks.current().play(tower, SOUND, SoundSource.MASTER, volume, 1f, "", null, true, false);
        if (playing != null) {
            playing.stop(0f, 0f);
        }
        return playing != null;
    }

    @Nullable
    private static Body physics(Entity body) {
        ESEntityRuntime trees = FarWatch.trees(body);
        return trees == null
                ? null
                : trees.findAllCached(RigidBodyComponent.class).getFirst().currentBody();
    }

    private static Entity server(ServerContext sc, ResourceLocation prefab) {
        return FarVisibilityScenario.body(sc, prefab);
    }

    @Nullable
    private static ESEntityRuntime trees(TestContext ctx, ResourceLocation prefab) {
        return FarWatch.trees(FarCopies.of(id(ctx, prefab)));
    }

    private static UUID id(TestContext ctx, ResourceLocation prefab) {
        return FarVisibilityScenario.id(ctx, prefab);
    }

    private static Vec3 towerAt(TestContext ctx) {
        return FarVisibilityScenario.towerAt(FarVisibilityScenario.eye(ctx));
    }
}
