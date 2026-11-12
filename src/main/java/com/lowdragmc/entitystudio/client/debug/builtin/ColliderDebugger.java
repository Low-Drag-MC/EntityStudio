package com.lowdragmc.entitystudio.client.debug.builtin;

import static com.lowdragmc.entitystudio.client.debug.DebugLine.BAD;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.DIM;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.HEADING;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.MODIFIED;
import static com.lowdragmc.entitystudio.client.debug.DebugLine.WHITE;

import com.lowdragmc.entitystudio.client.debug.ComponentDebugger;
import com.lowdragmc.entitystudio.client.debug.DebugContext;
import com.lowdragmc.entitystudio.client.debug.DebugLine;
import com.lowdragmc.entitystudio.core.debug.ColliderDebugSnapshot;
import com.lowdragmc.entitystudio.core.debug.ColliderDebugSnapshot.Other;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.ColliderReading;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Every collider's section</b> — the drawing half of Unreal's {@code showdebug collision}
 * ({@code Actor.cpp:3603-3634}: a primitive's collision, then "Overlapping …" or "nothing"); the server's half is
 * {@link ColliderReading}, and {@link ColliderDebugSnapshot} is what crosses.
 *
 * <p>⚠️ <b>Two copies, compared.</b> A collider runs on both sides and nothing of it is replicated, and the
 * server's overlaps are the ones gameplay acts on. So the section says the server's reading and takes the same
 * reading of this client's own copy beside it: a fact both copies agree on is said once, and one they do not is
 * said twice — the server's as it would be said alone, then this client's under it as {@code ≠ this client: …}
 * in {@link DebugLine#MODIFIED}, the way every debugger here sets two copies side by side. "In the world here, no
 * pose for its bone on the server" is the one a dedicated server shows every day.
 *
 * <p>⚠️ The server's reading is a few ticks old when it is drawn (it is taken every
 * {@code DebugNetwork.PERIOD_TICKS} ticks and then sent), and this client's copy is read the frame it is drawn. So
 * a pair opening or closing — a mob walking into a trigger — is marked for a moment while the reading catches up;
 * a mark that <b>stays</b> is the two copies really disagreeing. Overlaps are compared by what was met, never by
 * name (a dedicated server names a vanilla mob in its own language), and when the last overlap began is the
 * server's alone, never compared.
 *
 * <p>⚠️ <b>{@code F3 + E} gets one line</b> ({@link #describeBrief}): a boss carries a dozen of these, and a card
 * of the whole section each would bury the screen. The window has the rest. This client's copy is read for it
 * with {@link ColliderReading#brief} — counts, no lists, no names — since it is read every frame for each.
 *
 * <p>No {@link #overlaySide()} of its own, so the default — left, with the ability system whose hits these
 * volumes take. A collider's one line needs none of the room the mover's card has on the right, and having no
 * opinion leaves the choice to a debugger a mod registers on a subclass of its own.
 */
public final class ColliderDebugger implements ComponentDebugger<ColliderComponent> {

    public static final ColliderDebugger INSTANCE = new ColliderDebugger();

    /** How many of a list are named in the window before the rest is a count. */
    static final int NAMED = 8;

    private ColliderDebugger() {}

    @Override
    public String titleKey() {
        return "es.debugger.section.collider";
    }

    @Override
    public void describe(DebugContext<ColliderComponent> context, List<DebugLine> into) {
        ColliderComponent local = context.local();
        // this client's copy, read the way the server reads its own — the same function, so a fact can only come
        // out different where the copies are
        lines(context.reading(ColliderReading.INSTANCE), local == null ? null : ColliderReading.of(local), into);
    }

    @Override
    public void describeBrief(DebugContext<ColliderComponent> context, List<DebugLine> into) {
        ColliderComponent local = context.local();
        // ⚠️ the counts alone: every frame, for every collider on the body — no list, no name, no sort
        brief(context.reading(ColliderReading.INSTANCE), local == null ? null : ColliderReading.brief(local), into);
    }

    // ------------------------------------------------------------------------------------ the window

    /**
     * The window's lines, from the server's reading and this client's — what {@link #describe} says, callable without
     * a context. Either may be missing: no server reading yet (the surface says it is waiting) shows this client's
     * alone, unmarked.
     */
    public static void lines(
            @Nullable ColliderDebugSnapshot server, @Nullable ColliderDebugSnapshot client, List<DebugLine> into) {
        ColliderDebugSnapshot shown = server != null ? server : client;
        if (shown == null) {
            return;
        }
        // set beside the server's only when there is a server's to set it beside
        ColliderDebugSnapshot other = server != null ? client : null;
        fact(shown, other, ColliderDebugger::heading, null, "nothing", into);
        fact(shown, other, ColliderDebugger::shape, null, "nothing", into);
        fact(shown, other, ColliderDebugger::collision, null, "nothing", into);
        fact(shown, other, ColliderDebugger::world, null, "nothing", into);
        fact(shown, other, ColliderDebugger::overlaps, ColliderDebugger::sameOverlaps, "nothing", into);
        fact(shown, other, ColliderDebugger::ignoring, ColliderDebugger::sameIgnoring, "ignoring nothing", into);
        // ⚠️ the server's alone, never compared: two clocks a tick or two apart would mark it every time
        if (shown.beganAgo() >= 0) {
            into.add(new DebugLine(
                    "  last overlap began " + shown.beganAgo() + (shown.beganAgo() == 1 ? " tick" : " ticks") + " ago",
                    DIM));
        }
    }

    /**
     * One fact: once when the two copies agree; when they do not, the server's as it would be said alone and then
     * this client's under it, {@code ≠ this client: …}, a step further in.
     *
     * @param same how to tell they agree; null for "they say the same text"
     * @param none what a side that says nothing of the fact says when it has to be set beside the other
     */
    private static void fact(
            ColliderDebugSnapshot server,
            @Nullable ColliderDebugSnapshot client,
            Function<ColliderDebugSnapshot, List<DebugLine>> say,
            @Nullable BiPredicate<ColliderDebugSnapshot, ColliderDebugSnapshot> same,
            String none,
            List<DebugLine> into) {
        List<DebugLine> servers = say.apply(server);
        if (client == null) {
            into.addAll(servers);
            return;
        }
        List<DebugLine> clients = say.apply(client);
        if (same != null ? same.test(server, client) : text(servers).equals(text(clients))) {
            into.addAll(servers);
            return;
        }
        if (servers.isEmpty()) {
            into.add(new DebugLine("  " + none, DIM));
        } else {
            into.addAll(servers);
        }
        String under = " ".repeat(servers.isEmpty() ? 4 : indent(servers.getFirst()) + 2);
        if (clients.isEmpty()) {
            into.add(new DebugLine(under + "≠ this client: " + none, MODIFIED));
            return;
        }
        into.add(new DebugLine(
                under + "≠ this client: " + clients.getFirst().text().strip(), MODIFIED));
        for (int i = 1; i < clients.size(); i++) {
            into.add(new DebugLine("  " + clients.get(i).text(), MODIFIED));
        }
    }

    private static int indent(DebugLine line) {
        String text = line.text();
        int spaces = 0;
        while (spaces < text.length() && text.charAt(spaces) == ' ') {
            spaces++;
        }
        return spaces;
    }

    private static String text(List<DebugLine> lines) {
        StringBuilder text = new StringBuilder();
        for (DebugLine line : lines) {
            text.append(line.text()).append('\n');
        }
        return text.toString();
    }

    /** {@code Profile  es:hurt_box  type es:hurt  bone hand_r} — {@code custom} once it was edited. */
    private static List<DebugLine> heading(ColliderDebugSnapshot s) {
        String text = "Profile  " + s.profile() + "  type " + s.objectType();
        if (!s.bone().isEmpty()) {
            text += "  bone " + s.bone();
        }
        return List.of(new DebugLine(text, HEADING));
    }

    /**
     * Its shape at the size it was last placed — Unreal's {@code showdebug collision} gives the size too. A bone
     * scaled on this client and not posed on the server makes this one of the facts that differ.
     */
    private static List<DebugLine> shape(ColliderDebugSnapshot s) {
        return List.of(new DebugLine("  " + s.shape(), DIM));
    }

    /**
     * On or off, and the leases: "on because an attack window borrows it" is a different answer from "on", and
     * "off although borrowed" — a write overruling the leases — is the one nothing else would say.
     */
    private static List<DebugLine> collision(ColliderDebugSnapshot s) {
        StringBuilder text = new StringBuilder("  collision ").append(s.on() ? "on" : "off");
        int colour = s.on() ? WHITE : DIM;
        if (s.leases() > 0) {
            text.append(" — borrowed ×").append(s.leases());
            if (overruled(s)) {
                text.append(", overruled: the switch was written off meanwhile");
                colour = MODIFIED;
            } else if (!s.switchedOn()) {
                text.append(" (switch off)");
                colour = MODIFIED;
            }
        }
        return List.of(new DebugLine(text.toString(), colour));
    }

    /** Off although borrowed: the switch was written off while the leases were open, which wins over them. */
    private static boolean overruled(ColliderDebugSnapshot s) {
        return s.leases() > 0 && s.overridden() && !s.switchedOn();
    }

    /** In the world, or why not — bad only while it is on: a volume switched off is meant to be out. */
    private static List<DebugLine> world(ColliderDebugSnapshot s) {
        if (s.inWorld()) {
            // the last lease returned leaves it in until its next placement, not at once (returnLease)
            return List.of(
                    s.on()
                            ? new DebugLine("  in world", WHITE)
                            : new DebugLine("  in world until its next placement", DIM));
        }
        return List.of(new DebugLine("  out of world: " + s.outOfWorld(), s.on() ? BAD : DIM));
    }

    /** Unreal's "Overlapping …" / "nothing", with the reason it is noticing nothing when it is not. */
    private static List<DebugLine> overlaps(ColliderDebugSnapshot s) {
        if (!s.overlapEvents()) {
            return List.of(new DebugLine("  overlap events off", DIM));
        }
        if (!s.noticing()) {
            return List.of(new DebugLine("  overlap events on, noticing nothing: " + whyNotNoticing(s), DIM));
        }
        if (s.overlapCount() == 0) {
            return List.of(new DebugLine("  overlapping nothing", DIM));
        }
        List<DebugLine> lines = new ArrayList<>();
        lines.add(new DebugLine("  overlapping " + s.overlapCount(), WHITE));
        int named = Math.min(NAMED, s.overlaps().size());
        for (int i = 0; i < named; i++) {
            lines.add(new DebugLine("    " + name(s.overlaps().get(i)), WHITE));
        }
        if (s.overlapCount() > named) {
            lines.add(new DebugLine("    … " + (s.overlapCount() - named) + " more", DIM));
        }
        return lines;
    }

    private static String whyNotNoticing(ColliderDebugSnapshot s) {
        if (!s.on()) {
            return "it is off";
        }
        return s.inWorld() ? "its body takes no part" : "it is out of the world";
    }

    /** Ignore Actor / Component When Moving, on one line — nothing at all when it ignores nothing. */
    private static List<DebugLine> ignoring(ColliderDebugSnapshot s) {
        if (s.ignoredCount() == 0) {
            return List.of();
        }
        return List.of(new DebugLine("  ignoring " + names(s.ignored(), s.ignoredCount()), DIM));
    }

    /** ⚠️ By what was met, never by name: a dedicated server names a vanilla mob in its language, not ours. */
    private static boolean sameOverlaps(ColliderDebugSnapshot a, ColliderDebugSnapshot b) {
        return a.overlapEvents() == b.overlapEvents()
                && a.noticing() == b.noticing()
                && a.overlapCount() == b.overlapCount()
                && same(a.overlaps(), b.overlaps());
    }

    private static boolean sameIgnoring(ColliderDebugSnapshot a, ColliderDebugSnapshot b) {
        return a.ignoredCount() == b.ignoredCount() && same(a.ignored(), b.ignored());
    }

    private static boolean same(List<Other> a, List<Other> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (!a.get(i).sameAs(b.get(i))) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------------------------ F3 + E

    /**
     * {@code F3 + E}'s line — what {@link #describeBrief} says: {@code es:hurt_box · on · 2 overlaps}, {@code off}, or
     * on and out of the world with the reason — with this client's state after it, {@code ≠ this client: …}, when
     * the two copies disagree.
     *
     * @param client this client's copy — a {@link ColliderReading#brief} is enough: only the counts are read
     */
    public static void brief(
            @Nullable ColliderDebugSnapshot server, @Nullable ColliderDebugSnapshot client, List<DebugLine> into) {
        ColliderDebugSnapshot shown = server != null ? server : client;
        if (shown == null) {
            return;
        }
        String state = state(shown);
        String text = "  " + shown.profile() + " · " + state;
        // the window's colours: off is quiet unless a write overrules a borrow, on and out of the world is bad
        int colour;
        if (!shown.on()) {
            colour = overruled(shown) ? MODIFIED : DIM;
        } else if (!shown.inWorld()) {
            colour = BAD;
        } else {
            colour = shown.borrowed() ? MODIFIED : WHITE;
        }
        if (server != null && client != null) {
            String clients = state(client);
            if (!clients.equals(state)) {
                text += "  ≠ this client: " + clients;
                colour = colour == BAD ? BAD : MODIFIED;
            }
        }
        into.add(new DebugLine(text, colour));
    }

    private static String state(ColliderDebugSnapshot s) {
        if (!s.on()) {
            return overruled(s) ? "off (borrowed ×" + s.leases() + ", overruled)" : "off";
        }
        String on = s.borrowed() ? "borrowed ×" + s.leases() : "on";
        if (!s.inWorld()) {
            return on + ", out of world: " + s.outOfWorld();
        }
        if (!s.noticing()) {
            return on;
        }
        return on + " · " + s.overlapCount() + (s.overlapCount() == 1 ? " overlap" : " overlaps");
    }

    // ------------------------------------------------------------------------------------ names

    /** {@code Zombie #12}, {@code Rex #40 › blade}; a volume riding no entity by its part alone. */
    static String name(Other other) {
        String part = other.part();
        if (other.entityId() < 0) {
            return part.isEmpty() ? "(nothing)" : part;
        }
        String body = other.entity() + " #" + other.entityId();
        return part.isEmpty() ? body : body + " › " + part;
    }

    /** The first {@link #NAMED} of a list, and how many more there are. */
    private static String names(List<Other> listed, int count) {
        StringBuilder text = new StringBuilder();
        int named = Math.min(NAMED, listed.size());
        for (int i = 0; i < named; i++) {
            text.append(i == 0 ? "" : ", ").append(name(listed.get(i)));
        }
        if (count > named) {
            text.append(" … ").append(count - named).append(" more");
        }
        return text.toString();
    }
}
