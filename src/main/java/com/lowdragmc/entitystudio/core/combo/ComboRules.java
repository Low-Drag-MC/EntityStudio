package com.lowdragmc.entitystudio.core.combo;

import java.util.List;
import java.util.function.Predicate;
import org.jetbrains.annotations.Nullable;

/**
 * What a press does to a combo (doc 57 §11.3) — worked out from the graph, the move playing and where its montage
 * is, and nothing else, so every side that runs the combo asks the same question of its own playhead.
 *
 * <ul>
 *   <li>Nothing playing: the entry's links for the input, in the graph's order — the first that may be taken starts its
 *       move.</li>
 *   <li>A move playing, a link of its own for the input that may be taken with its window open: the first goes on — at
 *       once past the move's cancel point, at the cancel point before it; at once anywhere for an
 *       {@linkplain ComboLink#immediate immediate} one.</li>
 *   <li>A move playing, the press one of its own keys — one its own links take, or the one the entry starts it
 *       with — and none of its own links taking it now: nothing until every window of its own links has closed and its
 *       cancel point has passed (too soon for the next stage, and not the chain over either — a chain mashed before its
 *       windows opened broke after the second stage); after, what the move says ({@link ComboMove#latePress}): nothing,
 *       the entry's link for it, or the move over again. A link whose requirements the body does not meet counts all the
 *       same — its window is still the move's own; one over the whole move has no window to be past.</li>
 *   <li>A move playing, the press another key: the entry's, starting at the cancel point — a press for another string
 *       during a swing waits for the swing and then follows. Not from a finisher: the next string waits for it to
 *       end.</li>
 * </ul>
 *
 * <p>A link takes a press of its own tag — a key's exactly, a gameplay event's or one under it ({@link #takes},
 * {@link ComboPress#reaches}) — the playing move's own
 * links before the entry's at any depth — and only an input that did what its {@link ComboLink#timing} says: the rules
 * above are a press's. A release or a hold asks less ({@link #decideReleaseOrHold}): the playing move's own links for it
 * with their window open, the entry's for a release while nothing plays, and nothing else — no late press, no other
 * string's start.
 */
public final class ComboRules {

    private ComboRules() {}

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
    public static Decision decide(
            ComboGraph graph,
            @Nullable ComboMove current,
            float position,
            ComboWindows windows,
            @Nullable ComboPress input,
            Predicate<ComboLink> takeable,
            float slack) {
        if (input == null || input.input().isNone()) {
            return Decision.NONE;
        }
        if (input.timing() != ComboTiming.PRESS) {
            return decideReleaseOrHold(graph, current, position, windows, input, takeable, slack);
        }
        if (current == null) {
            ComboLink entry = firstTakeable(graph.linksFrom(null), input, takeable);
            return entry == null ? Decision.NONE : new Decision(Kind.NOW, entry);
        }
        float cancel = windows.cancelPoint(current.cancelPointName());
        // its own links for the press: one that may be taken, its window open, goes on; it is past them once the last
        // of their windows has closed, and never before its cancel point
        boolean own = false;
        float pastFrom = cancel;
        for (ComboLink link : graph.linksFrom(current.id())) {
            if (!takes(link, input)) {
                continue;
            }
            own = true;
            if (takeable.test(link) && windows.isOpen(link.window(), position, slack)) {
                return at(cancel, position, link);
            }
            if (link.window().isEmpty()) {
                continue; // over the whole move: no window to be past
            }
            List<ComboWindows.Window> named = windows.named(link.window());
            if (named.isEmpty()) {
                // a window the montage has not got (yet, or any more): one that never closes — a way drawn before its
                // window was would otherwise act on every press
                pastFrom = Float.MAX_VALUE;
            }
            for (ComboWindows.Window window : named) {
                pastFrom = Math.max(pastFrom, window.end());
            }
        }
        if (!own && !startsFromEntry(graph, current, input)) {
            // another string's press: the entry's, at the cancel point — not from a finisher
            if (current.finisher()) {
                return Decision.NONE;
            }
            ComboLink entry = firstTakeable(graph.linksFrom(null), input, takeable);
            return entry == null ? Decision.NONE : at(cancel, position, entry);
        }
        // its own key, no link of its own taking it now: before its windows have all closed, or its cancel point,
        // nothing
        if (position + slack < pastFrom) {
            return Decision.NONE;
        }
        return switch (current.latePress()) {
            case NOTHING -> Decision.NONE;
            case ENTRY -> {
                ComboLink entry = current.finisher() ? null : firstTakeable(graph.linksFrom(null), input, takeable);
                yield entry == null ? Decision.NONE : at(cancel, position, entry);
            }
            case SELF -> {
                ComboLink self = graph.selfLink(current.id());
                yield takeable.test(self) ? at(cancel, position, self) : Decision.NONE;
            }
        };
    }

    /**
     * A release or a hold: the playing move's first own link for it that may be taken with its window open — at once
     * past the cancel point, at it before; while nothing plays, the entry's first for a release. A hold from nothing is
     * a press, so it starts nothing.
     */
    private static Decision decideReleaseOrHold(
            ComboGraph graph,
            @Nullable ComboMove current,
            float position,
            ComboWindows windows,
            ComboPress input,
            Predicate<ComboLink> takeable,
            float slack) {
        if (current == null) {
            if (input.timing() == ComboTiming.HOLD) {
                return Decision.NONE;
            }
            ComboLink entry = firstTakeable(graph.linksFrom(null), input, takeable);
            return entry == null ? Decision.NONE : new Decision(Kind.NOW, entry);
        }
        float cancel = windows.cancelPoint(current.cancelPointName());
        for (ComboLink link : graph.linksFrom(current.id())) {
            if (takes(link, input) && takeable.test(link) && windows.isOpen(link.window(), position, slack)) {
                return at(cancel, position, link);
            }
        }
        return Decision.NONE;
    }

    /** Whether the entry starts {@code move} with a press of {@code input} — which makes it one of the move's own keys. */
    private static boolean startsFromEntry(ComboGraph graph, ComboMove move, ComboPress input) {
        for (ComboLink link : graph.linksFrom(null)) {
            if (link.to().equals(move.id()) && takes(link, input)) {
                return true;
            }
        }
        return false;
    }

    /** Now past the move's cancel point, or for an immediate link; at the cancel point before it. */
    private static Decision at(float cancel, float position, ComboLink link) {
        return new Decision(link.immediate() || position >= cancel ? Kind.NOW : Kind.AT_CANCEL, link);
    }

    @Nullable
    private static ComboLink firstTakeable(List<ComboLink> links, ComboPress input, Predicate<ComboLink> takeable) {
        for (ComboLink link : links) {
            if (takes(link, input) && takeable.test(link)) {
                return link;
            }
        }
        return null;
    }

    /**
     * Whether {@code input} is one the link takes: its own tag — or, for a gameplay event, one under it, as a trigger on
     * a tag starts its ability for an event under it ({@link ComboPress#reaches}) — done as the link's timing says, and
     * for a release held at least as long as the link asks.
     */
    public static boolean takes(ComboLink link, ComboPress input) {
        return link.timing() == input.timing()
                && !link.input().isNone()
                && input.reaches(link.input())
                && (input.timing() != ComboTiming.RELEASE || input.heldSeconds() >= link.minHeldSeconds());
    }
}
