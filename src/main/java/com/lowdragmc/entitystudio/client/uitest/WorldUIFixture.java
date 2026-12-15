package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.HealthBarPrefab;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import net.minecraft.client.CloudStatus;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;

/**
 * The world the world-UI scenarios run in: a villager in front of the camera with the built-in
 * health bar on it, and — as importantly — putting it all back afterwards.
 *
 * <h2>⚠️ The teardown is not tidiness, it is the difference between a green shard and a red one</h2>
 *
 * <p>Scenarios share a world and a player. These two teleport the camera (one of them eight blocks
 * into the air, looking down) and leave a villager standing in front of spawn, and
 * {@code EsUiTest.clearSubjects} does not remove either — it only knows about {@code StudioEntity}.
 * Left behind, the next scenario in the shard starts underground or with something unexpected in
 * shot, and fails on an assertion that has nothing to do with what broke.
 *
 * <p>This is the documented shape of almost every red in a parallel sweep of this project, and it
 * is state leaking between scenarios rather than load — so it reproduces at
 * {@code -PldTestJobs=1} too, which is how it is told apart.
 */
final class WorldUIFixture {

    static final String MOUNT = "hud";

    /** Where the villager stands, straight down the camera's line at yaw 0 (which faces +Z). */
    private static final double SUBJECT_Z = 4.0;

    /** How the player stood before the scenario moved it — see {@link #cleanUp}. */
    private record Home(double x, double y, double z, float yaw, float pitch, GameType gameMode) {}

    private static final String HOME = "es.world_ui.home";

    private static final String CLOUDS = "es.world_ui.clouds";

    private WorldUIFixture() {}

    /**
     * Spectator mode, a villager four blocks ahead, and the health bar mounted {@code additive}.
     *
     * <p>⚠️ A <b>villager</b>, and both halves matter. Not a zombie, because the test world is
     * peaceful and a hostile mob is removed the tick it spawns — which would present as "the bar
     * never appeared". And not a pig, because {@code HealthBarPrefab} places the bar at a humanoid's
     * name-tag height; on a pig it would float clear of it, which is a true picture of a real
     * limitation but a confusing thing for the reference screenshots to show.
     */
    static ScenarioBuilder spawnSubject(ScenarioBuilder s) {
        return spawnSubject(s, HealthBarPrefab.PREFAB.toString());
    }

    /** {@link #spawnSubject(ScenarioBuilder)} with another prefab mounted in the bar's place. */
    static ScenarioBuilder spawnSubject(ScenarioBuilder s, String prefab) {
        // ⚠️ The bar is drawn additive, so a cloud drifting behind it changes its red pixels: the "same over N
        // frames" baseline then caught a passing moment, and the frozen bar read a different count from it.
        s.step("no clouds behind the bar", ctx -> {
            ctx.put(CLOUDS, ctx.mc().options.cloudStatus().get());
            ctx.mc().options.cloudStatus().set(CloudStatus.OFF);
        });
        // Remembered before anything changes it — including the game mode, which the very next step
        // sets and which is therefore gone by the time anything after it could read it.
        return s.server("remember how the player stood", sc -> {
                    var player = sc.player();
                    sc.put(
                            HOME,
                            new Home(
                                    player.getX(),
                                    player.getY(),
                                    player.getZ(),
                                    player.getYRot(),
                                    player.getXRot(),
                                    player.gameMode.getGameModeForPlayer()));
                })
                .setGameMode(GameType.SPECTATOR)
                .server("put a villager in front of the camera", sc -> {
                    var player = sc.player();
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                    run(sc, "kill @e[type=minecraft:villager]");
                    // NoAI so it stands still: a subject that wanders out of frame between two
                    // captures would read as "the bar went away".
                    run(
                            sc,
                            "summon minecraft:villager ~ ~ ~" + SUBJECT_Z
                                    + " {NoAI:1b,PersistenceRequired:1b,Silent:1b}");
                })
                .serverTicks(5)
                .server(
                        "mount " + prefab + " on it",
                        sc -> run(
                                sc,
                                "es mount @e[type=minecraft:villager,limit=1] " + MOUNT + " " + prefab + " additive"))
                // ⚠️ Wait for the tree, do not count ticks at it. The mount is built inside
                // ESEntityRuntime.sync once the server has told the client about it, and how long
                // that takes is not a fixed number of ticks — on a shard that is importing source
                // models at the same time it is many. A fixed serverTicks(5) here passed alone and
                // failed in a parallel sweep, reporting "the bar is not on screen" for something
                // that was merely not there yet.
                .timeoutMs(20_000)
                .waitUntil("the mounted interface reaches the client", ctx -> component(ctx) != null)
                // And then a moment for the first off-screen render, which happens at the top of
                // the next frame rather than during this one.
                .settleMs(800);
    }

    /**
     * Removes the villager and puts the player back exactly as it was found — position, the way it
     * was looking, and its game mode.
     *
     * <p>⚠️ All three. The first version restored the position alone, at yaw and pitch zero and still
     * in spectator — so the scenario after it in the shard started looking somewhere else in a game
     * mode it had not asked for, which is the leak the class note warns about.
     *
     * <p>⚠️ And as a <b>teardown</b>, which runs when the scenario fails too. As an ordinary last step
     * it was skipped exactly when it mattered most: a red scenario is the one most likely to have left
     * the player somewhere strange.
     */
    static ScenarioBuilder cleanUp(ScenarioBuilder s) {
        s.teardown("the clouds as they were", ctx -> {
            CloudStatus clouds = ctx.get(CLOUDS);
            if (clouds != null) {
                ctx.mc().options.cloudStatus().set(clouds);
            }
        });
        return s.teardownServer("take the subject away and put the player back as it was", sc -> {
            run(sc, "kill @e[type=minecraft:villager]");
            Home home = sc.get(HOME);
            if (home != null) {
                sc.player().setGameMode(home.gameMode());
                sc.player().connection.teleport(home.x(), home.y(), home.z(), home.yaw(), home.pitch());
            }
        });
    }

    /**
     * The live component on the client's copy of the mounted tree.
     *
     * <p>Found through the entity rather than held from the step that mounted it: the tree is built
     * inside {@code ESEntityRuntime.sync}, so nothing that step could have returned would still be
     * the object this frame is drawing.
     */
    @Nullable
    static WorldUIComponent component(TestContext ctx) {
        var level = ctx.mc().level;
        if (level == null) {
            return null;
        }
        for (Entity entity : level.entitiesForRendering()) {
            PrefabInstance tree = ESEntityRuntime.instance(entity, MOUNT);
            if (tree != null) {
                // anywhere in the tree: the built-in bar carries it on its root, a prefab an author
                // saved from the editor on an object under it
                WorldUIComponent ui = tree.root().getComponentInChildren(WorldUIComponent.class);
                if (ui != null) {
                    return ui;
                }
            }
        }
        return null;
    }

    static void run(ServerContext sc, String command) {
        var source = sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput();
        sc.server().getCommands().performPrefixedCommand(source, command);
    }
}
