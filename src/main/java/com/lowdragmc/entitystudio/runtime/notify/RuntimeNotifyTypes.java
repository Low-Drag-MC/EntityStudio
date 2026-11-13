package com.lowdragmc.entitystudio.runtime.notify;

import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotifies;

/**
 * The notify types both sides have, registered at mod construction.
 *
 * <p>This is what puts them in the registry: each type's {@code TYPE} field calls {@link NotifyTypes#register} from
 * its class's static initialiser, but that only runs when something first touches the class, and looking an id up in
 * the registry touches nothing. Naming them here loads them. (Registration is idempotent by id, so the
 * self-registration is harmless and keeps a type that is touched first — by {@code new} in a test — from arriving
 * unregistered.)
 *
 * <p>The sound and effect types are deliberately not here: they are client classes, and a dedicated server must never
 * learn their ids (doc 27 §3.2). {@code ClientNotifyTypes} is their counterpart, in this shape.
 */
public final class RuntimeNotifyTypes {

    private RuntimeNotifyTypes() {}

    public static void bootstrap() {
        NotifyTypes.register(NamedNotify.TYPE);
        NotifyTypes.register(NamedNotifyState.TYPE);
        NotifyTypes.register(MontageNotify.TYPE);
        NotifyTypes.register(MontageNotifyWindow.TYPE);
        NotifyTypes.register(ScriptNotify.TYPE);
        NotifyTypes.register(ScriptNotifyState.TYPE);
        NotifyTypes.register(AttackNotify.TYPE);
        NotifyTypes.register(TagWindowNotify.TYPE);
        NotifyTypes.register(CollisionWindowNotify.TYPE);
        NotifyTypes.register(MotionWarpNotify.TYPE);
        NotifyTypes.register(RootMotionScaleNotify.TYPE);
        NotifyTypes.register(ScriptRootMotionNotify.TYPE);
        NotifyTypes.register(InputLockWindowNotify.TYPE);
        NotifyTypes.register(TurnWindowNotify.TYPE);
        NotifyTypes.register(InterruptWindowNotify.TYPE);
        NotifyTypes.register(ComboWindowNotify.TYPE);
        NotifyTypes.register(ComboCancelPointNotify.TYPE);
        NotifyTypes.register(InputContextWindowNotify.TYPE);
        GameplayCueNotifies.bootstrap();
    }
}
