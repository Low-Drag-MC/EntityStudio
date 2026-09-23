package com.lowdragmc.entitystudio.core.movement;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The modes one kind of mover can be in.
 *
 * <p>Per mover-kind rather than global: a dragon knowing how to glide should not mean a zombie does.
 * A subclass builds its own table and adds to it, which is the whole extension story — no id
 * budget, no central switch, and no edit to this package.
 *
 * <p>Addressed by string id, never by index: a registration-order index would differ between client
 * and server whenever mods load in a different order, and the failure would be an entity silently
 * simulating as something else.
 */
public final class ModeTable {

    private final Map<String, MovementMode> modes = new LinkedHashMap<>();
    private final List<MoveTransition> transitions = new ArrayList<>();
    /** The rules each mode brought itself ({@link MovementMode#transitions()}), by mode id. */
    private final Map<String, List<MoveTransition>> brought = new LinkedHashMap<>();
    /** The rules added for a mode id from outside ({@link #transition(String, MoveTransition)}). */
    private final Map<String, List<MoveTransition>> added = new LinkedHashMap<>();
    /**
     * Each mode's rules in evaluation order — brought, then added. Kept rather than concatenated
     * on demand because the solver asks every slice of every tick.
     */
    private final Map<String, List<MoveTransition>> modeTransitions = new LinkedHashMap<>();
    private String startingMode = MovementModes.FALLING;

    /**
     * Puts a mode on the table, with the rules it brings ({@link MovementMode#transitions()}). A
     * mode already under that id is replaced, with the rules it brought; rules added for the id
     * from outside stay, since they were added for the id rather than for one object.
     */
    public ModeTable put(MovementMode mode) {
        modes.put(mode.id(), mode);
        brought.put(mode.id(), List.copyOf(mode.transitions()));
        combine(mode.id());
        return this;
    }

    private void combine(String modeId) {
        List<MoveTransition> all = new ArrayList<>(brought.getOrDefault(modeId, List.of()));
        all.addAll(added.getOrDefault(modeId, List.of()));
        modeTransitions.put(modeId, all);
    }

    /**
     * Adds a rule that holds whatever mode is running — see {@link MoveTransition}. The state
     * machine's global transitions, in Unreal's terms.
     *
     * <p>Per table, not global to the game: a dragon knowing that deep water means swimming should
     * not mean a flying sword does. Evaluated in the order added, first match wins, so a mover that
     * needs "being stunned beats being in water" says so by adding the stun rule first.
     */
    public ModeTable transition(MoveTransition transition) {
        transitions.add(transition);
        return this;
    }

    /**
     * Adds a rule that belongs to one mode — asked only while {@code modeId} runs, and before the
     * global ones ({@code MovementModeStateMachine.cpp:408-423}). After the rules the mode brought
     * itself, in the order added. The mode need not be on the table yet; its rules wait for it.
     */
    public ModeTable transition(String modeId, MoveTransition transition) {
        added.computeIfAbsent(modeId, id -> new ArrayList<>()).add(transition);
        combine(modeId);
        return this;
    }

    /** {@code modeId}'s own rules, in evaluation order — empty when it has none. */
    public List<MoveTransition> transitionsOf(String modeId) {
        List<MoveTransition> own = modeTransitions.get(modeId);
        return own == null ? List.of() : own;
    }

    /**
     * Takes a mode off the table, with the rules it brought. Rules added for the id stay, for a mode
     * put back under it — the same reason {@link #put} keeps them.
     *
     * @return the mode, or null when there was none of that id
     */
    @org.jetbrains.annotations.Nullable
    public MovementMode remove(String modeId) {
        MovementMode removed = modes.remove(modeId);
        if (removed != null) {
            brought.remove(modeId);
            combine(modeId);
        }
        return removed;
    }

    /**
     * Every rule that can run on this table — each present mode's, then the global ones — for
     * whatever registers them or gathers their settings. Rules waiting for a mode that is not on
     * the table are not among them: nothing can ask them.
     *
     * <p>Each rule once, however many places it is put in: this is the set a rule is registered by,
     * and one object put on two modes is one rule to register.
     */
    public List<MoveTransition> allTransitions() {
        java.util.Set<MoveTransition> all =
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        List<MoveTransition> ordered = new ArrayList<>();
        for (String id : modes.keySet()) {
            for (MoveTransition rule : transitionsOf(id)) {
                if (all.add(rule)) {
                    ordered.add(rule);
                }
            }
        }
        for (MoveTransition rule : transitions) {
            if (all.add(rule)) {
                ordered.add(rule);
            }
        }
        return ordered;
    }

    /**
     * The rules, in evaluation order.
     *
     * <p>A {@link List} rather than an {@code Iterable} because the solver walks it by index every
     * tick for every mover: a for-each here would allocate an iterator twenty times a second per
     * entity, which is the same reason {@link MoveSolver.Scratch} exists.
     */
    public List<MoveTransition> transitions() {
        return transitions;
    }

    public ModeTable starting(String id) {
        startingMode = id;
        return this;
    }

    /**
     * Where a fresh mover begins.
     *
     * <p>Falls back to the first mode registered when the named one is not in this table. The
     * default is {@code es:falling}, which is right for anything with legs and wrong for everything
     * else, so a table that forgets {@link #starting} would otherwise point at a mode it does not
     * have — and a mover pointing at a mode it does not have does not move, does not throw and does
     * not log. That was survivable while only the character level built tables; it stopped being so
     * when the level below opened {@code buildModes} to movers with no floor.
     */
    public String startingMode() {
        if (modes.containsKey(startingMode)) {
            return startingMode;
        }
        return modes.isEmpty() ? MovementModes.NONE : modes.keySet().iterator().next();
    }

    /**
     * @return the mode, or null when nothing registered that id — which the solver treats as "stay
     *         where you are" rather than throwing, because a mount referring to a mode this
     *         installation does not have should degrade, not crash the tick
     */
    public MovementMode get(String id) {
        return modes.get(id);
    }

    public boolean has(String id) {
        return modes.containsKey(id);
    }

    public Iterable<String> ids() {
        return modes.keySet();
    }

    /**
     * Every mode in this table, in registration order.
     *
     * <p>Insertion-ordered ({@link LinkedHashMap}) so the inspector lists a mover's modes the same
     * way twice and so a persisted tag is written in a stable order — a table iterated by hash would
     * reorder inspector rows between runs for no reason the author could see.
     */
    public Iterable<MovementMode> all() {
        return modes.values();
    }

    public int size() {
        return modes.size();
    }
}
