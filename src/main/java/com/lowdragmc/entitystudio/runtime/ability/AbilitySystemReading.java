package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.AbilitySystemCheats;
import com.lowdragmc.entitystudio.core.ability.TagReplicationState;
import com.lowdragmc.entitystudio.core.attributes.Aggregator;
import com.lowdragmc.entitystudio.core.attributes.AttributeContainer;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.debug.AbilityDebugSnapshot;
import com.lowdragmc.entitystudio.core.effects.ActiveEffect;
import com.lowdragmc.entitystudio.core.effects.EffectDuration;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer;
import com.lowdragmc.entitystudio.runtime.debug.ComponentReading;
import com.lowdragmc.entitystudio.runtime.debug.DebugText;
import com.lowdragmc.entitystudio.runtime.script.ScriptTask;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

/**
 * Takes the reading — one {@link AbilityDebugSnapshot} off a live body.
 *
 * <p>Authority side: everything worth reading is the authority's (see the snapshot's class note). A client may take a
 * reading of its own half for comparison, but a debugger must say which side it came from.
 *
 * <p>A copy, not a view: every list is built fresh, so the reading can cross a thread (integrated server → render
 * thread) or a wire without holding a reference into a component still being ticked.
 *
 * <p>The shape Unreal's {@code showdebug abilitysystem} and its Gameplay Debugger's {@code Abilities}
 * page have, merged: attributes with what is acting on them, the effects with what they grant and what each modifier
 * is worth, the abilities granted with their input, cooldown and the tasks each run is waiting on, the tags held and
 * the tags nothing may start with — and the server's ability cheats.
 *
 * <p>What Unreal adds and this does not: an effect's prediction ("Predicted and Waiting") — a reading is the server's,
 * where nothing is predicted; the messages finished tasks left ({@code [FinishedTasks]}); and who applied each stack of
 * an Aggregate By Source effect. The cheats are ours: Unreal's display has no line for them.
 */
public final class AbilitySystemReading implements ComponentReading<AbilitySystemComponent, AbilityDebugSnapshot> {

    public static final AbilitySystemReading INSTANCE = new AbilitySystemReading();

    private AbilitySystemReading() {}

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
        return new AbilityDebugSnapshot(
                new AbilityDebugSnapshot.Cheats(
                        AbilitySystemCheats.ignoreCooldowns,
                        AbilitySystemCheats.ignoreCosts,
                        AbilitySystemCheats.globalAbilityScale),
                system.replicationMode(),
                attributes(system),
                effects(system),
                abilities(system),
                tags(system),
                blockedAbilityTags(system));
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
            read.add(new AbilityDebugSnapshot.Attribute(
                    id,
                    container.base(id),
                    container.current(id),
                    def.min(),
                    def.max(),
                    def.meta(),
                    def.replicate(),
                    modifiers(container, id)));
        }
        return read;
    }

    /**
     * Every term acting on one attribute — only here: the aggregator is not replicated, so no client can answer "why
     * is this number 17".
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
            List<String> granted = new ArrayList<>();
            for (GameplayTag tag : effect.spec().allGrantedTags().explicit()) {
                granted.add(tag.name());
            }
            granted.sort(String::compareTo);
            // the clock the body runs on — a duration a Max Duration held shorter than the spec says included
            float duration = effect.def().duration() == EffectDuration.HAS_DURATION
                    ? effect.durationSeconds()
                    : effect.spec().durationSeconds(system.attributes());
            read.add(new AbilityDebugSnapshot.Effect(
                    effect.handle(),
                    effect.def().id(),
                    effect.remainingSeconds(),
                    duration,
                    effect.spec().periodSeconds(system.attributes()),
                    effect.untilNextTick(),
                    effect.stacks(),
                    effect.spec().level(),
                    effect.isInhibited(),
                    effect.sourceId(),
                    granted,
                    mods(system, effect)));
        }
        return read;
    }

    /** Each of an effect's modifiers, one stack's worth as its spec works it out now. */
    private static List<AbilityDebugSnapshot.EffectMod> mods(AbilitySystemComponent system, ActiveEffect effect) {
        List<EffectModifier> modifiers = effect.def().modifiers();
        List<AbilityDebugSnapshot.EffectMod> read = new ArrayList<>(modifiers.size());
        for (EffectModifier modifier : modifiers) {
            read.add(new AbilityDebugSnapshot.EffectMod(
                    modifier.attribute().id(),
                    modifier.op(),
                    effect.spec().magnitudeOf(modifier, system.attributes())));
        }
        return read;
    }

    private static List<AbilityDebugSnapshot.Ability> abilities(AbilitySystemComponent system) {
        var granted = system.abilities();
        List<AbilityDebugSnapshot.Ability> read = new ArrayList<>(granted.size());
        for (var spec : granted) {
            // the reason, not a boolean: "on cooldown" and "blocked by another ability" look the same from outside
            String why = system.whyNotActivate(spec.handle());
            AbilitySystemComponent.EffectTime cooldown = cooldownOf(system, spec.handle());
            // an input of none is never blocked, as Unreal's index check says
            boolean inputBlocked = spec.inputId() >= 0 && system.isAbilityInputBlocked(spec.inputId());
            // Input Tags ride among the spec's dynamic source tags, which is where a key press is matched against
            List<String> inputTags = new ArrayList<>();
            for (GameplayTag tag : spec.dynamicSpecSourceTags()) {
                if (tag.matches(EsGameplayTags.INPUT)) {
                    inputTags.add(tag.name());
                }
            }
            read.add(new AbilityDebugSnapshot.Ability(
                    spec.def().id(),
                    spec.level(),
                    spec.activeCount(),
                    why == null ? "" : why,
                    spec.inputId(),
                    spec.isInputPressed(),
                    inputBlocked,
                    inputTags,
                    cooldown.remaining(),
                    cooldown.duration(),
                    spec.gameplayEffectHandle(),
                    runs(system, spec.handle())));
        }
        return read;
    }

    /**
     * Its cooldown's time left, or none when asking threw. Asking runs a mod's Java ability's code, and a throw here
     * would take the whole reading with it. The throw is said once by the gate ({@code whyNotActivate}), which asks the
     * same.
     */
    private static AbilitySystemComponent.EffectTime cooldownOf(AbilitySystemComponent system, int handle) {
        try {
            return system.cooldownTimeRemaining(handle);
        } catch (Exception | LinkageError thrown) {
            return AbilitySystemComponent.EffectTime.NONE;
        }
    }

    /** Each run of the ability going, and the tasks each is waiting on, as each describes itself. */
    private static List<AbilityDebugSnapshot.Run> runs(AbilitySystemComponent system, int handle) {
        List<AbilityDebugSnapshot.Run> read = new ArrayList<>();
        for (AbilityActivation run : system.activations(handle)) {
            if (run.hasEnded()) {
                continue;
            }
            List<String> tasks = new ArrayList<>();
            for (ScriptTask task : run.activeTasks()) {
                tasks.add(describe(task));
            }
            read.add(new AbilityDebugSnapshot.Run(run.mode().name(), tasks));
        }
        return read;
    }

    /**
     * What a task says of itself, cut at {@link AbilityDebugSnapshot#TASK_TEXT_CAP}. A mod's task that throws, is
     * missing a class or says nothing says that instead: one task's text — a throw, a null, or a string too long for
     * the wire — would otherwise lose the whole reading.
     */
    private static String describe(ScriptTask task) {
        String said;
        try {
            said = task.debugString();
        } catch (Exception | LinkageError thrown) {
            said = task.getClass().getSimpleName() + " (could not describe itself: " + thrown + ")";
        }
        return DebugText.capped(
                said == null ? task.getClass().getSimpleName() + " (says nothing)" : said,
                AbilityDebugSnapshot.TASK_TEXT_CAP);
    }

    /** What may not start, from both — what abilities running block, then what effects do. */
    private static List<AbilityDebugSnapshot.BlockedTag> blockedAbilityTags(AbilitySystemComponent system) {
        List<AbilityDebugSnapshot.BlockedTag> read = new ArrayList<>();
        for (boolean byEffects : new boolean[] {false, true}) {
            GameplayTagCountContainer blocked = system.blockedAbilityTagsForDebug(byEffects);
            for (GameplayTag tag : blocked.explicitTags()) {
                read.add(new AbilityDebugSnapshot.BlockedTag(tag.name(), blocked.count(tag), byEffects));
            }
        }
        // an effect's block with an exception, one entry each, the exception beside the tags
        for (AbilitySystemComponent.ExceptedBlock block : system.exceptedBlocksForDebug()) {
            for (GameplayTag tag : block.tags().explicit()) {
                read.add(new AbilityDebugSnapshot.BlockedTag(
                        tag.name() + " (except " + block.except().write() + ")", 1, true));
            }
        }
        read.sort((a, b) -> a.name().compareTo(b.name()));
        return read;
    }

    /**
     * Every layer, each marked with whether anyone is told about it. Under Full, effects grant into the local layer,
     * which nobody is told about (a client works those out from its copies of the effects), so a loose tag added there
     * no client ever sees — normal, not a fault.
     */
    private static List<AbilityDebugSnapshot.Tag> tags(AbilitySystemComponent system) {
        List<AbilityDebugSnapshot.Tag> read = new ArrayList<>();
        for (TagReplicationState state : TagReplicationState.values()) {
            GameplayTagCountContainer layer = system.tagsForDebug(state);
            for (GameplayTag tag : layer.explicitTags()) {
                read.add(new AbilityDebugSnapshot.Tag(tag.name(), layer.count(tag), state != TagReplicationState.NONE));
            }
        }
        // the mover's, which each copy's own mover says and nobody is told
        GameplayTagCountContainer mover = system.moverTagsForDebug();
        for (GameplayTag tag : mover.explicitTags()) {
            read.add(new AbilityDebugSnapshot.Tag(tag.name(), mover.count(tag), false));
        }
        read.sort((a, b) -> a.name().compareTo(b.name()));
        return read;
    }
}
