package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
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

    private static final String HOME_X = "es.world_ui.home_x";
    private static final String HOME_Y = "es.world_ui.home_y";
    private static final String HOME_Z = "es.world_ui.home_z";

    private WorldUIFixture() {
    }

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
        return s.setGameMode(GameType.SPECTATOR)
                .server("put a villager in front of the camera", sc -> {
                    var player = sc.player();
                    sc.put(HOME_X, player.getX());
                    sc.put(HOME_Y, player.getY());
                    sc.put(HOME_Z, player.getZ());
                    player.connection.teleport(player.getX(), player.getY(), player.getZ(), 0f, 0f);
                    run(sc, "kill @e[type=minecraft:villager]");
                    // NoAI so it stands still: a subject that wanders out of frame between two
                    // captures would read as "the bar went away".
                    run(sc, "summon minecraft:villager ~ ~ ~" + SUBJECT_Z
                            + " {NoAI:1b,PersistenceRequired:1b,Silent:1b}");
                })
                .serverTicks(5)
                .server("mount the built-in health bar on it", sc -> run(sc,
                        "es mount @e[type=minecraft:villager,limit=1] " + MOUNT
                                + " entitystudio:health_bar additive"))
                // ⚠️ <b>Wait for the tree, do not count ticks at it.</b> The mount is built inside
                // {@code ESEntityRuntime.sync} once the server has told the client about it, and
                // how long that takes is not a fixed number of ticks — on a shard that is importing
                // source models at the same time it is many. A fixed {@code serverTicks(5)} here
                // passed alone and failed in a parallel sweep, reporting "the bar is not on screen"
                // for something that was merely not there yet.
                .timeoutMs(20_000)
                .waitUntil("the mounted interface reaches the client", ctx -> component(ctx) != null)
                // And then a moment for the first off-screen render, which happens at the top of
                // the next frame rather than during this one.
                .settleMs(800);
    }

    /** Removes the villager and puts the camera back where it was found. */
    static ScenarioBuilder cleanUp(ScenarioBuilder s) {
        return s.server("take the subject away and put the camera back", sc -> {
            run(sc, "kill @e[type=minecraft:villager]");
            Double x = sc.get(HOME_X);
            Double y = sc.get(HOME_Y);
            Double z = sc.get(HOME_Z);
            if (x != null && y != null && z != null) {
                sc.player().connection.teleport(x, y, z, 0f, 0f);
            }
        }).serverTicks(5);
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
                WorldUIComponent ui = tree.root().getComponent(WorldUIComponent.class);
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
