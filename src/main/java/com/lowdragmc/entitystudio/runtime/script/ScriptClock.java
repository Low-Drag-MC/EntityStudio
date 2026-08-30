package com.lowdragmc.entitystudio.runtime.script;

/**
 * <b>Which clock an entry node's handler runs on.</b>
 *
 * <p>Input is <i>maintained</i> on the frame clock — that is where every trigger's timer advances,
 * the way Unreal's does. This is the other question: when the graph an author drew is <i>run</i>.
 * The two have different right answers and a framework with one hook makes somebody pick the wrong
 * one, which is the same sentence {@code ESComponent}'s two update hooks are written under.
 *
 * <p>Unreal keeps the same pair, in one class:
 * {@code AMoverExamplesCharacter::OnMoveTriggered} writes {@code CachedMoveInputIntent} and lets the
 * simulation tick take it, while {@code Tick(DeltaTime)} spends {@code CachedLookInput} and clears
 * it on the spot. Move survives to the tick; Look is used and gone within the frame.
 */
public enum ScriptClock {

    /**
     * <b>Run at request-build time, once per simulation tick.</b> The default, and what anything
     * writing the movement request has to be.
     *
     * <p>Sees the union of everything the action did since the previous tick
     * ({@code ActionInstance.firedSinceSnapshot}), so a press shorter than a tick is not lost. The
     * request builder only exists during this call — a Set Move Input anywhere else has nothing to
     * write to.
     */
    TICK,

    /**
     * <b>Run once per rendered frame, the moment the action does something.</b>
     *
     * <p>For anything whose rate is the display's and whose effect is local: the camera, a UI, a
     * sound. Sees that frame's transition ({@code ActionInstance.fires}) rather than a union,
     * because it is there when it happens and has no gap to summarise.
     *
     * <p>⚠️ <b>The movement request is not open here.</b> A node that writes it is inert on this
     * clock — deliberately, because a request written at frame rate would be written ten times for
     * one that travels, and only the last would be true.
     */
    FRAME;

    // ⚠️ No translation key. An enum @Option renders as a dropdown over its constants through
    // LDLib2's ITypeConfigurable.DEFAULT, and that path — as KilaGraph's own @Option javadoc says —
    // ignores the field. A key here would be a method nothing calls describing a row nobody draws.

}
