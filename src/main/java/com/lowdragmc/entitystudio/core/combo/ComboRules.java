package com.lowdragmc.entitystudio.core.combo;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Predicate;

/**
 * <b>What a press does to a combo</b> (doc 57 §11.3) — worked out from the graph, the move playing and where its montage
 * is, and nothing else, so every side that runs the combo asks the same question of its own playhead.
 *
 * <ul>
 *   <li>Nothing playing: the entry's links for the input, in the graph's order — the first that may be taken starts its
 *       move.</li>
 *   <li>A move playing, with links of its own for the input that may be taken: the first whose window is open goes on —
 *       at once past the move's cancel point, at the cancel point before it; at once anywhere for an
 *       {@linkplain ComboLink#immediate immediate} one. A press <b>before the last of their windows has closed</b> —
 *       before them, or between two — does nothing: too soon for the next stage, and not the chain over either (a chain
 *       mashed before its windows opened broke after the second stage). A press <b>later</b> than all of them goes on
 *       from the entry's, as below — the chain is over, and a tap starts it again, with no way drawn back to its first
 *       stage.</li>
 *   <li>A move playing, with no link of its own for the input that may be taken now: the entry's, starting at the cancel
 *       point — a press for another string during a swing waits for the swing and then follows. Not from a finisher: the
 *       next string waits for it to end.</li>
 * </ul>
 *
 * <p>A link takes a press of its own tag or of one under it ({@link #takes}), as a trigger does — the playing move's own
 * links before the entry's at any depth.
 */
public final class ComboRules {

    private ComboRules() {
    }

    /** What the press does: nothing, go on now, or go on at the playing move's cancel point. */
    public enum Kind {
        NONE,
        NOW,
        AT_CANCEL
    }

    /** The answer: how, and along which link. */
    public record Decision(Kind kind, @Nullable ComboLink link) {

        public static final Decision NONE = new Decision(Kind.NONE, null);

        public boolean goesOn() {
            return kind != Kind.NONE;
        }
    }

    /**
     * @param current  the move playing, or null
     * @param position where its montage is, seconds
     * @param windows  its montage's combo windows and cancel point
     * @param takeable whether a link may be taken — what the body holds meets its requirements and its move is off
     *                 cooldown
     * @param slack    how far outside a window a press still counts — a server's allowance for a client whose playhead
     *                 runs ahead of its own; 0 where the press was made
     */
    public static Decision decide(ComboGraph graph, @Nullable ComboMove current, float position, ComboWindows windows,
                                  GameplayTag input, Predicate<ComboLink> takeable, float slack) {
        if (input == null || input.isNone()) {
            return Decision.NONE;
        }
        if (current == null) {
            ComboLink entry = firstTakeable(graph.linksFrom(null), input, takeable);
            return entry == null ? Decision.NONE : new Decision(Kind.NOW, entry);
        }
        float cancel = windows.cancelPoint(current.cancelPointName());
        // its own links for the press that may be taken: one open goes on; before the last of their windows has closed,
        // nothing; after, the entry's
        boolean own = false;
        float latest = -Float.MAX_VALUE;
        for (ComboLink link : graph.linksFrom(current.id())) {
            if (!takes(link, input) || !takeable.test(link)) {
                continue;
            }
            if (windows.isOpen(link.window(), position, slack)) {
                return at(cancel, position, link);
            }
            own = true;
            List<ComboWindows.Window> named = windows.named(link.window());
            if (named.isEmpty()) {
                // ⚠️ a window the montage has not got (yet, or any more): one that never closes, not the chain over — a
                // way drawn before its window was would restart the move on every press
                latest = Float.MAX_VALUE;
            }
            for (ComboWindows.Window window : named) {
                latest = Math.max(latest, window.end());
            }
        }
        if (own && position + slack < latest) {
            return Decision.NONE;   // before them, or between two of them: not the chain over yet
        }
        if (current.finisher()) {
            return Decision.NONE;
        }
        ComboLink entry = firstTakeable(graph.linksFrom(null), input, takeable);
        return entry == null ? Decision.NONE : at(cancel, position, entry);
    }

    /** Now past the move's cancel point, or for an immediate link; at the cancel point before it. */
    private static Decision at(float cancel, float position, ComboLink link) {
        return new Decision(link.immediate() || position >= cancel ? Kind.NOW : Kind.AT_CANCEL, link);
    }

    @Nullable
    private static ComboLink firstTakeable(List<ComboLink> links, GameplayTag input, Predicate<ComboLink> takeable) {
        for (ComboLink link : links) {
            if (takes(link, input) && takeable.test(link)) {
                return link;
            }
        }
        return null;
    }

    /**
     * Whether a press sent as {@code input} is one the link takes: its own tag, or one under it — as a trigger on a tag
     * starts its ability for an event under it.
     */
    public static boolean takes(ComboLink link, GameplayTag input) {
        return !link.input().isNone() && input.matches(link.input());
    }
}
