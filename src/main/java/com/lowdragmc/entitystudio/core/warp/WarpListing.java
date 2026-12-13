package com.lowdragmc.entitystudio.core.warp;

import java.util.List;
import java.util.Locale;

/**
 * How a body's warping is written — one way, for the two places that write it: {@code /es warp}, which prints it as a
 * line, and the debugger's Motion Warping section, which reads it off the server in pieces
 * ({@code MotionWarpingReading}) and lays them out. Unreal's three debug switches are one listing here:
 * {@code a.MotionWarping.Debug} (the windows), {@code .Debug.Target} (the targets: "Warp target name: %s, is dynamic:
 * %s") and {@code .Debug.SwitchOffCondition} (each condition, {@code TRUE}/{@code FALSE}).
 *
 * <p>Every piece of text about a warp goes through here, so the command and the panel cannot come to write the same
 * target, condition or window two ways. A piece that already has a {@code toString} of its own (a target, a condition,
 * a window's state) keeps it — this is where that is decided, not a second format beside it.
 */
public final class WarpListing {

    private WarpListing() {}

    /** A target: {@code name@(x, y, z) yaw y}, what it follows, and any pause on it. */
    public static String target(WarpTarget target) {
        return target.toString();
    }

    /**
     * What two copies of a target have to agree on — the server's and a client's prediction of it.
     *
     * <p>Everything, for a fixed target. For a {@linkplain WarpTarget#isFollowing following} one, everything
     * but where it is: each side re-reads the entity from its own world every tick, and the server's copy is a
     * reading a few ticks old, so the place differs by however far the entity moved since — on every reading,
     * which would make a disagreement the normal state and teach nobody anything. What it follows, and whether
     * a condition has paused it, are what has to match.
     */
    public static String agreement(WarpTarget target) {
        if (!target.isFollowing()) {
            return target(target);
        }
        StringBuilder text =
                new StringBuilder(target.name()).append(" following #").append(target.entityId());
        if (target.object() != null) {
            text.append(" object ").append(target.mount()).append(':').append(target.object());
        }
        if (!target.bone().isEmpty()) {
            text.append('/').append(target.bone());
        }
        if (target.warpingPaused()) {
            text.append(" [warping paused]");
        }
        if (target.rootMotionPaused()) {
            text.append(" [root motion paused]");
        }
        return text.toString();
    }

    /** A switch-off condition: what it measures and what it does — {@code ExtraDebugInfo} and the effect. */
    public static String condition(SwitchOffCondition condition) {
        return condition.toString();
    }

    /** A window: {@code #index kind [start, end)}, track seconds. */
    public static String window(WarpWindow window) {
        return "#" + window.index() + " " + window.modifier().kind()
                + String.format(Locale.ROOT, " [%.2f, %.2f)", window.start(), window.end());
    }

    /** The warp target a window lands on, or empty for one that lands on none (a scale, a script). */
    public static String aim(RootMotionModifier modifier) {
        return modifier instanceof WarpModifier warp ? warp.warpTargetName : "";
    }

    /**
     * {@code /es warp}'s line, after the body's name: the targets, the conditions when there are any, then each montage
     * move's warping — its window count and each window open on it with its state.
     *
     * @param plays the warping of every montage move the body's mover is running, in its order
     */
    public static String line(List<WarpTarget> targets, SwitchOffConditions conditions, List<MotionWarping> plays) {
        StringBuilder text = new StringBuilder("targets [");
        for (int i = 0; i < targets.size(); i++) {
            text.append(i == 0 ? "" : ", ").append(target(targets.get(i)));
        }
        text.append(']');
        if (!conditions.isEmpty()) {
            text.append(" conditions ").append(conditions);
        }
        for (MotionWarping play : plays) {
            text.append(' ').append(play);
        }
        return text.toString();
    }
}
