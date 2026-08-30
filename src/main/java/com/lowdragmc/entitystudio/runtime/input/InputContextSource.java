package com.lowdragmc.entitystudio.runtime.input;

/**
 * <b>Something on a prefab that wants an {@link InputContextDef} pushed while it is active.</b>
 *
 * <p>Two things implement it, and the pair is Unreal's arrangement rather than two ways of doing one
 * thing:
 *
 * <ul>
 *   <li>{@code PlayerInputComponent} names <b>its own controls</b> — Unreal's
 *       {@code DefaultMappingContext}, the {@code EditAnywhere} property on the Third Person
 *       template's character that {@code BeginPlay} hands to
 *       {@code AddMappingContext(DefaultMappingContext, 0)}. A thing that reads a keyboard knows
 *       which keys it reads.</li>
 *   <li>{@code InputContextComponent} names <b>an overlay</b> — a weapon prefab mounted on a hand, an
 *       ability, a vehicle. None of those is "the thing that reads the player's keyboard", and
 *       requiring them to be would put the extension point back where this refactor found it.</li>
 * </ul>
 *
 * <p>⚠️ <b>The reconciler counts, so both may name the same context and neither takes it from the
 * other</b> — see {@code ESClientInput.reconcileContexts} and Unreal's {@code CountRegistrations}.
 *
 * <p>Declaring is all either of them does. A context only means something on the machine with the
 * keyboard, and only for the entity that machine's player is driving — neither of which this layer
 * may ask about.
 */
public interface InputContextSource {

    /** The context asset, or empty for "none", which is not an error. */
    String contextRef();
}
