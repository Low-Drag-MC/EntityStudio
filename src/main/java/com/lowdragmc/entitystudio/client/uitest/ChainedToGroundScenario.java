package com.lowdragmc.entitystudio.client.uitest;

import static com.lowdragmc.entitystudio.client.uitest.StatusCuesScenario.apply;
import static com.lowdragmc.entitystudio.client.uitest.StatusCuesScenario.command;
import static com.lowdragmc.entitystudio.client.uitest.StatusCuesScenario.emitter;
import static com.lowdragmc.entitystudio.client.uitest.StatusCuesScenario.playing;
import static com.lowdragmc.entitystudio.client.uitest.StatusCuesScenario.stand;
import static com.lowdragmc.entitystudio.client.uitest.StatusCuesScenario.tiles;

import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.dev.MeshHill;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.photon.client.gameobject.particle.TileParticle;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3d;

/**
 * The chains of a rooted body are made fast to what it stands on: blocks, a box or a mesh a body cannot go through. They
 * go along with one that moves, and are shot anew when what they were in is gone.
 */
@LDLRegisterClient(
        name = "es_chained_to_ground",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ChainedToGroundScenario implements UIScenario {

    private static final String AT = "es.chained.at";
    private static final String HILL = "es.chained.hill";
    private static final String BOX = "es.chained.box";
    private static final String ON_HILL = "es.chained.on_hill";
    private static final String LONG_ON_HILL = "es.chained.long_on_hill";
    private static final String ON_BOX = "es.chained.on_box";
    private static final String ON_BLOCKS = "es.chained.on_blocks";
    private static final String DUG = "es.chained.dug";
    private static final String WERE = "es.chained.were";

    private static final double GOES = 1.5;
    private static final double BOX_UP = 0.5;
    private static final float GROWS = 1.3f;
    /** How far a chain's own end may be from the surface it is in. */
    private static final double OFF = 0.08;

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "gameplay", "cue", "fx", "collision")
                .scenarioTimeoutMs(90_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardownServer("all of it gone", sc -> {
            for (String each : List.of(ON_HILL, LONG_ON_HILL, ON_BOX, ON_BLOCKS, HILL, BOX)) {
                if (sc.get(each) instanceof Integer id && sc.level().getEntity(id) instanceof Entity entity) {
                    entity.discard();
                }
            }
            if (sc.get(DUG) instanceof BlockPos dug) {
                sc.level().setBlockAndUpdate(dug, Blocks.GRASS_BLOCK.defaultBlockState());
            }
        });
        s.teardownServer("no effect left on", sc -> command(sc, "es looks off"));
        s.teardown("the prefab gone", ctx -> EsFixtures.deletePrefabNamed(ctx, "ChainedBox"));
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.untilEntitiesTick(s, 12);
        s.step("a hill of a mesh, and a box", ctx -> {
            MeshHill.register();
            ctx.put(HILL + "_id", MeshHill.PREFAB);

            ESObject box = new ESObject("ChainedBox");
            ColliderComponent cube = new ColliderComponent();
            cube.shape().kind = EsShape.Kind.BOX;
            cube.shape().halfExtents.set(2f, 0.5f, 2f);
            cube.setProfile(CollisionProfiles.BLOCK_ALL);
            box.addComponent(cube);
            ctx.put(BOX + "_id", EsFixtures.writePrefab("ChainedBox", box));
        });
        s.server("a body on each, one on the grass", sc -> {
            var player = sc.player();
            Vec3 at = player.position();
            sc.put(AT, at);
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            player.connection.teleport(at.x, at.y + 2.5, at.z + 3, 180f, 22f);
            put(sc, HILL, at.add(0, 0.6, -9));
            // no higher than a chain reaches down once it is gone
            put(sc, BOX, at.add(5, BOX_UP, -2));
            sc.put(ON_HILL, stand(sc, EntityType.VILLAGER, onHill(at, -2, 2), 20));
            sc.put(LONG_ON_HILL, stand(sc, EntityType.HORSE, onHill(at, 1.5, 1.5), 70));
            sc.put(ON_BOX, stand(sc, EntityType.VILLAGER, at.add(5, BOX_UP + 0.5, -2), 20));
            sc.put(ON_BLOCKS, stand(sc, EntityType.VILLAGER, at.add(-4, 0, -1.5), 20));
            for (String each : List.of(ON_HILL, LONG_ON_HILL, ON_BOX, ON_BLOCKS)) {
                sc.level().getEntity(sc.<Integer>get(each)).setNoGravity(true);
            }
        });
        s.timeoutMs(20_000)
                .waitUntil("they are here", ctx -> List.of(ON_HILL, LONG_ON_HILL, ON_BOX, ON_BLOCKS, HILL, BOX).stream()
                        .allMatch(each -> entity(ctx, each) != null));
        s.settleMs(1_000);
        s.server("rooted", sc -> List.of(ON_HILL, LONG_ON_HILL, ON_BOX, ON_BLOCKS)
                .forEach(each -> apply(sc.level().getEntity(sc.<Integer>get(each)), StandardEffects.ROOT)));
        s.timeoutMs(10_000).waitUntil("⭐ in the slope of the mesh", ctx -> isIn(ctx, ON_HILL, 4, on(ctx, HILL)));
        s.timeoutMs(5_000)
                .waitUntil("⭐ on both sides of a long one there", ctx -> isIn(ctx, LONG_ON_HILL, 4, on(ctx, HILL)));
        s.timeoutMs(5_000).waitUntil("⭐ in the top of the box", ctx -> isIn(ctx, ON_BOX, 4, on(ctx, BOX)));
        s.timeoutMs(5_000).waitUntil("⭐ in the grass", ctx -> isIn(ctx, ON_BLOCKS, 4, on(ctx, null)));
        s.waitMs(1_000);
        s.screenshot("chained");

        s.step("where they are", ctx -> ctx.put(WERE, stakes(ctx, ON_HILL)));
        for (int i = 1; i <= 10; i++) {
            double far = GOES * i / 10;
            s.server("the hill goes aside with those on it", sc -> {
                Vec3 at = sc.get(AT);
                move(sc, HILL, at.add(far, 0.6, -9));
                move(sc, ON_HILL, onHill(at, -2, 2).add(far, 0, 0));
                move(sc, LONG_ON_HILL, onHill(at, 1.5, 1.5).add(far, 0, 0));
            });
            s.waitMs(50);
        }
        s.timeoutMs(5_000).waitUntil("⭐ the stakes went with it, each as far", ctx -> {
            List<Vector3d> were = ctx.get(WERE);
            List<Vector3d> are = stakes(ctx, ON_HILL);
            boolean went = are.size() == were.size() && isIn(ctx, ON_HILL, 4, on(ctx, HILL));
            for (int i = 0; went && i < are.size(); i++) {
                went = were.get(i).distance(are.get(i).x - GOES, are.get(i).y, are.get(i).z) < 0.02;
            }
            ctx.log("from " + were + " to " + are);
            return went;
        });

        s.step("where those in the grass are", ctx -> ctx.put(WERE, stakes(ctx, ON_BLOCKS)));
        s.server("the block one is in dug out", sc -> {
            Vector3d stake = sc.<List<Vector3d>>get(WERE).getFirst();
            BlockPos under = BlockPos.containing(stake.x, stake.y - 0.5, stake.z);
            sc.put(DUG, under);
            sc.level().setBlockAndUpdate(under, Blocks.AIR.defaultBlockState());
        });
        s.timeoutMs(5_000).waitUntil("⭐ none hangs where it was", ctx -> {
            BlockPos dug = ctx.get(DUG);
            List<Vector3d> are = stakes(ctx, ON_BLOCKS);
            ctx.log("dug " + dug + ", in " + are);
            double grass = ctx.<Vec3>get(AT).y;
            return are.size() == 4
                    && are.stream()
                                    .filter(each -> Math.abs(each.y - grass) < OFF)
                                    .count()
                            == 3
                    && are.stream()
                            .filter(each -> each.x > dug.getX() && each.x < dug.getX() + 1)
                            .filter(each -> each.z > dug.getZ() && each.z < dug.getZ() + 1)
                            .allMatch(each -> Math.abs(each.y - dug.getY()) < OFF);
        });

        s.step("where those in the box are", ctx -> ctx.put(WERE, stakes(ctx, ON_BOX)));
        s.step("the box grows", ctx -> ESEntityRuntime.bodyTree(entity(ctx, BOX))
                .root()
                .transform()
                .localScale(GROWS, GROWS, GROWS));
        s.timeoutMs(5_000).waitUntil("⭐ the same stakes are in it as it is now", ctx -> {
            List<Vector3d> were = ctx.get(WERE);
            List<Vector3d> are = stakes(ctx, ON_BOX);
            Vec3 at = entity(ctx, BOX).position();
            Vector3d middle = new Vector3d(at.x, at.y, at.z);
            boolean grown = were.size() == 4 && are.size() == 4;
            for (int i = 0; grown && i < 4; i++) {
                Vector3d off = were.get(i).sub(middle, new Vector3d()).mul(GROWS);
                grown = off.add(middle).distance(are.get(i)) < 0.03;
            }
            ctx.log("from " + were + " to " + are);
            return grown;
        });

        s.server(
                "the box gone", sc -> sc.level().getEntity(sc.<Integer>get(BOX)).discard());
        s.timeoutMs(5_000).waitUntil("⭐ in the grass under where it was", ctx -> isIn(ctx, ON_BOX, 4, on(ctx, null)));
        s.check(
                "⭐ still chained",
                ctx -> playing(entity(ctx, ON_BOX), EsGameplayTags.CUE_ROOTED).size() == 1
                        && tiles(emitter(entity(ctx, ON_BOX), EsGameplayTags.CUE_ROOTED, "Links"))
                                        .size()
                                >= 20);
        s.screenshot("chained_anew");

        s.server("off by the command", sc -> {
            for (String each : List.of(HILL, ON_HILL, LONG_ON_HILL)) {
                sc.level().getEntity(sc.<Integer>get(each)).discard();
            }
            command(sc, "es looks off");
        });
        s.timeoutMs(5_000).waitUntil("⭐ none is chained", ctx -> List.of(ON_BOX, ON_BLOCKS).stream()
                .allMatch(each ->
                        playing(entity(ctx, each), EsGameplayTags.CUE_ROOTED).isEmpty()));
        s.server("a hill of the command's, and all near rooted by it", sc -> {
            command(sc, "es looks hill");
            for (Entity entity : sc.level().getAllEntities()) {
                if (entity.getTags().contains(MeshHill.TAG)) {
                    sc.put(
                            entity.getType() == EntityType.VILLAGER
                                    ? ON_HILL
                                    : entity.getType() == EntityType.HORSE ? LONG_ON_HILL : HILL,
                            entity.getId());
                }
            }
            command(sc, "es looks root");
        });
        s.timeoutMs(10_000)
                .waitUntil(
                        "⭐ both on it are, to it, and one that was there",
                        ctx -> List.of(HILL, ON_HILL, LONG_ON_HILL).stream().allMatch(each -> entity(ctx, each) != null)
                                && isIn(ctx, ON_HILL, 4, on(ctx, HILL))
                                && isIn(ctx, LONG_ON_HILL, 4, on(ctx, HILL))
                                && stakes(ctx, ON_BOX).size() == 4);
        s.waitMs(500);
        s.screenshot("chained_by_command");
        s.server("off again", sc -> command(sc, "es looks off"));
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ nothing of it left",
                        ctx -> List.of(HILL, ON_HILL, LONG_ON_HILL).stream().allMatch(each -> entity(ctx, each) == null)
                                && playing(entity(ctx, ON_BOX), EsGameplayTags.CUE_ROOTED)
                                        .isEmpty());
    }

    private interface Surface {
        double heightAt(double x, double z);
    }

    /** The top of that body, or of the grass. */
    private static Surface on(TestContext ctx, String body) {
        Vec3 at = body == null ? ctx.get(AT) : entity(ctx, body).position();
        return body == null
                ? (x, z) -> at.y
                : (x, z) -> at.y + (body.equals(HILL) ? MeshHill.height(x - at.x, z - at.z) : 0.5);
    }

    private static boolean isIn(TestContext ctx, String body, int least, Surface surface) {
        List<Vector3d> stakes = stakes(ctx, body);
        double most = 0;
        for (Vector3d stake : stakes) {
            most = Math.max(most, Math.abs(stake.y - surface.heightAt(stake.x, stake.z)));
        }
        ctx.log(body + ": " + stakes.size() + " stakes, at most " + most + " off the surface");
        return stakes.size() >= least && most < OFF;
    }

    /** Those that hold it, and for a second those just let go. */
    private static List<Vector3d> stakes(TestContext ctx, String body) {
        List<Vector3d> stakes = new ArrayList<>();
        if (!playing(entity(ctx, body), EsGameplayTags.CUE_ROOTED).isEmpty()) {
            for (TileParticle stake : tiles(emitter(entity(ctx, body), EsGameplayTags.CUE_ROOTED, "Stakes"))) {
                stakes.add(stake.getWorldPosition(1f, new Vector3d()));
            }
        }
        return stakes;
    }

    private static Vec3 onHill(Vec3 at, double x, double z) {
        return at.add(x, 0.6 + MeshHill.height(x, z), -9 + z);
    }

    private static void put(ServerContext sc, String prefab, Vec3 at) {
        Entity body = StudioEntities.spawn(
                sc.level(), sc.get(prefab + "_id"), at, new Quaternionf(), StudioEntities.Options.DEFAULT, null);
        sc.put(prefab, body.getId());
    }

    private static void move(ServerContext sc, String body, Vec3 to) {
        sc.level().getEntity(sc.<Integer>get(body)).setPos(to);
    }

    private static Entity entity(TestContext ctx, String key) {
        return ctx.get(key) instanceof Integer id ? ctx.mc().level.getEntity(id) : null;
    }
}
