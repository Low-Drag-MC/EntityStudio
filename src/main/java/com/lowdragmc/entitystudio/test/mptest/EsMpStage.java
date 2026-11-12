package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPRoles;
import java.util.function.ToDoubleFunction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import org.jetbrains.annotations.Nullable;

/**
 * The bit of world every multi-process scenario sets up, and the two roles they all cast.
 *
 * <p>Extracted after the third scenario copied the same six things. That is the usual reason, but
 * there is a sharper one here: these are the numbers a scenario is <b>silently wrong</b> about. A
 * driver placed a metre off the ground falls for a tick and lands in a different movement mode; a
 * teleport applied server-side only leaves the client walking from where it thought it was; a
 * command run from the wrong source stack fails a permission check and reports success. Three copies
 * of that is three chances to fix one of them and not the others.
 *
 * <p>Dist-neutral on purpose — {@code ServerContext} and {@code ServerPlayer} exist on both sides,
 * so a scenario class naming this in a helper signature stays loadable on the dedicated server. The
 * client-side counterpart is {@code EsMpClient}, and the split between them is the dist rule.
 */
public final class EsMpStage {

    /** The role that wears the prefab and presses the keys. */
    public static final String DRIVER = "A";
    /** The role that only watches — where a third party's view of anything is asserted. */
    public static final String WATCHER = "B";
    /** What the watcher calls the driver: {@code ServerContext.player(role)}'s naming convention. */
    public static final String DRIVER_NAME = MPRoles.usernameFor(DRIVER);
    /** And what the driver calls the watcher. */
    public static final String WATCHER_NAME = MPRoles.usernameFor(WATCHER);

    /** Where the driver starts. Clear of spawn, on the superflat surface. */
    public static final double X = 8.5;
    /** Standing height on the default superflat: grass tops out at y = -61. */
    public static final double Y = -60.0;

    public static final double Z = 8.5;

    private EsMpStage() {}

    /**
     * Puts a player on the ground at {@code (x, Y, z)}, facing {@code yaw}, at a dead stop.
     *
     * <p><b>Both halves of the teleport.</b> {@code teleportTo} moves the server's copy;
     * {@code connection.teleport} is what tells the client. With only the first, a driver keeps
     * walking from wherever it thought it was and the server spends the next second correcting it —
     * in the middle of a scenario measuring positions.
     */
    public static void place(ServerPlayer player, ServerLevel level, double x, double z, float yaw) {
        player.teleportTo(level, x, Y, z, yaw, 0f);
        player.connection.teleport(x, Y, z, yaw, 0f);
        player.setDeltaMovement(0, 0, 0);
    }

    /** Facing +Z, which is what makes the logged angles readable rather than merely relative. */
    public static void place(ServerPlayer player, ServerLevel level, double x, double z) {
        place(player, level, x, z, 0f);
    }

    /**
     * The opening of every scenario: everyone in survival, the driver at the origin facing +Z, the
     * watcher wherever this scenario wants them.
     *
     * <p>Survival is not a detail — creative flight is a separate vanilla integrator and one of the
     * things {@code isControlledCamera} gates, so a flying driver measures the wrong thing whichever
     * way the result comes out.
     *
     * <p>The watcher's place is a <b>parameter and never a default</b>, because where they stand is
     * the one thing the three scenarios genuinely disagree about and getting it wrong is silent:
     * ahead of the walk and the two collide, so vanilla shoves them apart and a body free to follow
     * its travel turns; beside it and the driver is out of frame by the time any screenshot is
     * taken. Both produce a plausible picture of the wrong thing.
     *
     * @param watcherDx  offset from the driver, east
     * @param watcherDz  offset from the driver, south
     * @param watcherYaw which way the watcher faces before anything aims their camera
     */
    public static void stand(ServerContext sc, double watcherDx, double watcherDz, float watcherYaw) {
        ServerLevel level = sc.server().overworld();
        for (ServerPlayer player : sc.players()) {
            player.setGameMode(GameType.SURVIVAL);
        }
        place(sc.player(DRIVER), level, X, Z);
        place(sc.player(WATCHER), level, X + watcherDx, Z + watcherDz, watcherYaw);
    }

    /** Puts the driver back at the origin, facing +Z, at a dead stop — between runs of a scenario. */
    public static void resetDriver(ServerContext sc) {
        place(sc.player(DRIVER), sc.server().overworld(), X, Z);
    }

    /** Creative again, so a scenario cannot decide how the next one starts. */
    public static void creative(ServerContext sc) {
        for (ServerPlayer player : sc.players()) {
            player.setGameMode(GameType.CREATIVE);
        }
    }

    public static void mount(ServerContext sc, String mountId, ResourceLocation prefab, String policy) {
        command(sc, "es mount " + DRIVER_NAME + " " + mountId + " " + prefab + " " + policy);
    }

    public static void unmount(ServerContext sc, String mountId) {
        command(sc, "es unmount " + DRIVER_NAME + " " + mountId);
    }

    /**
     * Runs a command as the <b>server</b>, not as a player.
     *
     * <p>A player's source stack carries their permission level and their position, so a command run
     * through one can fail a permission check or a range check and report success anyway — which
     * reads as the command being broken.
     */
    public static void command(ServerContext sc, String command) {
        sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.server().createCommandSourceStack().withPermission(4).withSuppressedOutput(), command);
    }

    /** The mover the dedicated server holds for the driver, or null when it has none. */
    @Nullable
    public static MovementComponent driverMover(ServerContext sc) {
        return ESEntityRuntime.drivingMover(sc.player(DRIVER));
    }

    /** The controller the dedicated server holds for the driver, or null when it has none. */
    @Nullable
    public static ControllerComponent driverController(ServerContext sc) {
        return ESEntityRuntime.drivingController(sc.player(DRIVER));
    }

    /**
     * One number off the driver's mover, for a {@code fetch}, or <b>NaN</b> when there is no mover.
     *
     * <p>NaN and not zero, on purpose: every quantity a scenario fetches here — a speed, an angle —
     * has zero as a perfectly ordinary value, so a missing reading returned as 0 is a missing
     * reading that passes a check about a body standing still.
     */
    public static double driverDouble(ServerContext sc, ToDoubleFunction<MovementComponent> of) {
        MovementComponent mover = driverMover(sc);
        return mover == null ? Double.NaN : of.applyAsDouble(mover);
    }

    /**
     * ⭐ <b>The server bore out every montage travel the driver asked it for</b>, at least
     * {@code atLeast} of them, and refused and took back none.
     *
     * <p>What an honest client's plays must come to under the server's check on them
     * ({@code MontageClaims}): its play's RPC reaches the server ahead of its request, so each START
     * finds the server's own play already there. A scenario whose correction count is unchanged but
     * which fails this is running its travel on a server that no longer takes it — the difference
     * would only show on a slower connection.
     */
    public static void checkMontageClaims(ServerContext sc, int atLeast) {
        MovementComponent mover = driverMover(sc);
        int confirmed = mover == null ? -1 : mover.montageClaimsConfirmed();
        int rejected = mover == null ? -1 : mover.montageClaimsRejected();
        int cancelled = mover == null ? -1 : mover.montageClaimsCancelled();
        sc.log("the server's check on the driver's montage travel: " + confirmed + " borne out, " + rejected
                + " refused, " + cancelled + " taken back");
        sc.check(
                "the server bore out the driver's montage travel (" + confirmed + " of at least " + atLeast
                        + ") and refused (" + rejected + ") and took back (" + cancelled + ") none of it",
                confirmed >= atLeast && rejected == 0 && cancelled == 0);
    }
}
