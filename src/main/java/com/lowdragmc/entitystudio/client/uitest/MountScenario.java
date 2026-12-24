package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.render.RenderPath;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A vanilla pig wearing EntityStudio content.</b>
 *
 * <p>The milestone for the {@code IESEntity} layer, and the reason it is a pig: nothing in this mod
 * knows what a pig is. It is not one of our entity types, it has no prefab, it has no components,
 * and it should be able to carry ours regardless — with its own AI, collision and rendering
 * untouched. Everything runs through the real {@code /es mount} command, so nothing here is
 * reachable only from a test.
 *
 * <p>The check worth the whole scenario is {@link #assertTicksWhileOffScreen}: instances used to be
 * created and advanced from inside the renderer, so an entity nobody was looking at had no tree at
 * all and one that walked out of frame silently stopped animating. Moving that to the entity tick is
 * the substance of this layer, and this is the only place it can be observed.
 */
@LDLRegisterClient(
        name = "es_mount",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MountScenario implements UIScenario {

    private static final String PIG_ID = "pig_id";

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "world", "runtime")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1200)
                .step(
                        "author a prefab to hang on things",
                        ctx -> ctx.log(
                                "prefab " + ctx.put(EsFixtures.SUBJECT_PREFAB, EsFixtures.createPrefabFromFox())))
                .step("close the editor", ctx -> ctx.mc().setScreen(null));

        EsUiTest.restorePlayerOnTeardown(s);
        s.setGameMode(GameType.SPECTATOR)
                .server("drop a pig on the ground", sc -> {
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(
                                    source, "summon minecraft:pig ~ ~ ~ {NoAI:1b,Silent:1b,NoGravity:0b}");
                })
                // ⚠️ Twenty seconds, which is what every other reading of "the thing I just spawned
                // is on the client" in this package already asks for. Left on the five-second
                // default this is the tightest wait in the suite for the slowest thing in it — a
                // spawn has to reach the server, tick, and come back through the entity tracker —
                // and it is the one that goes red first when four clients share a machine.
                .timeoutMs(20_000)
                .waitUntil("the pig reaches the client", ctx -> pig(ctx) != null)
                .settleMs(400);
        framePig(s);

        s.group("a pig with nothing on it is untouched", g -> g.check(
                        "it carries no EntityStudio content",
                        ctx -> !IESEntity.of(pig(ctx)).hasESContent())
                .check("and has no tree", ctx -> ESEntityRuntime.of(pig(ctx)) == null));

        // the totals are the client's, kept across scenarios: one that drew on the CPU on purpose turns this red
        s.step("count the render paths from here", ctx -> RenderPaths.resetTotals());
        s.server("mount the prefab on the pig", sc -> {
                    ResourceLocation prefab = sc.get(EsFixtures.SUBJECT_PREFAB);
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(source, "es mount @e[type=minecraft:pig,limit=1] wings " + prefab);
                })
                .waitUntil("the mount replicates to the client", ctx -> {
                    Entity pig = pig(ctx);
                    return pig != null && IESEntity.of(pig).hasESContent();
                })
                .settleMs(800);

        s.group("the client built the tree from the mount", g -> g.check(
                        "the mount arrived with its reference intact", ctx -> {
                            var mount = IESEntity.of(pig(ctx)).esMount("wings");
                            ctx.log("mount=" + (mount == null ? null : mount.prefab()));
                            return mount != null;
                        })
                .check(
                        "and an instance exists for it",
                        ctx -> IESEntity.of(pig(ctx)).esInstance("wings") != null)
                .check("built on the tick, so it exists whether or not it was drawn", ctx -> {
                    ESEntityRuntime handle = ESEntityRuntime.of(pig(ctx));
                    return handle != null && !handle.isEmpty();
                }));
        framePig(s);
        s.settleMs(600);
        s.group(
                        "and it is actually being drawn",
                        g -> g.check("the mounted tree produced a pose", ctx -> {
                            // poseVersion only advances in updateFrame, and the only caller of that is the
                            // render hook — so a non-zero version is proof the pig was drawn WITH its
                            // prefab, which is the one thing a check on declared state cannot tell you.
                            // The first version of this scenario passed every check against a screenshot
                            // of an empty field; this is what makes that impossible.
                            int version = poseVersion(IESEntity.of(pig(ctx)).esInstance("wings"));
                            ctx.log("pose version " + version);
                            return version > 0;
                        }))
                .screenshot("70_pig_with_prefab");

        s.group("the pig is still a pig", g -> g.check("it is alive and still a pig", ctx -> {
                    Entity pig = pig(ctx);
                    return pig != null && pig.isAlive() && pig.getType() == EntityType.PIG;
                })
                .check("nothing fell back to CPU skinning", ctx -> RenderPaths.total(RenderPath.CPU) == 0));

        assertTicksWhileOffScreen(s);

        s.server("unmount", sc -> {
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(
                                    source, "es unmount @e[type=minecraft:pig,tag=!es_offscreen,limit=1] wings");
                })
                .waitUntil("the removal replicates", ctx -> {
                    Entity pig = pig(ctx);
                    return pig != null && !IESEntity.of(pig).hasESContent();
                })
                .settleMs(600);

        framePig(s);
        s.group("removing the mount takes the tree with it", g -> g.check(
                                "no content is declared",
                                ctx -> !IESEntity.of(pig(ctx)).hasESContent())
                        .check("and no tree is left behind", ctx -> ESEntityRuntime.of(pig(ctx)) == null))
                .screenshot("71_pig_unmounted");

        // ⚠️⚠️ Both pigs go, including the one forty blocks away that nothing on screen ever showed.
        // This scenario finds its subject by TYPE AND DISTANCE rather than by an id it kept, which is
        // what lets it go through the real command — and is also what makes a stray pig from an
        // earlier scenario indistinguishable from its own. Leaving one behind hands the next run of
        // that same lookup somebody else's animal.
        //
        // ⚠️ A blanket selector rather than two ids, because both were summoned by command and
        // neither id was ever read back. Scenarios in a shard run one after another in one world, so
        // there is no pig here that is not this scenario's to remove.
        s.teardownServer("take the pigs away again", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "kill @e[type=minecraft:pig]"));
    }

    /**
     * Stand off to one side of the near pig and look back at it.
     *
     * <p>Without this the camera keeps whatever pose the world spawned it with, and the first run of
     * this scenario passed all twelve checks against a screenshot of an empty field — the assertions
     * were all about declared state, none of them about anything being drawn.
     */
    private static void framePig(ScenarioBuilder s) {
        s.server("frame the pig", sc -> {
            for (var entity : sc.level().getEntities().getAll()) {
                if (entity.getType() == EntityType.PIG && entity.distanceToSqr(sc.player()) < 100) {
                    // yaw 90 faces -X, which looks back at the subject from +X
                    sc.player().connection.teleport(entity.getX() + 4, entity.getY() + 1.2, entity.getZ(), 90f, 10f);
                    return;
                }
            }
        });
    }

    /**
     * Mount something on an entity that has <b>never been drawn</b>, and require a tree anyway.
     *
     * <p>This is the check the layer exists for. Instances used to be created inside
     * {@code EntityRenderer.render}, so an entity that had never been on screen had no tree, no
     * components and no state — and nothing said so. Turning the camera away from an entity that
     * was already built proves nothing, because the tree is there either way; the distinguishing
     * case is one the renderer has never seen.
     *
     * <p>Note what is <b>not</b> claimed: that the animation advances off screen. It does not, and
     * should not — pose evaluation runs on the render frame by design (doc 16 §3.2). What moved to
     * the tick is the lifecycle, which is what anything stateful will depend on.
     */
    private void assertTicksWhileOffScreen(ScenarioBuilder s) {
        s.server("summon a second pig behind the camera and mount on it", sc -> {
                    ResourceLocation prefab = sc.get(EsFixtures.SUBJECT_PREFAB);
                    var source = sc.player()
                            .createCommandSourceStack()
                            .withPermission(4)
                            .withSuppressedOutput();
                    // far enough to be out of frame whichever way the camera ended up pointing, and far
                    // enough that distanceToSqr tells the two pigs apart
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(
                                    source,
                                    "summon minecraft:pig ~40 ~ ~40 {NoAI:1b,Silent:1b,Tags:[\"es_offscreen\"]}");
                    sc.server()
                            .getCommands()
                            .performPrefixedCommand(source, "es mount @e[tag=es_offscreen,limit=1] hidden " + prefab);
                })
                .settleMs(1200);

        s.group("an entity the renderer has never seen still gets its tree", g -> g.check(
                        "the off-screen pig arrived", ctx -> offscreenPig(ctx) != null)
                .check("it declares the mount", ctx -> {
                    Entity pig = offscreenPig(ctx);
                    return pig != null && IESEntity.of(pig).hasESContent();
                })
                .check("and its tree was built without a single draw", ctx -> {
                    Entity pig = offscreenPig(ctx);
                    PrefabInstance instance =
                            pig == null ? null : IESEntity.of(pig).esInstance("hidden");
                    ctx.log("offscreen instance=" + instance);
                    return instance != null;
                })
                .check("built, and demonstrably never drawn", ctx -> {
                    // the other half of the pair: the framed pig's tree has a pose because the
                    // render hook ran for it, this one's does not — same mount, same tick pump,
                    // and the difference is exactly "was it on screen"
                    Entity pig = offscreenPig(ctx);
                    int version =
                            poseVersion(pig == null ? null : IESEntity.of(pig).esInstance("hidden"));
                    ctx.log("offscreen pose version " + version);
                    return version == 0;
                }));
    }

    /**
     * Told apart by distance, not by tag: scoreboard tags are server state and never reach the
     * client, so {@code getTags()} here is always empty. The near pig is two blocks in front of the
     * camera, the far one twenty-four behind it.
     */
    /** Zero until something has drawn the tree — {@code updateFrame} is the only writer. */
    private static int poseVersion(@Nullable PrefabInstance instance) {
        if (instance == null) {
            return -1;
        }
        var source = instance.root().findPoseSource();
        return source == null ? 0 : source.poseVersion();
    }

    @Nullable
    private static Entity offscreenPig(TestContext ctx) {
        return findPig(ctx, true);
    }

    @Nullable
    private static Entity findPig(TestContext ctx, boolean far) {
        var level = ctx.mc().level;
        var player = ctx.mc().player;
        if (level == null || player == null) {
            return null;
        }
        for (Entity entity : level.entitiesForRendering()) {
            if (entity.getType() != EntityType.PIG) {
                continue;
            }
            boolean isFar = entity.distanceToSqr(player) > 100;
            if (isFar == far) {
                return entity;
            }
        }
        return null;
    }

    @Nullable
    private static Entity pig(TestContext ctx) {
        return findPig(ctx, false);
    }
}
