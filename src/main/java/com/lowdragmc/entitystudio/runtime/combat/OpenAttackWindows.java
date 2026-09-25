package com.lowdragmc.entitystudio.runtime.combat;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * <b>The attack windows that are open right now</b> — so that something can <i>draw</i> them.
 *
 * <p>The debug view's only way in. A damage volume is either a collider (which the collider drawings
 * can find by walking the tree) or a shape the notify carries on a bone, which exists <b>only while
 * the window is open</b> and is reachable from nothing else. F3+B showing one and not the other would
 * be worse than showing neither: an author would conclude the shape mode does not work.
 *
 * <p>⚠️ <b>Both sides register here</b>, because both sides open windows — the client's own copy
 * sweeps too, and only the authority turns a contact into damage ({@code Hit.authority}). A reader
 * therefore has to filter by the level it means; the drawings compare against
 * {@code Minecraft.getInstance().level}. Keyed by nothing at all, so the mistake the deleted
 * possession tables made — keying by an entity id in a JVM that runs a client and a server with
 * matching ids — cannot be made here.
 *
 * <p>⚠️ <b>Registration is the notify's, not the window's.</b> {@link AttackWindow#begin()} is also
 * called by the one-shot script nodes ({@code Attack Overlap} / {@code Attack Sweep}), which have no
 * end to speak of; registering there would add an entry per swing and never take one away.
 */
public final class OpenAttackWindows {

    private OpenAttackWindows() {
    }

    /**
     * Copy-on-write: windows open and close on the game threads while the render thread walks the
     * list. A handful of entries, changing a few times a second — the copy is cheaper than the
     * alternative being correct.
     */
    private static final List<AttackWindow> OPEN = new CopyOnWriteArrayList<>();

    public static void opened(AttackWindow window) {
        OPEN.add(window);
    }

    public static void closed(AttackWindow window) {
        OPEN.remove(window);
    }

    /**
     * The open windows, live — to be walked with its iterator, which is a snapshot: a window closed by
     * another thread between a {@code size()} and a {@code get(i)} makes the index walk throw.
     *
     * <p>⚠️ <b>An entry is not a promise that the attacker is still there.</b> Nothing is pruned here:
     * a reader has to tolerate a window whose attacker has gone (the drawing skips a null one and one
     * on another level), because a prune on the read path would run only where somebody happens to be
     * reading — client side, and only with F3+B on — which bounds nothing at all. What actually closes
     * a window is {@link #closed}, and the path that guarantees it is below.
     */
    public static List<AttackWindow> view() {
        return OPEN;
    }

    /** Takes the Shapes of {@code attacker}'s open windows out of the world — see {@link AttackWindow#leaveWorld}. */
    public static void leaveWorld(Entity attacker) {
        for (AttackWindow window : OPEN) {
            if (window.info().attacker() == attacker) {
                window.leaveWorld();
            }
        }
    }

    /**
     * <b>Forgets every window of a level that has gone</b> — the backstop, not the mechanism.
     *
     * <p>The mechanism is the tree's own teardown: releasing a prefab instance disables its animation
     * blueprint, which ends every open notify state ({@code AnimationBlueprintComponent.onDisable} →
     * {@code endNotifyStates}), and an {@code Attack Window}'s end is what calls {@link #closed}. A
     * level unload releases every tree on it first ({@code ESLevelRuntime.unload}, called one line
     * earlier in {@code ESEntityTicker.onLevelUnload}), so by the time this runs the list is normally
     * already clear of that level.
     *
     * <p>⚠️ Written anyway because this is <b>static</b> and outlives every level: one entry left by a
     * future path that drops a tree without disabling it would hold the window, the window its tree, and
     * the tree its level, for as long as the game ran, and a heap dump would name this list rather than
     * whatever skipped the teardown. Bounded here where the level is known to be gone, which is the one
     * moment the answer is certain.
     *
     * <p>⚠️ Per level and not a {@code clear()}, because one JVM runs both sides: wiping the list when
     * a client leaves a world would also drop the windows of the integrated server that is still
     * shutting down, and wiping it on the server's unload would drop the client's. It was a
     * caller-less {@code clear()} for one round, which is the same as not having written it.
     */
    public static void unload(Level level) {
        if (!OPEN.isEmpty()) {
            OPEN.removeIf(window -> {
                Entity attacker = window.info().attacker();
                return attacker == null || attacker.level() == level;
            });
        }
    }
}
