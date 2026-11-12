package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.DebugLine.DIM;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.MODIFIED;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.WHITE;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.degrees;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.fixed;
import static com.lowdragmc.entitystudio.runtime.debug.DebugText.number;

import com.lowdragmc.entitystudio.client.camera.ESCameraDriver;
import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

/**
 * <b>Every spring arm's section</b> — what Unreal's {@code USpringArmComponent} answers about its last
 * placement: whether the sweep shortened it ({@code IsCollisionFixApplied} / {@code GetUnfixedCameraPosition},
 * {@code SpringArmComponent.h:128-136}, written at {@code .cpp:190-206}), how far the lagged aim is behind
 * the view, and how far the lagged pivot is behind the body — red in Unreal's lag markers when the maximum
 * distance holds it ({@code bDrawDebugLagMarkers}, {@code .h:97}, {@code .cpp:156-176}).
 *
 * <p>Client only: an arm replicates nothing and only the client looking through it places it live — every
 * other copy is asked where it would be, without the lag or the sweep, which is what the numbers here are
 * about. So on a body this client is not looking through the window says only that, in the camera's words
 * ({@link CameraDebugger#NOT_LOOKED_THROUGH}), and {@code F3 + E} says nothing.
 */
public final class SpringArmDebugger implements ComponentDebugger<SpringArmComponent> {

    public static final SpringArmDebugger INSTANCE = new SpringArmDebugger();

    /** Below this an eased angle has caught up — degrees. */
    private static final float CAUGHT_UP = 0.05f;
    /** Below this a lagged pivot is on the body — blocks. */
    private static final double ON_THE_BODY = 0.005;

    private SpringArmDebugger() {}

    @Override
    public String titleKey() {
        return "es.debugger.section.spring_arm";
    }

    /** Where an arm stands with the frame. */
    public enum Standing {
        /** This client is not looking through the body: only the client looking through it places the arm. */
        NOT_LOOKED_THROUGH,
        /** The body is looked through, but the camera in charge does not hang off this arm. */
        NOT_THE_CAMERAS,
        /** The arm the frame was placed with, before its first placement. */
        NOT_PLACED_YET,
        PLACED
    }

    /**
     * What {@link #describe} reads off this client's arm, as plain data.
     *
     * @param folded      first person: the arm folds onto its pivot and reaches nowhere
     * @param reach       how far it wanted to reach, blocks
     * @param clearReach  how far it got; NaN when nothing was swept
     * @param aimYaw      where it was told to aim …
     * @param armYaw      … and where its lag has got to
     * @param rotationLag its rotation lag speed, per second; 0 is none
     * @param pivotLag    how far its pivot is behind the body, blocks
     * @param positionLag its position lag speed, per second; 0 is none
     * @param lagMax      the furthest the pivot may fall behind; 0 is no limit
     */
    public record Seen(
            Standing standing,
            boolean folded,
            float reach,
            float clearReach,
            float aimYaw,
            float aimPitch,
            float armYaw,
            float armPitch,
            float rotationLag,
            double pivotLag,
            float positionLag,
            float lagMax) {

        /** Only where it stands — all an arm that is not being placed says. */
        public static Seen only(Standing standing) {
            return new Seen(standing, false, 0f, Float.NaN, 0f, 0f, 0f, 0f, 0f, 0.0, 0f, 0f);
        }
    }

    @Override
    public void describe(DebugContext<SpringArmComponent> context, List<DebugLine> into) {
        SpringArmComponent arm = context.local();
        if (arm == null) {
            return;
        }
        lines(seen(arm, context.entity()), into);
    }

    /** One line on {@code F3 + E} — how far it reaches, and whether the level held it short; the window has the rest. */
    @Override
    public void describeBrief(DebugContext<SpringArmComponent> context, List<DebugLine> into) {
        SpringArmComponent arm = context.local();
        if (arm != null) {
            brief(seen(arm, context.entity()), into);
        }
    }

    private static Seen seen(SpringArmComponent arm, Entity body) {
        if (Minecraft.getInstance().getCameraEntity() != body) {
            return Seen.only(Standing.NOT_LOOKED_THROUGH);
        }
        if (ESCameraDriver.placedArm() != arm) {
            return Seen.only(Standing.NOT_THE_CAMERAS);
        }
        if (!arm.isPlaced()) {
            return Seen.only(Standing.NOT_PLACED_YET);
        }
        return new Seen(
                Standing.PLACED,
                Minecraft.getInstance().options.getCameraType().isFirstPerson(),
                arm.lastReach(),
                arm.lastClearReach(),
                arm.aimYaw(),
                arm.aimPitch(),
                arm.yaw(),
                arm.pitch(),
                arm.rotationLagSpeed,
                arm.pivotLag(),
                arm.positionLagSpeed,
                arm.lagMaxDistance);
    }

    /**
     * {@code F3 + E}'s line, from what was seen — what {@link #describeBrief} says: how far it reaches, or why it is
     * not placed. Nothing for a body this client is not looking through.
     */
    public static void brief(Seen seen, List<DebugLine> into) {
        switch (seen.standing()) {
            case NOT_LOOKED_THROUGH -> {}
            case NOT_THE_CAMERAS, NOT_PLACED_YET -> into.add(standing(seen));
            case PLACED -> into.add(reach(seen));
        }
    }

    /** The one line an arm that is not being placed says — why not. */
    private static DebugLine standing(Seen seen) {
        return switch (seen.standing()) {
            case NOT_LOOKED_THROUGH -> CameraDebugger.NOT_LOOKED_THROUGH;
            case NOT_THE_CAMERAS ->
                new DebugLine("  the camera in charge does not hang off this arm — it is not " + "placed", DIM);
            case NOT_PLACED_YET -> new DebugLine("  not placed yet", DIM);
            case PLACED -> throw new IllegalStateException("a placed arm says more than its standing");
        };
    }

    /** How far it reaches: folded, unswept, held short by the level — Unreal's {@code IsCollisionFixApplied} — or clear. */
    private static DebugLine reach(Seen seen) {
        if (seen.folded()) {
            return new DebugLine("  folded — first person", DIM);
        }
        if (Float.isNaN(seen.clearReach())) {
            return new DebugLine("  " + fixed(seen.reach()) + "  (collision test off)", WHITE);
        }
        if (seen.clearReach() < seen.reach() - 1e-3f) {
            // the end is where the level let it be, not where it was put
            return new DebugLine("  " + fixed(seen.reach()) + " → " + fixed(seen.clearReach()) + "  blocked", MODIFIED);
        }
        return new DebugLine("  " + fixed(seen.reach()) + "  clear", WHITE);
    }

    /** The window's lines, from what was seen — what {@link #describe} says, callable without a game. */
    public static void lines(Seen seen, List<DebugLine> into) {
        if (seen.standing() != Standing.PLACED) {
            into.add(standing(seen));
            return;
        }
        into.add(new DebugLine("Reach", HEADING));
        into.add(reach(seen));

        into.add(new DebugLine("Aim", HEADING));
        float yawBehind = Math.abs(wrap(seen.aimYaw() - seen.armYaw()));
        float pitchBehind = Math.abs(seen.aimPitch() - seen.armPitch());
        boolean lagging = yawBehind > CAUGHT_UP || pitchBehind > CAUGHT_UP;
        String aim = "  yaw " + degrees(seen.aimYaw()) + "  pitch " + degrees(seen.aimPitch());
        if (lagging) {
            aim += " → " + degrees(seen.armYaw()) + ", " + degrees(seen.armPitch()) + "  catching up";
        }
        if (seen.rotationLag() > 0f) {
            aim += "  (rotation lag " + number(seen.rotationLag()) + "/s)";
        }
        into.add(new DebugLine(aim, lagging ? MODIFIED : WHITE));

        into.add(new DebugLine("Pivot", HEADING));
        if (seen.pivotLag() < ON_THE_BODY) {
            into.add(new DebugLine(
                    "  on the body"
                            + (seen.positionLag() > 0f ? "  (position lag " + number(seen.positionLag()) + "/s)" : ""),
                    seen.positionLag() > 0f ? WHITE : DIM));
            return;
        }
        // Unreal's lag markers turn red when the maximum distance is what holds the pivot
        boolean held = seen.lagMax() > 0f && seen.pivotLag() >= seen.lagMax() - 1e-3;
        into.add(new DebugLine(
                "  " + fixed(seen.pivotLag()) + " behind the body"
                        + (held ? "  held at the max " + number(seen.lagMax()) : "")
                        + "  (position lag " + number(seen.positionLag()) + "/s)",
                MODIFIED));
    }

    /** Degrees into (−180, 180] — the short way round, the way the arm eases its yaw. */
    private static float wrap(float degrees) {
        float wrapped = degrees % 360f;
        if (wrapped > 180f) {
            wrapped -= 360f;
        } else if (wrapped <= -180f) {
            wrapped += 360f;
        }
        return wrapped;
    }
}
