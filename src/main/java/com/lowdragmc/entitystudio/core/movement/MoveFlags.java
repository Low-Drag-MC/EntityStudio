package com.lowdragmc.entitystudio.core.movement;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The discrete half of a movement intent — "jump is held", "sprint is wanted".
 *
 * <p>A bit field rather than booleans on {@link MoveInput} because the whole input has to be
 * comparable, copyable and eventually sendable in one piece, and because a third party adding a
 * mode needs somewhere to put its own bit without editing this file. Unreal's equivalent is
 * {@code FSavedMove_Character::GetCompressedFlags}, which famously has <b>four</b> spare bits and is
 * one of the most-complained-about limits in the engine; there are 16 here and the field is an
 * {@code int}, not a byte, so running out is not a design people have to plan around.
 */
public final class MoveFlags {

    public static final int NONE = 0;

    /** Held, not pressed: the solver decides when a held jump becomes a jump. */
    public static final int JUMP = 1;
    public static final int SNEAK = 1 << 1;
    public static final int SPRINT = 1 << 2;
    /** Swim/fly downward — the vertical counterpart of {@link #JUMP}. */
    public static final int DESCEND = 1 << 3;

    /**
     * "The orientation yaw beside this is meant" — see {@code MoveInput.orientationYaw}.
     *
     * <p>A bit rather than a sentinel angle, because every angle is a legal one: Unreal expresses the
     * same thing as a zero-length {@code OrientationIntent} vector, which it can do because a
     * direction has a zero and a yaw does not.
     */
    public static final int ORIENT = 1 << 4;

    /**
     * "Something is actually looking somewhere" — {@code MoveInput.controlYaw} is a controller's
     * direction rather than a stand-in for the body's own.
     *
     * <p><b>A flag rather than a null, because the field has no empty value.</b> The control
     * rotation falls back to the body's facing when nothing is steering, deliberately — an aim
     * offset computed as {@code controlYaw − bodyYaw} then comes out at zero, which is the truth for
     * an unsteered mover. But {@link SharedSettings#orientToMovement} has to tell the two cases
     * apart: "face the camera" on a body whose camera is its own facing would forbid it from
     * turning at all, so an AI walker with no controller would be pinned wherever it was spawned —
     * which is why {@code OrientationPolicy} falls back to the direction of travel when this flag
     * is clear. Every angle is a legal angle, so the only way to say "there isn't one" is a bit
     * beside it.
     *
     * <p>In the input rather than read off the component so that a replay reaches the same answer:
     * whether somebody was steering is a fact about the tick being replayed, not about now.
     */
    public static final int LOOK = 1 << 5;

    /**
     * <b>Flip flight on or off</b> — an edge, not a level.
     *
     * <p>The one request here that asks for a <i>change</i> rather than stating what is held, and it
     * is a request because the decision is the author's: a prefab that binds nothing to it has no
     * flight toggle at all, which is what makes a dragon's mover silent about creative flight
     * without saying so anywhere (doc 28 §4).
     *
     * <p>Vanilla's double tap on jump is switched off for a driven player ({@code LocalPlayerMixin}),
     * so this is the only way the flag moves; {@code CharacterMoveBlock.flying} is what it moves, and
     * that is state, replicated and rolled back. Whether flight is <i>allowed</i> is still vanilla's
     * ({@code MoveEnv.mayFly}).
     */
    public static final int TOGGLE_FLY = 1 << 6;

    /** First bit a third-party movement mode may claim. Everything below is reserved. */
    public static final int CUSTOM_0 = 1 << 16;

    /** How many there are. Sixteen, because the reserved half is sixteen wide and this is an int. */
    public static final int CUSTOM_COUNT = 16;

    private MoveFlags() {
    }

    public static boolean has(int flags, int flag) {
        return (flags & flag) != 0;
    }

    public static int with(int flags, int flag, boolean on) {
        return on ? flags | flag : flags & ~flag;
    }

    // ---- the spare bits, by name ----

    private static final Map<String, Integer> CUSTOM = new LinkedHashMap<>();
    private static List<String> sortedIds = List.of();

    /**
     * Claims one of the spare bits for a named feature, and answers which one.
     *
     * <p>Called once, from a static initialiser, and held in a {@code static final int} — which is
     * what lets a {@link MovementMode} read it without holding a field, and therefore without
     * breaking the rule that a mode's every instance field is authored data.
     *
     * <p><b>The bit is decided by sorting the ids, not by registration order.</b> Same reason
     * {@link MoveStateBlocks#sorted()} gives and it matters more here: the bit travels in every
     * request, so two installations that agree on which features exist must agree on which bit each
     * one got, however their class loaders happened to order them. Registering twice under one id
     * answers the same bit rather than claiming a second.
     *
     * <p>⚠️ <b>This replaced a per-prefab list of names.</b> That version decided the bit from the
     * order the names appeared in a component's field, which meant inserting one in the middle
     * renumbered every name after it — and a world already running would then decode a crouch as
     * somebody's aim flag. It also could not be read by a movement mode at all, which is the half
     * that has to read it.
     *
     * @throws IllegalStateException when the sixteen spare bits are gone. Loudly, because the
     *                               alternative is a feature that silently shares a bit with another
     */
    public static synchronized int register(String id) {
        Integer existing = CUSTOM.get(id);
        if (existing != null) {
            return existing;
        }
        if (CUSTOM.size() >= CUSTOM_COUNT) {
            throw new IllegalStateException("all " + CUSTOM_COUNT + " spare movement flags are "
                    + "claimed (" + CUSTOM.keySet() + "); a feature needing more room wants a "
                    + "MoveIntentBlock, which has none of this limit");
        }
        CUSTOM.put(id, 0);
        List<String> ids = new ArrayList<>(CUSTOM.keySet());
        ids.sort(null);
        sortedIds = List.copyOf(ids);
        for (int i = 0; i < ids.size(); i++) {
            CUSTOM.put(ids.get(i), CUSTOM_0 << i);
        }
        return CUSTOM.get(id);
    }

    /**
     * The bit a name claimed, or {@link #NONE} for a name nothing registered.
     *
     * <p>Zero rather than an exception: a script naming a flag whose mod is not installed should
     * stop doing anything, visibly, rather than take the character's movement with it. And zero is
     * inert — {@code has(flags, 0)} is false and {@code with(flags, 0, true)} is a no-op — so a
     * caller that does not check gets the harmless answer.
     */
    public static synchronized int bit(String id) {
        return CUSTOM.getOrDefault(id, NONE);
    }

    /** Every claimed name, in the order that decides the bits. */
    public static synchronized List<String> customIds() {
        return sortedIds;
    }

    /**
     * <b>Registers every built-in named flag, on both dists, before a packet can arrive.</b>
     *
     * <p>⚠️ The third registry in this package with this note, and the reason is the same each time:
     * a bit decided by which ids are present is only portable if both ends have registered the same
     * ids. A flag that registers lazily — the first time its mode runs — would shift every other
     * flag's bit on the machine that has run it and not on the machine that has not, and what
     * arrives is a crouch decoded as an aim. See {@link MoveStateBlocks#bootstrap()}, which is the
     * same fix for the same fault, made after it had already happened once.
     */
    public static synchronized void bootstrap() {
        register(PRONE_ID);
    }

    /**
     * Lying down — slower than a crouch, and the example's demonstration that a button nobody
     * anticipated reaches the simulation.
     *
     * <p>Shipped rather than left to the example, for the reason {@code CharacterMoveBlock} carries
     * crouching and sprinting: it is a <b>stance</b> anything with legs can be in, and a stance that
     * only exists in one prefab cannot be replicated to a watcher or read by an animation graph.
     */
    public static final String PRONE_ID = "es:prone";
}
