package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.DebugLine.BAD;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.DIM;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.MODIFIED;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.WHITE;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.core.debug.MotionWarpingDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.MotionWarpingDebugSnapshot.Condition;
import com.lowdragmc.entitystudio.core.debug.MotionWarpingDebugSnapshot.Play;
import com.lowdragmc.entitystudio.core.debug.MotionWarpingDebugSnapshot.Target;
import com.lowdragmc.entitystudio.core.debug.MotionWarpingDebugSnapshot.Window;
import com.lowdragmc.entitystudio.core.warp.RootMotionModifier;
import com.lowdragmc.entitystudio.core.warp.WarpListing;
import com.lowdragmc.entitystudio.core.warp.WarpTarget;
import com.lowdragmc.entitystudio.runtime.debug.DebugText;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingReading;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Every motion warping component's section</b> — Unreal's {@code a.MotionWarping.Debug},
 * {@code .Debug.Target} and {@code .Debug.SwitchOffCondition} as text ({@code MotionWarpingComponent.cpp:27-31,
 * 565-662}): the targets the body carries, the switch-off conditions on them with what each last said, and
 * the windows of the montage it is playing with the phase of each — Unreal's {@code ERootMotionModifierState}
 * ({@code RootMotionModifier.h:50-63}) less {@code MarkedForRemoval}, which is a removal here.
 *
 * <p>The server's answer ({@link MotionWarpingReading}), because its targets are the ones every client is
 * told. One thing is this machine's own: <b>a target this client holds differently</b> — the owner's
 * prediction, set by its own script from its own world, until the server's replaces it — said under the
 * server's as {@code ≠ this client: …}, the way every debugger here sets two copies side by side, since "the
 * server aimed somewhere else" is exactly the bug a lunge that lands wrong on one screen is.
 *
 * <p>⚠️ The server's reading is a few ticks old when it is drawn ({@code DebugNetwork.PERIOD_TICKS}): a target set a
 * moment ago on both sides is marked until the reading catches up. A mark that stays is the copies disagreeing.
 */
public final class MotionWarpingDebugger implements ComponentDebugger<MotionWarpingComponent> {

    public static final MotionWarpingDebugger INSTANCE = new MotionWarpingDebugger();

    private MotionWarpingDebugger() {}

    @Override
    public String titleKey() {
        return "es.debugger.section.motion_warping";
    }

    @Override
    public void describe(DebugContext<MotionWarpingComponent> context, List<DebugLine> into) {
        MotionWarpingComponent own = context.local();
        lines(context.reading(MotionWarpingReading.INSTANCE), own == null ? null : own.warpTargets(), into);
    }

    /** One line — whether it is read, its targets, and the window warping now; a body can carry several. */
    @Override
    public void describeBrief(DebugContext<MotionWarpingComponent> context, List<DebugLine> into) {
        MotionWarpingComponent own = context.local();
        brief(context.reading(MotionWarpingReading.INSTANCE), own == null ? null : own.warpTargets(), into);
    }

    /**
     * {@code F3 + E}'s line, from the server's reading and this client's targets — what {@link #describeBrief} says:
     * {@code 2 targets · warping #0 skew warp [0.10, 0.60) → lunge}, whether anything reads it when nothing does, and
     * {@code ≠ this client} when the client holds its targets differently.
     */
    public static void brief(
            @Nullable MotionWarpingDebugSnapshot server, @Nullable List<WarpTarget> own, List<DebugLine> into) {
        if (server == null) {
            if (own != null) {
                into.add(new DebugLine(
                        "  " + targetCount(own.size()) + "  (this client's)", own.isEmpty() ? DIM : WHITE));
            }
            return;
        }
        StringBuilder text = new StringBuilder("  ");
        int colour = server.targets().isEmpty() ? DIM : WHITE;
        switch (server.use()) {
            case READ -> {}
            case SWITCHED_OFF -> {
                text.append("switched off · ");
                colour = DIM;
            }
            case ANOTHER_WINS -> {
                text.append("never read — the body reads '")
                        .append(server.other())
                        .append("' · ");
                colour = BAD;
            }
            case NO_MOVER -> {
                text.append("no mover · ");
                colour = DIM;
            }
        }
        text.append(targetCount(server.targets().size()));
        Window inside = windowInside(server);
        if (inside != null) {
            boolean lost = lostTarget(inside, server.targets());
            text.append(lost ? " · " : " · warping ").append(inside.text());
            if (!inside.target().isEmpty()) {
                text.append(" → ").append(inside.target());
            }
            if (lost) {
                text.append(" — the body has no target of that name");
            }
            colour = lost ? BAD : colour == BAD ? BAD : MODIFIED;
        }
        if (own != null && !agree(server.targets(), own)) {
            text.append("  ≠ this client: ")
                    .append(targetCount(own.size()))
                    .append(own.size() == server.targets().size() ? ", held differently" : "");
            colour = colour == BAD ? BAD : MODIFIED;
        }
        into.add(new DebugLine(text.toString(), colour));
    }

    private static String targetCount(int count) {
        return count == 0 ? "no targets" : count == 1 ? "1 target" : count + " targets";
    }

    /** The window the playhead is warping in now — or one it is stuck in with nothing to warp to; null for none. */
    @Nullable
    private static Window windowInside(MotionWarpingDebugSnapshot server) {
        Window stuck = null;
        for (Play play : server.plays()) {
            for (Window window : play.windows()) {
                if (window.phase() == RootMotionModifier.Phase.ACTIVE) {
                    return window;
                }
                if (stuck == null && lostTarget(window, server.targets())) {
                    stuck = window;
                }
            }
        }
        return stuck;
    }

    /** Unreal's Disabled: inside the window with nothing to warp to, and it stays so until it passes. */
    private static boolean lostTarget(Window window, List<Target> targets) {
        return window.phase() == RootMotionModifier.Phase.DISABLED
                && !window.target().isEmpty()
                && !named(targets, window.target());
    }

    /** Whether this client holds the same targets as the server, on what has to agree ({@code WarpListing.agreement}). */
    private static boolean agree(List<Target> server, List<WarpTarget> own) {
        if (server.size() != own.size()) {
            return false;
        }
        for (Target target : server) {
            WarpTarget mine = find(own, target.name());
            if (mine == null || !WarpListing.agreement(mine).equals(target.agreement())) {
                return false;
            }
        }
        return true;
    }

    /**
     * The window's lines, from the server's reading and this client's own targets — what {@link #describe} says,
     * callable without a context.
     *
     * @param server the reading; null while none has come (the surface says why), and then the client's
     *               targets are all there is
     * @param own    this client's copy of the targets, or null when it has no copy
     */
    public static void lines(
            @Nullable MotionWarpingDebugSnapshot server, @Nullable List<WarpTarget> own, List<DebugLine> into) {
        if (server == null) {
            if (own != null) {
                into.add(new DebugLine("Targets  (this client's)", HEADING));
                ownTargets(own, into);
            }
            return;
        }
        use(server, into);
        targets(server.targets(), own, into);
        conditions(server.conditions(), into);
        for (Play play : server.plays()) {
            play(play, server.targets(), into);
        }
    }

    private static void use(MotionWarpingDebugSnapshot server, List<DebugLine> into) {
        switch (server.use()) {
            case READ -> {}
            case SWITCHED_OFF -> into.add(new DebugLine("  switched off — nothing reads these targets", DIM));
            // the mover's own warning, where it can be seen: it samples one warping component and no other
            case ANOTHER_WINS ->
                into.add(new DebugLine(
                        "  never read: the body's movement reads the motion warping on '" + server.other() + "'", BAD));
            case NO_MOVER -> into.add(new DebugLine("  no mover drives this body — nothing warps toward these", DIM));
        }
    }

    private static void targets(List<Target> server, @Nullable List<WarpTarget> own, List<DebugLine> into) {
        into.add(new DebugLine("Targets", HEADING));
        if (server.isEmpty() && (own == null || own.isEmpty())) {
            into.add(new DebugLine("  none", DIM));
            return;
        }
        Set<String> named = new HashSet<>();
        // the server's first, and this client's under it where it holds it differently — or not at all
        for (Target target : server) {
            named.add(target.name());
            into.add(new DebugLine("  " + target.text(), WHITE));
            if (own == null) {
                continue;
            }
            WarpTarget mine = find(own, target.name());
            if (mine == null) {
                into.add(new DebugLine("    ≠ this client: none of that name yet", MODIFIED));
            } else if (!WarpListing.agreement(mine).equals(target.agreement())) {
                // ⚠️ compared on what has to agree, not on the text: a following target's place is re-read
                // on each side every tick and the reading is a few ticks old (WarpListing.agreement)
                into.add(new DebugLine("    ≠ this client: " + WarpListing.target(mine), MODIFIED));
            }
        }
        if (own != null) {
            for (WarpTarget mine : own) {
                if (!named.contains(mine.name())) {
                    into.add(new DebugLine("  " + mine.name() + ": none on the server", DIM));
                    into.add(new DebugLine("    ≠ this client: " + WarpListing.target(mine), MODIFIED));
                }
            }
        }
    }

    private static void ownTargets(List<WarpTarget> own, List<DebugLine> into) {
        if (own.isEmpty()) {
            into.add(new DebugLine("  none", DIM));
        }
        for (WarpTarget target : own) {
            into.add(new DebugLine("  " + WarpListing.target(target), WHITE));
        }
    }

    @Nullable
    private static WarpTarget find(List<WarpTarget> targets, String name) {
        for (WarpTarget target : targets) {
            if (target.name().equals(name)) {
                return target;
            }
        }
        return null;
    }

    /** Each condition and what the server's last pass made of it — Unreal's {@code "%s - %s"}, TRUE in colour. */
    private static void conditions(List<Condition> conditions, List<DebugLine> into) {
        if (conditions.isEmpty()) {
            return;
        }
        into.add(new DebugLine("Switch-off conditions", HEADING));
        for (Condition condition : conditions) {
            String verdict =
                    switch (condition.verdict()) {
                        case TRUE -> "true";
                        case FALSE -> "false";
                        case INVALID -> "measures nothing — skipped";
                        case NO_ANSWER -> "its entity was not found — skipped";
                        case NOT_JUDGED -> "not judged — no target of that name";
                    };
            int colour =
                    switch (condition.verdict()) {
                        // holding is the condition acting on its target right now
                        case TRUE -> MODIFIED;
                        case FALSE -> WHITE;
                        case INVALID, NO_ANSWER -> BAD;
                        case NOT_JUDGED -> DIM;
                    };
            into.add(new DebugLine("  " + condition.target() + ": " + condition.text() + "  → " + verdict, colour));
        }
    }

    /** One montage's windows: where its playhead is, then each window with its phase while it is inside. */
    private static void play(Play play, List<Target> targets, List<DebugLine> into) {
        String heading = "Windows  " + DebugText.shortId(play.montage());
        if (!Float.isNaN(play.position())) {
            heading += " at " + DebugText.fixed(play.position()) + "s";
        }
        into.add(new DebugLine(heading, HEADING));
        if (play.windows().isEmpty()) {
            into.add(new DebugLine("  no warp windows", DIM));
            return;
        }
        for (Window window : play.windows()) {
            StringBuilder text = new StringBuilder("  ").append(window.text());
            if (!window.target().isEmpty()) {
                text.append(" → ").append(window.target());
            }
            if (window.phase() == null) {
                into.add(new DebugLine(text.toString(), DIM));
                continue;
            }
            text.append("  ").append(window.state());
            int colour = window.phase() == RootMotionModifier.Phase.ACTIVE ? MODIFIED : WHITE;
            if (lostTarget(window, targets)) {
                text.append("  — the body has no target of that name");
                colour = BAD;
            }
            into.add(new DebugLine(text.toString(), colour));
        }
    }

    private static boolean named(List<Target> targets, String name) {
        for (Target target : targets) {
            if (target.name().equals(name)) {
                return true;
            }
        }
        return false;
    }
}
