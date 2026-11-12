package com.lowdragmc.entitystudio.client.debug;

import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A component class's debugger</b> — Unity's {@code [CustomEditor(typeof(T))]} for the debugger: what
 * the debugger window and {@code F3 + E} show for every component of {@link ComponentDebuggers#register
 * the class it is registered for} and its subclasses.
 *
 * <h2>Inheritance</h2>
 *
 * <p>A component shows <b>every</b> debugger registered on its class chain, base class first
 * ({@code DebugClassChain}): a {@code CharacterMovementComponent} shows the {@code MovementComponent}
 * section and then its own. Nothing is inherited by subclassing a debugger and nothing has to call
 * {@code super} — a subclass's debugger only says what the subclass adds. More than one debugger may
 * be registered on one class (another mod adding a section to ours), shown in registration order.
 *
 * <p>The target may be an <b>interface</b> as well as a class — a debugger for every component that is a
 * pose source, say — and comes in where the interface does: at the level of the class that first
 * implements it, before that class's own.
 *
 * <h2>The two things it can give</h2>
 *
 * <ul>
 *   <li>{@link #describe}: <b>text</b> — the window's default section ({@link LinesSection}) is these lines,
 *       and {@code F3 + E} shows {@link #describeBrief}, which is the same lines unless a component that comes
 *       many to a body keeps the overlay to a line. Formatted once, wherever it is shown.</li>
 *   <li>{@link #createSection}: <b>a UI of its own</b> for the window, when text is not the right shape
 *       (an animation blueprint's graph). Overriding it does not take the text off {@code F3 + E}.</li>
 * </ul>
 *
 * <h2>Where the data comes from</h2>
 *
 * <p>{@link DebugContext#local()} is this client's own copy of the component; {@link DebugContext#reading}
 * is the newest reading the <b>server</b> took of it, by a {@code ComponentReading} registered at common
 * setup. Which one a debugger shows is its own call, and it should say which: the authority's state and
 * a client's prediction are different answers, and the gap between them is often the bug.
 *
 * <p>⚠️ Everything here is read-only. A debugger is for "why"; changing a value from it would need a
 * permission model and an argument with prediction.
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
     * <b>Says what the component is doing</b>, as lines — on the client thread, for {@link LinesSection} in the
     * window, and for {@code F3 + E} unless {@link #describeBrief} says less there.
     *
     * <p>⚠️ Called every frame a surface draws. Read, format, return; anything expensive belongs in the server's
     * reading or in a section that keeps its own state.
     */
    default void describe(DebugContext<C> context, List<DebugLine> into) {}

    /**
     * <b>What {@code F3 + E} says of it</b> — all of {@link #describe} unless overridden. A component that
     * comes many to a body (a collider — a boss carries a dozen — a script, an input context) keeps the
     * overlay to a line or two and leaves the whole to the window, or a screen of cards buries the game.
     */
    default void describeBrief(DebugContext<C> context, List<DebugLine> into) {
        describe(context, into);
    }

    /**
     * <b>Builds this debugger's section of the window</b> — once per component tab, updated on the
     * window's tick while the tab is showing.
     *
     * @return the section; by default the lines {@link #describe} writes
     */
    default DebugSection createSection(DebugContext<C> context) {
        return new LinesSection<>(this, context);
    }
}
