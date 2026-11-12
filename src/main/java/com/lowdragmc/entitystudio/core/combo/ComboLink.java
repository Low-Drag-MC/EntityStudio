package com.lowdragmc.entitystudio.core.combo;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * <b>One way on from a move</b> — an arrow of a combo graph (doc 57 §11.3): pressed {@link #input} while its move's
 * {@link #window} is open, and with what the body holds meeting {@link #requirements}, the combo goes on to {@link #to}.
 * From no move — the graph's entry — it says what a press starts while nothing is playing.
 *
 * <p>The input is the gameplay event the press sends — the input context's, as before ({@code event.snow.light}). A
 * move's links for one input are tried in the graph's order; the first whose requirements are met and whose move is
 * off cooldown is the one taken.
 */
public final class ComboLink {

    private UUID id;

    @Nullable
    private UUID from;

    private UUID to;
    private GameplayTag input = GameplayTag.NONE;
    private String window = "";
    private GameplayTagRequirements requirements = new GameplayTagRequirements();
    private boolean immediate;

    public ComboLink(UUID id, @Nullable UUID from, UUID to) {
        this.id = id;
        this.from = from;
        this.to = to;
    }

    public ComboLink(@Nullable UUID from, UUID to) {
        this(UUID.randomUUID(), from, to);
    }

    public UUID id() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    /** The move it goes on from; null for the graph's entry. */
    @Nullable
    public UUID from() {
        return from;
    }

    public void setFrom(@Nullable UUID from) {
        this.from = from;
    }

    /** Whether it is one of the entry's — what a press starts while nothing is playing. */
    public boolean isEntry() {
        return from == null;
    }

    public UUID to() {
        return to;
    }

    public void setTo(UUID to) {
        this.to = to;
    }

    /** The gameplay event the press sends. */
    public GameplayTag input() {
        return input;
    }

    public ComboLink setInput(@Nullable GameplayTag input) {
        this.input = input == null ? GameplayTag.NONE : input;
        return this;
    }

    /**
     * The combo window on its move's montage a press has to come in, by name; empty for the whole of the move. Not asked
     * of an entry link: the entry has no montage.
     */
    public String window() {
        return window;
    }

    public ComboLink setWindow(@Nullable String window) {
        this.window = window == null ? "" : window;
        return this;
    }

    /** What the body must and must not hold for this way to be taken — hot blood, a parry just made. */
    public GameplayTagRequirements requirements() {
        return requirements;
    }

    public ComboLink setRequirements(@Nullable GameplayTagRequirements requirements) {
        this.requirements = requirements == null ? new GameplayTagRequirements() : requirements;
        return this;
    }

    /**
     * <b>Immediate</b>: taken, it goes on at once — cutting its move wherever it is, not waiting for its cancel point. A
     * move that is itself a way out of another (the frost night slash out of the charge's wind-up).
     */
    public boolean immediate() {
        return immediate;
    }

    public ComboLink setImmediate(boolean immediate) {
        this.immediate = immediate;
        return this;
    }
}
