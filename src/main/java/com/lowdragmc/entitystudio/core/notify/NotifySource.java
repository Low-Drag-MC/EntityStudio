package com.lowdragmc.entitystudio.core.notify;

/**
 * What kind of asset a notify sits on — the argument of {@link NotifyType#canBePlaced}, Unreal's
 * {@code UAnimNotify::CanBePlaced(UAnimSequenceBase*)}.
 *
 * <p>Only one built-in pair cares: a Montage Notify routes back to whoever called Play Montage,
 * which is a call a plain clip never had ({@code UAnimNotify_PlayMontageNotify::CanBePlaced} returns
 * {@code Animation->IsA(UAnimMontage)}). Everything else — a sound, an effect, a script, a named
 * notify — is placeable on either, exactly as in Unreal.
 */
public enum NotifySource {
    /** An animation clip's own notify track. */
    CLIP,
    /** A montage's own notify track. The clips inside its segments are still {@link #CLIP}. */
    MONTAGE
}
