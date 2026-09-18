package com.lowdragmc.entitystudio.core.ability;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.Locale;

/**
 * <b>Something a body can be given and then do</b> — Unreal's {@code UGameplayAbility}, as an
 * authored asset.
 *
 * <p>An ability is not a function call. It is a thing that is <b>granted</b> (so that having it and
 * using it are different questions), that can be <b>refused</b> (by a cost it cannot pay, a cooldown,
 * a tag it is blocked by), that <b>runs over time</b> and can be interrupted, and that <b>ends</b>.
 * A body that can do six things has six of these on it, and every gate the designer wants is a
 * property of one of them rather than a branch in a script.
 *
 * <p>⚠️⚠️ <b>M1 has the spine and none of the gates</b> (doc 33 §6.1b). What is here is grant,
 * activate, end — enough for the loop Epic's own onboarding builds in an hour. What is not, and
 * arrives in M4: the four tag sets (cancel / block / required / blocked), cost and cooldown as
 * effects applied to oneself, instancing policy, the four activation routes, net execution policy,
 * and the tasks that let a body wait inside one. Every one of those is a field on this record when
 * it comes; none of them is a change to what it <i>is</i>.
 *
 * <h2>The body</h2>
 *
 * <p>An ability's body is a <b>custom event on the owner's script</b>. Unreal's is a Blueprint
 * graph reached through {@code ActivateAbility}; ours is the graph a body already has, entered by
 * name, which means an author writing their first ability writes it where they already write
 * everything else.
 *
 * <p>⚠️ <b>The body must end the ability itself</b>, which is Unreal's contract too: an ability
 * whose {@code ActivateAbility} never calls {@code EndAbility} stays active forever and blocks
 * everything it was going to block. That is a sharp edge, and it is Unreal's sharp edge — softening
 * it by ending automatically when the flow returns would break every ability that waits for
 * anything, which is most of them.
 *
 * @param id    the asset's name — the reference that named it, as for an effect
 * @param event the custom event on the owner's script that activation runs; empty for an ability
 *              whose body is somewhere else (Java, later a montage)
 */
public record AbilityDef(String id, String event) {

    public static final Codec<AbilityDef> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("id").forGetter(AbilityDef::id),
            Codec.STRING.optionalFieldOf("event", "").forGetter(AbilityDef::event)
    ).apply(instance, AbilityDef::new));

    /**
     * <b>A reference, as an id</b> — case-folded; see {@code EffectDef.idOf} for why the id is not
     * simply the reference and why every comparison has to come through a method rather than an
     * {@code equals} on a raw string.
     */
    public static String idOf(String ref) {
        return ref == null ? "" : ref.toLowerCase(Locale.ROOT);
    }

    public AbilityDef {
        id = idOf(id);
        event = event == null ? "" : event;
    }

    public static AbilityDef of(String id, String event) {
        return new AbilityDef(id, event);
    }
}
