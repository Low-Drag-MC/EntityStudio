package com.lowdragmc.entitystudio.core.notify;

/**
 * Where a <b>named</b> notify goes: Unreal's {@code AnimNotify_<Name>} function on the
 * {@code UAnimInstance} ({@code UAnimInstance::TriggerSingleAnimNotify}, {@code AnimInstance.cpp:2047-2124}).
 *
 * <p>Implemented by the animation graph instance, which forwards to its Event Graph's
 * {@code On Anim Notify} / {@code On Anim Notify State Begin, Tick, End} entries. The named notify
 * types call this rather than knowing what an Event Graph is, and a single-clip player with no
 * graph simply has no target — the notify still fires for the editor's highlight and reaches
 * nobody, which is what a skeleton notify with no {@code AnimNotify_} function does in Unreal.
 */
public interface NamedNotifyTarget {

    /** {@link NotifyContext#name()} is the name, {@link NotifyContext#phase()} the moment. */
    void onNamedNotify(NotifyContext ctx);
}
