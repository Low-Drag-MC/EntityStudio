package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.TagReplicationState;
import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.Aggregator;
import com.lowdragmc.entitystudio.core.debug.AbilityDebugSnapshot;
import com.lowdragmc.entitystudio.core.effects.ActiveEffect;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReading;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Takes the reading</b> — one {@link AbilityDebugSnapshot} off a live body.
 *
 * <p>⚠️ <b>Authority side only.</b> Everything worth reading is the authority's: see the snapshot's
 * own class note for what a client does not have. Nothing here refuses to run on a client — a client
 * can legitimately take a reading of its own half for comparison — but a debugger that showed one
 * without saying which side it came from would be worse than no debugger.
 *
 * <p>⚠️ <b>A copy, not a view.</b> Every list is built fresh, so the reading can cross a thread
 * (integrated server → render thread) or a wire without anybody holding a reference into a
 * component that is still being ticked.
 *
 * <p>The shape Unreal's {@code showdebug abilitysystem} and its Gameplay Debugger's {@code Abilities}
 * page have, merged: attributes with what is acting on them, the effects, the abilities granted and
 * the tags held.
 */
public final class AbilitySystemReading implements ComponentReading<AbilitySystemComponent, AbilityDebugSnapshot> {

    public static final AbilitySystemReading INSTANCE = new AbilitySystemReading();

    private AbilitySystemReading() {
    }

    @Override
    public String id() {
        return "es:ability_system";
    }

    @Override
    public Class<AbilitySystemComponent> target() {
        return AbilitySystemComponent.class;
    }

    @Override
    public StreamCodec<? super RegistryFriendlyByteBuf, AbilityDebugSnapshot> codec() {
        return AbilityDebugSnapshot.STREAM_CODEC;
    }

    @Override
    public AbilityDebugSnapshot read(AbilitySystemComponent system) {
        return of(system);
    }

    /** A reading of one ability system — the same thing {@link #read} takes, callable from a test. */
    public static AbilityDebugSnapshot of(AbilitySystemComponent system) {
        return new AbilityDebugSnapshot(attributes(system), effects(system), abilities(system),
                tags(system));
    }

    private static List<AbilityDebugSnapshot.Attribute> attributes(AbilitySystemComponent system) {
        AttributeContainer container = system.attributes();
        List<String> ids = new ArrayList<>(container.ids());
        ids.sort(String::compareTo);
        List<AbilityDebugSnapshot.Attribute> read = new ArrayList<>(ids.size());
        for (String id : ids) {
            AttributeDef def = container.def(id);
            if (def == null) {
                continue;
            }
            read.add(new AbilityDebugSnapshot.Attribute(id, container.base(id), container.current(id),
                    def.min(), def.max(), def.meta(), def.replicate(), modifiers(container, id)));
        }
        return read;
    }

    /**
     * Every term acting on one attribute.
     *
     * <p>⚠️ This is the panel's whole reason to exist and it is <b>only</b> here: the aggregator is
     * not replicated, so no client has ever been able to answer "why is this number 17".
     */
    private static List<AbilityDebugSnapshot.Modifier> modifiers(AttributeContainer container, String id) {
        Aggregator aggregator = container.modifiers(id);
        if (aggregator == null || aggregator.isEmpty()) {
            return List.of();
        }
        List<AbilityDebugSnapshot.Modifier> terms = new ArrayList<>(aggregator.size());
        for (int i = 0; i < aggregator.size(); i++) {
            Aggregator.Mod mod = aggregator.mod(i);
            terms.add(new AbilityDebugSnapshot.Modifier(mod.source(), mod.op(), mod.magnitude()));
        }
        return terms;
    }

    private static List<AbilityDebugSnapshot.Effect> effects(AbilitySystemComponent system) {
        List<ActiveEffect> active = system.active();
        List<AbilityDebugSnapshot.Effect> read = new ArrayList<>(active.size());
        for (ActiveEffect effect : active) {
            read.add(new AbilityDebugSnapshot.Effect(effect.handle(), effect.def().id(),
                    effect.remainingSeconds(),
                    effect.spec().durationSeconds(system.attributes()),
                    effect.spec().periodSeconds(system.attributes()),
                    effect.untilNextTick(), effect.stacks(), effect.spec().level(),
                    effect.isInhibited(), effect.sourceId()));
        }
        return read;
    }

    private static List<AbilityDebugSnapshot.Ability> abilities(AbilitySystemComponent system) {
        var granted = system.abilities();
        List<AbilityDebugSnapshot.Ability> read = new ArrayList<>(granted.size());
        for (var spec : granted) {
            // ⚠️ The reason, not a boolean: "on cooldown" and "blocked by another ability" look the
            // same from outside and are the two answers somebody is actually after.
            String why = system.whyNotActivate(spec.handle());
            read.add(new AbilityDebugSnapshot.Ability(spec.def().id(), spec.level(),
                    spec.isActive(), why == null ? "" : why));
        }
        return read;
    }

    /**
     * Every layer, each marked with whether anyone is told about it.
     *
     * <p>⚠️ The mark is the point. Under Full, effects grant into the <b>local</b> layer, which nobody
     * is told about — a client works those out from its copies of the effects — and a loose tag added
     * there no client ever sees. That is the normal case rather than a fault, and a panel that did not
     * say so would look like it was lying.
     */
    private static List<AbilityDebugSnapshot.Tag> tags(AbilitySystemComponent system) {
        List<AbilityDebugSnapshot.Tag> read = new ArrayList<>();
        for (TagReplicationState state : TagReplicationState.values()) {
            GameplayTagCountContainer layer = system.tagsForDebug(state);
            for (GameplayTag tag : layer.explicitTags()) {
                read.add(new AbilityDebugSnapshot.Tag(tag.name(), layer.count(tag), state != TagReplicationState.NONE));
            }
        }
        read.sort((a, b) -> a.name().compareTo(b.name()));
        return read;
    }
}
