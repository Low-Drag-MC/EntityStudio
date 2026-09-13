package com.lowdragmc.entitystudio.runtime.combat;

import net.minecraft.world.entity.Entity;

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
     * The open windows, with the dead ones dropped on the way past.
     *
     * <p>⚠️ The prune is not tidiness. A window is closed when its notify ends, and a notify ends on
     * every path a montage can leave a window by — but an entity that is simply unloaded mid-swing
     * takes its dispatcher with it, and nothing will ever mention that window again. Bounding the leak
     * where the list is read costs one liveness check per entry per frame and cannot be forgotten.
     */
    public static List<AttackWindow> view() {
        if (!OPEN.isEmpty()) {
            OPEN.removeIf(window -> {
                Entity attacker = window.context().attacker();
                return attacker == null || !attacker.isAlive();
            });
        }
        return OPEN;
    }

    /** Leaving a world, or a test tidying up. */
    public static void clear() {
        OPEN.clear();
    }
}
