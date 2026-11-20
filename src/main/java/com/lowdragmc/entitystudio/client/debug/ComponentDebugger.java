package com.lowdragmc.entitystudio.client.debug;

import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * A component class's debugger — Unity's {@code [CustomEditor(typeof(T))]} for the debugger: what the debugger
 * window and {@code F3 + E} show for every component of {@link ComponentDebuggers#register the class it is
 * registered for} and its subclasses.
 *
 * <p>A component shows every debugger registered on its class chain, base class first ({@code DebugClassChain}): a
 * {@code CharacterMovementComponent} shows the {@code MovementComponent} section and then its own. Nothing is
 * inherited by subclassing a debugger and nothing calls {@code super}; a subclass's debugger only says what the
 * subclass adds. One class may have several (another mod adding a section to ours), shown in registration order.
 * The target may be an interface (every pose source, say); it comes in at the level of the class that first
 * implements it, before that class's own.
 *
 * <p>Two things it can give: {@link #describe}, text, which is the window's default section ({@link LinesSection})
 * and, through {@link #describeBrief}, the {@code F3 + E} card; and {@link #createSection}, a UI of its own for the
 * window when text is not the right shape (an animation blueprint's graph). Overriding the latter does not take the
 * text off {@code F3 + E}.
 *
 * <p>{@link DebugContext#local()} is this client's own copy of the component; {@link DebugContext#reading} is the
 * newest reading the server took of it, by a {@code ComponentReading} registered at common setup. A debugger chooses
 * which to show and should say which: the authority's state and a client's prediction are different answers, and the
 * gap between them is often the bug.
 *
 * <p>Read-only. A debugger is for "why"; changing a value from it would need a permission model and an argument with
 * prediction. The one exception is LDLib2's UI debugger on a HUD's or a World UI's interface, which edits as it does
 * everywhere: that interface is this machine's alone and nothing of the game's.
 *
 * @param <C> the component class — or interface — it is registered for
 */
public interface ComponentDebugger<C> {

    /** Which side of {@code F3 + E} a component's card goes on. */
    enum Side {
        LEFT,
        RIGHT
    }

    /** A translation key: its section's title in the window. */
    String titleKey();

    /**
     * Where {@code F3 + E} puts the component, or null for no opinion. The most derived debugger on a
     * component's chain that has one decides, and a component nobody has an opinion about goes left — so a
     * debugger another mod adds on a base class (or on {@code ESComponent} itself) cannot move every card
     * on the screen.
     */
    @Nullable
    default Side overlaySide() {
        return null;
    }

    /**
     * Says what the component is doing, as lines, on the client thread: for {@link LinesSection} in the window, and
     * for {@code F3 + E} unless {@link #describeBrief} says less there.
     *
     * <p>Called every frame a surface draws. Read, format, return; anything expensive belongs in the server's
     * reading or in a section that keeps its own state.
     */
    default void describe(DebugContext<C> context, List<DebugLine> into) {}

    /**
     * What {@code F3 + E} says of it: all of {@link #describe} unless overridden. A component that comes many to a
     * body (a collider, a script, an input context) keeps the overlay to a line or two and leaves the whole to the
     * window, or a screen of cards buries the game.
     */
    default void describeBrief(DebugContext<C> context, List<DebugLine> into) {
        describe(context, into);
    }

    /**
     * Builds this debugger's section of the window: once per component tab, updated on the window's tick while the
     * tab is showing.
     *
     * @return the section; by default the lines {@link #describe} writes
     */
    default DebugSection createSection(DebugContext<C> context) {
        return new LinesSection<>(this, context);
    }
}
