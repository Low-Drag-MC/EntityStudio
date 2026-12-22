package com.lowdragmc.entitystudio.runtime.ability;

import com.google.common.collect.MapMaker;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.effects.ActiveEffect;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDuration;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyEffects;
import com.lowdragmc.entitystudio.runtime.combat.PlainBodyTarget;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import org.jetbrains.annotations.Nullable;

/**
 * The vanilla potion effects a body's gameplay effects hold — the other half of
 * {@link EffectComponents.ApplyVanillaMobEffect}, for a body with an ability system and for one without
 * ({@code PlainBodyTarget}).
 *
 * <p>Vanilla has one {@code MobEffectInstance} of each effect, and any number of gameplay effects can hold it. So
 * vanilla is given the strongest level any holder gives, for as long as the longest of those has left, taken back only
 * when the last holder lets go. What vanilla had of it from anywhere else — a wither skeleton's blow under
 * {@code es:wither}, a potion drunk — it merges into the same instance, so it is noted as it comes ({@link Theirs})
 * and given back when the last holder lets go, for what it has left: letting go takes away only what was given here,
 * hidden under a stronger one of theirs too ({@code MobEffectInstance.hiddenEffect}, not reachable from outside).
 *
 * <p>What it gave is written on the entity ({@link Given}, saved with it): vanilla saves its effects and gameplay
 * effects are not saved, so a body stored while a ward made it glow would load glowing for good. An entity that joins a
 * level with something written and nothing holding it has it taken off ({@link #onJoin}); a body whose ability system
 * stops running lets go of what it gave until it runs again ({@link #withdraw}, {@link #restore}).
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class VanillaMobEffectHolds {

    /**
     * The vanilla effects the gameplay layer gave an entity, by effect, at what level — what a load checks against.
     */
    public record Given(Map<ResourceLocation, Integer> levels) {
        public static final Given NONE = new Given(Map.of());
        public static final Codec<Given> CODEC =
                Codec.unboundedMap(ResourceLocation.CODEC, Codec.INT).xmap(Given::new, Given::levels);

        public Given {
            levels = Map.copyOf(levels);
        }

        Given with(ResourceLocation id, int level) {
            Map<ResourceLocation, Integer> next = new HashMap<>(levels);
            next.put(id, level);
            return new Given(next);
        }

        Given without(ResourceLocation id) {
            if (!levels.containsKey(id)) {
                return this;
            }
            Map<ResourceLocation, Integer> next = new HashMap<>(levels);
            next.remove(id);
            return new Given(next);
        }

        public boolean isEmpty() {
            return levels.isEmpty();
        }
    }

    /** One gameplay effect holding one vanilla effect, and what hears its clock move. */
    private record Hold(ActiveEffect source, Holder<MobEffect> effect, int amplifier, Subscription clock) {}

    /**
     * What vanilla had of a held effect from elsewhere, until when: the strongest, and of that level the longest. Timed
     * by the body's own ticks, as vanilla's effects are, which stop with it.
     */
    private record Theirs(int amplifier, int endsAt, boolean ambient, boolean visible, boolean showIcon) {
        static Theirs of(LivingEntity body, MobEffectInstance instance) {
            int endsAt = instance.isInfiniteDuration() ? Integer.MAX_VALUE : body.tickCount + instance.getDuration();
            return new Theirs(
                    instance.getAmplifier(), endsAt, instance.isAmbient(), instance.isVisible(), instance.showIcon());
        }

        boolean over(LivingEntity body) {
            return endsAt != Integer.MAX_VALUE && endsAt <= body.tickCount;
        }

        /** As vanilla would have it now, for what it has left. */
        MobEffectInstance instance(Holder<MobEffect> effect, LivingEntity body) {
            int left = endsAt == Integer.MAX_VALUE ? MobEffectInstance.INFINITE_DURATION : endsAt - body.tickCount;
            return new MobEffectInstance(effect, left, amplifier, ambient, visible, showIcon);
        }

        Theirs or(Theirs other, LivingEntity body) {
            if (over(body) || other.amplifier > amplifier) {
                return other;
            }
            return other.amplifier == amplifier && other.endsAt > endsAt ? other : this;
        }
    }

    /**
     * The bodies whose vanilla effects something here holds: what hears vanilla's own changes to them. Weak both ways:
     * the holds reach their body (through its ability system, or a plain body's own), so a body unloaded still holding
     * something would otherwise never go.
     */
    private static final Map<LivingEntity, VanillaMobEffectHolds> HOLDING =
            new MapMaker().weakKeys().weakValues().makeMap();

    private final Supplier<Entity> host;
    /** Told once this has changed vanilla's effects: what reads them as tags reads them again at once. */
    private final Runnable changed;

    private final List<Hold> holds = new ArrayList<>(0);
    private final Map<Holder<MobEffect>, Theirs> theirs = new HashMap<>(0);
    /** Whether the body has stopped running — held on, and nothing given, until it runs again. */
    private boolean withdrawn;
    /** While this changes vanilla's effects itself: what vanilla tells of it then is not somebody else's. */
    private boolean changing;

    public VanillaMobEffectHolds(Supplier<Entity> host, Runnable changed) {
        this.host = host;
        this.changed = changed;
    }

    /**
     * {@code source} holds {@code effectId} at {@code amplifier} from now on — or, for {@code null}, an instant effect's
     * one moment, which only an instantaneous vanilla effect (Instant Health) has anything to do in.
     */
    public void add(String effectId, int amplifier, @Nullable ActiveEffect source) {
        if (!(host.get() instanceof LivingEntity living)) {
            return;
        }
        Holder<MobEffect> effect = resolve(effectId);
        if (effect == null) {
            ESRpc.warnOnce(
                    "vanilla-mob-effect-missing:" + effectId,
                    "an effect gives the vanilla effect '{}', which Minecraft has not got",
                    effectId);
            return;
        }
        if (source == null) {
            if (effect.value().isInstantenous()) {
                effect.value().applyInstantenousEffect(null, null, living, amplifier, 1.0);
            } else {
                ESRpc.warnOnce(
                        "vanilla-mob-effect-instant:" + effectId,
                        "an instant effect gives the vanilla effect "
                                + "'{}', which lasts — give it from an effect with a duration",
                        effectId);
            }
            return;
        }
        // given again whenever the effect's clock moves — a refresh, a stack's own clock — so vanilla's runs out
        // with it
        Subscription clock = source.events().onTimeChanged.add(change -> give(effect));
        holds.add(new Hold(source, effect, amplifier, clock));
        HOLDING.put(living, this);
        give(effect);
    }

    /** {@code source} lets go of {@code effectId} at {@code amplifier}; vanilla keeps what the others still hold. */
    public void remove(String effectId, int amplifier, ActiveEffect source) {
        Holder<MobEffect> effect = resolve(effectId);
        if (effect == null) {
            return;
        }
        for (Hold hold : List.copyOf(holds)) {
            if (hold.source() == source
                    && hold.amplifier() == amplifier
                    && hold.effect().equals(effect)) {
                hold.clock().close();
                holds.remove(hold);
                give(effect);
                if (holds.isEmpty() && host.get() instanceof LivingEntity living) {
                    HOLDING.remove(living, this);
                }
                return;
            }
        }
    }

    /** The body stopped running: what it gave is taken back, and what holds it is kept for {@link #restore}. */
    public void withdraw() {
        withdrawn = true;
        for (Holder<MobEffect> effect : heldEffects()) {
            give(effect);
        }
    }

    /** And runs again. */
    public void restore() {
        withdrawn = false;
        for (Holder<MobEffect> effect : heldEffects()) {
            give(effect);
        }
    }

    /** Whether any effect here holds {@code effect} — what a load leaves alone. */
    public boolean holds(ResourceLocation effect) {
        for (Hold hold : holds) {
            if (hold.effect().is(effect)) {
                return true;
            }
        }
        return false;
    }

    private Set<Holder<MobEffect>> heldEffects() {
        Set<Holder<MobEffect>> held = new LinkedHashSet<>();
        for (Hold hold : holds) {
            held.add(hold.effect());
        }
        return held;
    }

    /** Makes vanilla's {@code effect} what the holds say: the strongest level, as long as the longest of it — or none. */
    private void give(Holder<MobEffect> effect) {
        if (!(host.get() instanceof LivingEntity living)) {
            return;
        }
        ResourceLocation id = effect.unwrapKey().map(key -> key.location()).orElse(null);
        if (id == null) {
            return;
        }
        int level = -1;
        int ticks = 0;
        if (!withdrawn) {
            for (Hold hold : holds) {
                if (!hold.effect().equals(effect)) {
                    continue;
                }
                int left = ticksLeft(hold.source());
                if (hold.amplifier() > level) {
                    level = hold.amplifier();
                    ticks = left;
                } else if (hold.amplifier() == level) {
                    ticks = longer(ticks, left);
                }
            }
        }
        Given given = living.getData(ESAttachments.GIVEN_MOB_EFFECTS);
        Integer was = given.levels().get(id);
        MobEffectInstance current = living.getEffect(effect);
        if (was == null && current != null && level >= 0) {
            // vanilla's own, there before anything here gave it
            note(living, effect, current);
        }
        boolean ours = was != null && current != null && current.getAmplifier() == was;
        changing = true;
        try {
            if (level < 0) {
                // under a stronger one of theirs, ours is hidden in it: taken out with it, theirs given back alone
                Theirs left = theirs.get(effect);
                boolean under =
                        was != null && current != null && left != null && current.getAmplifier() == left.amplifier();
                if (ours || under) {
                    living.removeEffect(effect);
                    giveBack(living, effect);
                }
                theirs.remove(effect);
                living.setData(ESAttachments.GIVEN_MOB_EFFECTS, given.without(id));
            } else {
                // vanilla only ever raises a level, so a weaker one left behind the one that went is given afresh
                if (ours && level < was) {
                    living.removeEffect(effect);
                    giveBack(living, effect);
                }
                living.addEffect(new MobEffectInstance(effect, ticks, level, false, true, true));
                living.setData(ESAttachments.GIVEN_MOB_EFFECTS, given.with(id, level));
            }
        } finally {
            changing = false;
        }
        changed.run();
    }

    /** What vanilla had of {@code effect} from elsewhere, put back as it would be now. */
    private void giveBack(LivingEntity living, Holder<MobEffect> effect) {
        Theirs left = theirs.get(effect);
        if (left != null && !left.over(living)) {
            living.addEffect(left.instance(effect, living));
        }
    }

    /** {@code instance} of a held {@code effect} came from elsewhere: kept, to give back when the holds let go. */
    private void note(LivingEntity living, Holder<MobEffect> effect, MobEffectInstance instance) {
        if (!heldEffects().contains(effect)) {
            return;
        }
        Theirs now = Theirs.of(living, instance);
        theirs.merge(effect, now, (had, came) -> had.or(came, living));
    }

    /** Vanilla's {@code effect} on a body held here was given from elsewhere, or went: what is noted follows. */
    private static void heard(LivingEntity body, Holder<MobEffect> effect, @Nullable MobEffectInstance came) {
        if (body.level().isClientSide()) {
            return;
        }
        VanillaMobEffectHolds holds = HOLDING.get(body);
        if (holds == null || holds.changing) {
            return;
        }
        if (came != null) {
            holds.note(body, effect, came);
        } else {
            holds.theirs.remove(effect);
        }
    }

    @SubscribeEvent
    public static void onVanillaAdded(MobEffectEvent.Added event) {
        MobEffectInstance came = event.getEffectInstance();
        heard(event.getEntity(), came.getEffect(), came);
    }

    /**
     * Milk, a totem, a command, another mod: what vanilla had is gone, and what is held here with it, until the effect
     * holding it is refreshed or another holds it too.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onVanillaRemoved(MobEffectEvent.Remove event) {
        heard(event.getEntity(), event.getEffect(), null);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onVanillaExpired(MobEffectEvent.Expired event) {
        MobEffectInstance went = event.getEffectInstance();
        if (went != null) {
            heard(event.getEntity(), went.getEffect(), null);
        }
    }

    /** As long as {@code source} has left, or for good for one that never runs out. */
    private static int ticksLeft(ActiveEffect source) {
        return source.def().duration() == EffectDuration.HAS_DURATION
                ? Math.max(1, Math.round(source.remainingSeconds() * 20f))
                : MobEffectInstance.INFINITE_DURATION;
    }

    private static int longer(int a, int b) {
        if (a == MobEffectInstance.INFINITE_DURATION || b == MobEffectInstance.INFINITE_DURATION) {
            return MobEffectInstance.INFINITE_DURATION;
        }
        return Math.max(a, b);
    }

    @Nullable
    private static Holder<MobEffect> resolve(String effectId) {
        ResourceLocation id = ResourceLocation.tryParse(effectId);
        return id == null ? null : BuiltInRegistries.MOB_EFFECT.getHolder(id).orElse(null);
    }

    /**
     * An entity back in a level — from disk, a relog, another dimension — with vanilla effects written on it that
     * nothing here holds any more: those come off, when vanilla's is still the level that was given.
     *
     * @param live the holds of the body's ability system or of its parked effects, if it has either; what they hold is
     *     left alone
     */
    public static void onJoin(LivingEntity entity, @Nullable VanillaMobEffectHolds live) {
        Given given = entity.getData(ESAttachments.GIVEN_MOB_EFFECTS);
        if (given.isEmpty()) {
            return;
        }
        Given left = given;
        for (Map.Entry<ResourceLocation, Integer> entry : given.levels().entrySet()) {
            if (live != null && live.holds(entry.getKey())) {
                continue;
            }
            Holder<MobEffect> effect =
                    BuiltInRegistries.MOB_EFFECT.getHolder(entry.getKey()).orElse(null);
            MobEffectInstance current = effect == null ? null : entity.getEffect(effect);
            if (current != null && current.getAmplifier() == entry.getValue()) {
                entity.removeEffect(effect);
            }
            left = left.without(entry.getKey());
        }
        entity.setData(ESAttachments.GIVEN_MOB_EFFECTS, left);
    }

    @SubscribeEvent
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()
                || !(event.getEntity() instanceof LivingEntity living)
                || !living.hasData(ESAttachments.GIVEN_MOB_EFFECTS)) {
            return;
        }
        AbilitySystemComponent system = AbilitySystems.of(living);
        // a player through a portal is the same object, its parked effects still on it
        PlainBodyTarget parked = system == null ? PlainBodyEffects.of(living) : null;
        onJoin(
                living,
                system != null ? system.vanillaMobEffects() : parked == null ? null : parked.vanillaMobEffects());
    }
}
