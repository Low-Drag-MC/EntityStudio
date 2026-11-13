package com.lowdragmc.entitystudio.core.movement;

import java.util.*;
import org.jetbrains.annotations.Nullable;

/**
 * The modes one kind of mover can be in.
 *
 * <p>Per mover kind rather than global: a dragon knowing how to glide should not mean a zombie does. A subclass
 * builds its own table and adds to it — no id budget, no central switch, no edit to this package.
 *
 * <p>Addressed by string id, never by index: a registration-order index would differ between client and server
 * whenever mods load in a different order, and an entity would silently simulate as something else.
 */
public final class ModeTable {

    private final Map<String, MovementMode> modes = new LinkedHashMap<>();
    private final List<MoveTransition> transitions = new ArrayList<>();
    /** The rules each mode brought itself ({@link MovementMode#transitions()}), by mode id. */
    private final Map<String, List<MoveTransition>> brought = new LinkedHashMap<>();
    /** The rules added for a mode id from outside ({@link #transition(String, MoveTransition)}). */
    private final Map<String, List<MoveTransition>> added = new LinkedHashMap<>();
    /** Each mode's rules in evaluation order, brought then added: kept, since the solver asks every slice. */
    private final Map<String, List<MoveTransition>> modeTransitions = new LinkedHashMap<>();

    private String startingMode = MovementModes.FALLING;

    /**
     * Puts a mode on the table with the rules it brings ({@link MovementMode#transitions()}). A mode already under
     * that id is replaced with the rules it brought; rules added for the id from outside stay, being the id's rather
     * than one object's.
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
     * Adds a rule that holds whatever mode is running ({@link MoveTransition}) — the state machine's global
     * transitions, in Unreal's terms. Per table, not global to the game: a dragon knowing that deep water means
     * swimming should not mean a flying sword does. Evaluated in the order added, first match wins, so "being stunned
     * beats being in water" is said by adding the stun rule first.
     */
    public ModeTable transition(MoveTransition transition) {
        transitions.add(transition);
        return this;
    }

    /**
     * Adds a rule that belongs to one mode: asked only while {@code modeId} runs, before the global ones, as Unreal's
     * state machine does. After the rules the mode brought itself, in the order added. The mode need not be on the
     * table yet; its rules wait for it.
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
    @Nullable
    public MovementMode remove(String modeId) {
        MovementMode removed = modes.remove(modeId);
        if (removed != null) {
            brought.remove(modeId);
            combine(modeId);
        }
        return removed;
    }

    /**
     * Every rule that can run on this table — each present mode's, then the global ones — for whatever registers them
     * or gathers their settings. Rules waiting for a mode not on the table are not among them: nothing can ask them.
     * Each rule once however many places it is put in, since one object on two modes is one rule to register.
     */
    public List<MoveTransition> allTransitions() {
        Set<MoveTransition> all = Collections.newSetFromMap(new IdentityHashMap<>());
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
     * The global rules, in evaluation order. A {@link List} rather than an {@code Iterable} because the solver walks
     * it by index every tick for every mover: a for-each would allocate an iterator per entity per tick, the reason
     * {@link MoveSolver.Scratch} exists.
     */
    public List<MoveTransition> transitions() {
        return transitions;
    }

    public ModeTable starting(String id) {
        startingMode = id;
        return this;
    }

    /**
     * Where a fresh mover begins: the first mode registered when the named one is not in this table. The default,
     * {@code es:falling}, is right for anything with legs and wrong for everything else; without the fallback, a table
     * for a mover with no floor that forgets {@link #starting} would point at a mode it does not have, and a mover
     * pointing at one does not move, throw or log.
     */
    public String startingMode() {
        if (modes.containsKey(startingMode)) {
            return startingMode;
        }
        return modes.isEmpty() ? MovementModes.NONE : modes.keySet().iterator().next();
    }

    /**
     * @return the mode, or null when nothing registered that id — which the solver treats as "stay where you are"
     *     rather than throwing: a mount referring to a mode this installation does not have should degrade, not crash
     *     the tick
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
     * Every mode in this table, in registration order ({@link LinkedHashMap}), so the inspector lists a mover's modes
     * the same way every run and a persisted tag is written in a stable order.
     */
    public Iterable<MovementMode> all() {
        return modes.values();
    }
}
