package com.lowdragmc.entitystudio.core.combo;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * <b>A character's combo graph</b> (doc 57 §11) — every move it has ({@link ComboMove}) and every way from one to the next
 * ({@link ComboLink}), the entry's included: one graph for the whole move set, run by one ability, so a string that goes
 * on into another (the queen's double slash into the third light attack) is one arrow, not a jump between graphs.
 *
 * <p>What used to be a combo table of tags — each stage an ability, the next requiring a tag the last one's montage held —
 * is this, read off the arrows.
 *
 * <p>⚠️ Ours: Unreal's Gameplay Ability System has no combo system (doc 33 §34); third-party ones (Combo Graph) put a graph
 * in an ability the same way.
 */
public final class ComboGraph {

    private final List<ComboMove> moves = new ArrayList<>();
    private final List<ComboLink> links = new ArrayList<>();
    private float entryX;
    private float entryY;

    public List<ComboMove> moves() {
        return Collections.unmodifiableList(moves);
    }

    /** The links in the graph's order — the order a move's links for one input are tried in. */
    public List<ComboLink> links() {
        return Collections.unmodifiableList(links);
    }

    public ComboMove addMove(ComboMove move) {
        moves.add(move);
        return move;
    }

    /** Takes the move out, with every link to or from it. */
    public void removeMove(UUID id) {
        moves.removeIf(move -> move.id().equals(id));
        links.removeIf(link -> id.equals(link.from()) || link.to().equals(id));
    }

    public ComboLink addLink(ComboLink link) {
        links.add(link);
        return link;
    }

    public void removeLink(UUID id) {
        links.removeIf(link -> link.id().equals(id));
    }

    /** Puts {@code link} at {@code index} of the graph's order — where it is tried among its move's for its input. */
    public void moveLink(UUID id, int index) {
        ComboLink link = link(id);
        if (link == null) {
            return;
        }
        links.remove(link);
        links.add(Math.max(0, Math.min(index, links.size())), link);
    }

    @Nullable
    public ComboMove move(@Nullable UUID id) {
        if (id == null) {
            return null;
        }
        for (ComboMove move : moves) {
            if (move.id().equals(id)) {
                return move;
            }
        }
        return null;
    }

    /** The first move by this name, or null. */
    @Nullable
    public ComboMove moveNamed(@Nullable String name) {
        if (name == null) {
            return null;
        }
        for (ComboMove move : moves) {
            if (move.name().equals(name)) {
                return move;
            }
        }
        return null;
    }

    @Nullable
    public ComboLink link(@Nullable UUID id) {
        if (id == null) {
            return null;
        }
        for (ComboLink link : links) {
            if (link.id().equals(id)) {
                return link;
            }
        }
        return null;
    }

    /** The links on from {@code from} — the entry's for null — in the graph's order. */
    public List<ComboLink> linksFrom(@Nullable UUID from) {
        List<ComboLink> out = new ArrayList<>();
        for (ComboLink link : links) {
            if (from == null ? link.isEntry() : from.equals(link.from())) {
                out.add(link);
            }
        }
        return out;
    }

    /**
     * Every input a link takes — what the ability running the graph answers to: a press of one starts it from the entry,
     * or tells the run that is going.
     */
    public Set<GameplayTag> inputs() {
        Set<GameplayTag> out = new LinkedHashSet<>();
        for (ComboLink link : links) {
            if (!link.input().isNone()) {
                out.add(link.input());
            }
        }
        return out;
    }

    /** Where the entry's box is on the editor's canvas. */
    public float entryX() {
        return entryX;
    }

    public float entryY() {
        return entryY;
    }

    public void setEntryPosition(float x, float y) {
        this.entryX = x;
        this.entryY = y;
    }
}
