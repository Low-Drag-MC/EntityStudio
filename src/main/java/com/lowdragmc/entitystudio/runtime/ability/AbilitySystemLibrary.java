package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The ability system's script library</b> — Unreal's {@code UAbilitySystemBlueprintLibrary}: what is asked of a
 * body rather than of its component, and what a spec or an event is made of (doc 47). The component's own functions
 * are {@link AbilitySystemComponent}'s.
 */
@ScriptClass(category = "es_abilities")
public final class AbilitySystemLibrary {

    private AbilitySystemLibrary() {
    }

    /**
     * A body's Ability System component — Unreal's {@code GetAbilitySystemComponent}: the one on its prefabs, the
     * control tree's first. Nothing for a body carrying none, a vanilla zombie's.
     *
     * @param actor the body
     */
    @Nullable
    @ScriptCallable(pure = true)
    public static AbilitySystemComponent getAbilitySystemComponent(@ScriptPin(defaultToSelf = true) @Nullable Entity actor) {
        return AbilitySystems.of(actor);
    }

    /**
     * Tells a body that something happened, named by a tag — Unreal's {@code SendGameplayEventToActor}: abilities it
     * triggers start, then whoever was waiting on it is told. On whichever copy it is sent on: which of the abilities
     * it triggers may start there is the ability system's rule — a player's predicted ability on their own client, a
     * server-run one on the server — and a Wait Gameplay Event hears it on the copy it was sent to.
     *
     * <p>A payload left unwired names this body as the instigator and the body told as the target, as Unreal's
     * {@code SendGameplayEvent} on an ability fills them in.
     *
     * @param actor    who to tell
     * @param eventTag what happened
     * @param payload  everything to carry — Make Gameplay Event Data; the tag is still this call's
     */
    @ScriptCallable(category = "es_effects")
    public static void sendGameplayEventToActor(ScriptContext context,
                                                @ScriptPin(defaultToSelf = true) @Nullable Entity actor,
                                                GameplayTag eventTag, @Nullable GameplayEventData payload) {
        AbilitySystemComponent system = AbilitySystems.of(actor);
        GameplayTag tag = eventTag.isNone() && payload != null ? payload.tag() : eventTag;
        if (system == null || tag.isNone()) {
            if (actor != null && system == null) {
                ESRpc.warnOnce("send-event-no-asc:" + actor.getType(), "Send Gameplay Event To Actor was aimed at a "
                        + "{}, which carries no Ability System component to tell", actor.getType());
            }
            return;
        }
        GameplayEventData event = payload == null
                ? GameplayEventData.of(tag, context.hostEntity(), actor, 0f)
                // the payload as it was made, under this call's tag — who is left empty stays empty
                : new GameplayEventData(tag, payload.instigator(), payload.target(), payload.magnitude(),
                payload.instigatorTags(), payload.targetTags(), payload.context(), payload.targetData(),
                payload.optionalObject(), payload.optionalObject2());
        system.handleGameplayEvent(event);
    }

    /**
     * The number a Set By Caller magnitude in the effect reads under a tag — Unreal's
     * {@code AssignTagSetByCallerMagnitude}: the blow a guard took, the distance a charge covered. Into the spec itself,
     * which it hands on.
     *
     * @param specHandle the spec, as Make Outgoing Spec made it
     * @param dataTag    the tag the effect reads it under
     * @param magnitude  the number
     * @return the same spec, with the number in it
     */
    @Nullable
    @ScriptCallable(category = "es_effects")
    public static EffectSpec assignTagSetByCallerMagnitude(@Nullable EffectSpec specHandle, GameplayTag dataTag,
                                                           float magnitude) {
        if (specHandle != null && dataTag.isValid()) {
            specHandle.setByCaller(dataTag.name(), magnitude);
        } else if (specHandle != null) {
            ESRpc.warnOnce("assign-set-by-caller-no-tag",
                    "Assign Tag Set By Caller Magnitude has no tag, so the number it was given goes nowhere");
        }
        return specHandle;
    }

    /**
     * The same under a name rather than a tag — Unreal's {@code AssignSetByCallerMagnitude}.
     *
     * @param specHandle the spec, as Make Outgoing Spec made it
     * @param dataName   the name the effect reads it under
     * @param magnitude  the number
     * @return the same spec, with the number in it
     */
    @Nullable
    @ScriptCallable(category = "es_effects")
    public static EffectSpec assignSetByCallerMagnitude(@Nullable EffectSpec specHandle, String dataName,
                                                        float magnitude) {
        if (specHandle != null && dataName != null && !dataName.isEmpty()) {
            specHandle.setByCaller(dataName, magnitude);
        }
        return specHandle;
    }
}
