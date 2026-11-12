package com.lowdragmc.entitystudio.core.debug;

import com.lowdragmc.entitystudio.core.attributes.ModOp;
import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * One body's gameplay state, as a reading taken on the server — what the ability debugger draws, and the only form
 * it ever sees.
 *
 * <p>⚠️ Not read from the client's components: a client is never sent meta attributes, set-by-caller values,
 * captures, the local tag layer or which effects the server holds inhibited, and under Minimal (or Mixed, to anyone
 * but the owner) it holds no effects at all. In singleplayer, reading the integrated server's components from the
 * render thread would be a data race, so the same reading over the same channel serves both.
 *
 * <p>Read-only, as Unreal's GAS debug tools are.
 *
 * <p>Which component it is of travels in the envelope every reading of one component shares
 * ({@code ComponentReport}).
 *
 * @param cheats             the server's ability cheats as the reading was taken
 * @param attributes         every attribute, with what is acting on it
 * @param effects            every active effect
 * @param abilities          every granted ability
 * @param tags               every tag held, and from which layer
 * @param blockedAbilityTags what may not start, counted — Unreal's {@code BlockedAbilityTags}, which its
 *                           {@code showdebug abilitysystem} lists beside the owned tags
 *                           ({@code AbilitySystemComponent.cpp:2741-2759})
 */
public record AbilityDebugSnapshot(
        Cheats cheats,
        List<Attribute> attributes,
        List<Effect> effects,
        List<Ability> abilities,
        List<Tag> tags,
        List<BlockedTag> blockedAbilityTags) {

    /** The longest a task's own description may be — a mod's task could say anything, and the wire takes 32767. */
    public static final int TASK_TEXT_CAP = 200;

    /**
     * The ability cheats on the server — Unreal's {@code AbilitySystem.IgnoreCooldowns}, {@code AbilitySystem.IgnoreCosts}
     * and {@code AbilitySystem.GlobalAbilityScale} ({@code AbilitySystemGlobals.cpp:39-42}). Server-wide, not this
     * body's; on the reading because "why did that cost nothing" is asked looking at a body. Unreal's display has no
     * line for them.
     */
    public record Cheats(boolean ignoreCooldowns, boolean ignoreCosts, float globalAbilityScale) {

        public static final Cheats NONE = new Cheats(false, false, 1f);

        public static final StreamCodec<RegistryFriendlyByteBuf, Cheats> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL,
                Cheats::ignoreCooldowns,
                ByteBufCodecs.BOOL,
                Cheats::ignoreCosts,
                ByteBufCodecs.FLOAT,
                Cheats::globalAbilityScale,
                Cheats::new);

        /** Whether any is changing what happens. */
        public boolean anyOn() {
            return ignoreCooldowns || ignoreCosts || globalAbilityScale != 1f;
        }
    }

    /**
     * One term in an attribute's aggregator, and which effect put it there — {@code ActiveEffects.addModifiers}
     * passes the active effect's handle as the modifier's source. Unreal splits this across two tools
     * ({@code AbilitySystem.DebugIncludeModifiers} for the terms, the Gameplay Debugger for the effects) and neither
     * says which belongs to which.
     *
     * @param effectHandle the {@link Effect#handle()} that added it, or {@code 0} for a term nothing active accounts
     *                     for — a modifier that outlived its effect
     */
    public record Modifier(int effectHandle, ModOp op, float magnitude) {

        public static final StreamCodec<RegistryFriendlyByteBuf, Modifier> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT,
                Modifier::effectHandle,
                ByteBufCodecs.STRING_UTF8.map(ModOp::byName, ModOp::name),
                Modifier::op,
                ByteBufCodecs.FLOAT,
                Modifier::magnitude,
                Modifier::new);
    }

    /**
     * @param meta       a scratchpad that exists only inside one execution — shown because a non-zero one between
     *                   executions is a bug
     * @param replicated whether a client would have been told this one at all
     */
    public record Attribute(
            String id,
            float base,
            float current,
            float min,
            float max,
            boolean meta,
            boolean replicated,
            List<Modifier> modifiers) {

        private static final StreamCodec<RegistryFriendlyByteBuf, List<Modifier>> MODIFIERS =
                Modifier.STREAM_CODEC.apply(ByteBufCodecs.list());

        /**
         * ⚠️ By hand because {@code StreamCodec.composite} stops at six fields and this has eight. The write and read
         * order must match; only the round-trip test checks it.
         */
        public static final StreamCodec<RegistryFriendlyByteBuf, Attribute> STREAM_CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeUtf(value.id());
                    buffer.writeFloat(value.base());
                    buffer.writeFloat(value.current());
                    buffer.writeFloat(value.min());
                    buffer.writeFloat(value.max());
                    buffer.writeBoolean(value.meta());
                    buffer.writeBoolean(value.replicated());
                    MODIFIERS.encode(buffer, value.modifiers());
                },
                buffer -> new Attribute(
                        buffer.readUtf(),
                        buffer.readFloat(),
                        buffer.readFloat(),
                        buffer.readFloat(),
                        buffer.readFloat(),
                        buffer.readBoolean(),
                        buffer.readBoolean(),
                        MODIFIERS.decode(buffer)));

        /** Whether anything is acting on it — the one glance that says "this number is not the base". */
        public boolean isModified() {
            return base != current;
        }
    }

    /**
     * One of an effect's own modifiers and what one stack of it is worth now — Unreal's {@code Mod:} line under each
     * effect ({@code AbilitySystemComponent.cpp:2926-2941}), worked out whatever its tag requirements say, as Unreal's is.
     */
    public record EffectMod(String attribute, ModOp op, float magnitude) {

        public static final StreamCodec<RegistryFriendlyByteBuf, EffectMod> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8,
                EffectMod::attribute,
                ByteBufCodecs.STRING_UTF8.map(ModOp::byName, ModOp::name),
                EffectMod::op,
                ByteBufCodecs.FLOAT,
                EffectMod::magnitude,
                EffectMod::new);
    }

    /**
     * @param handle      what {@link Modifier#effectHandle()} points at
     * @param remaining   seconds left; negative for one that never expires
     * @param inhibited   dormant — on the body, granting its tags, doing nothing
     * @param grantedTags what it grants, its application's included — Unreal's {@code Granted Tags} line
     * @param mods        its modifiers, one stack's worth each
     */
    public record Effect(
            int handle,
            String id,
            float remaining,
            float duration,
            float period,
            float untilNextTick,
            int stacks,
            int level,
            boolean inhibited,
            int sourceId,
            List<String> grantedTags,
            List<EffectMod> mods) {

        private static final StreamCodec<ByteBuf, List<String>> STRINGS =
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list());
        private static final StreamCodec<RegistryFriendlyByteBuf, List<EffectMod>> MODS =
                EffectMod.STREAM_CODEC.apply(ByteBufCodecs.list());

        /** ⚠️ By hand, for the reason {@link Attribute#STREAM_CODEC} gives — twelve fields, six allowed. */
        public static final StreamCodec<RegistryFriendlyByteBuf, Effect> STREAM_CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeVarInt(value.handle());
                    buffer.writeUtf(value.id());
                    buffer.writeFloat(value.remaining());
                    buffer.writeFloat(value.duration());
                    buffer.writeFloat(value.period());
                    buffer.writeFloat(value.untilNextTick());
                    buffer.writeVarInt(value.stacks());
                    buffer.writeVarInt(value.level());
                    buffer.writeBoolean(value.inhibited());
                    buffer.writeVarInt(value.sourceId());
                    STRINGS.encode(buffer, value.grantedTags());
                    MODS.encode(buffer, value.mods());
                },
                buffer -> new Effect(
                        buffer.readVarInt(),
                        buffer.readUtf(),
                        buffer.readFloat(),
                        buffer.readFloat(),
                        buffer.readFloat(),
                        buffer.readFloat(),
                        buffer.readVarInt(),
                        buffer.readVarInt(),
                        buffer.readBoolean(),
                        buffer.readVarInt(),
                        STRINGS.decode(buffer),
                        MODS.decode(buffer)));

        public Effect {
            grantedTags = grantedTags == null ? List.of() : List.copyOf(grantedTags);
            mods = mods == null ? List.of() : List.copyOf(mods);
        }
    }

    /**
     * One run of an ability — Unreal's ability instance, how it stands with the other side and the tasks it is waiting on,
     * each as it describes itself ({@code AbilitySystemComponent.cpp:3043-3062}).
     *
     * @param mode  Unreal's {@code ActivationMode}: Authority, Predicting, Confirmed…
     * @param tasks each running task's {@code GetDebugString}
     */
    public record Run(String mode, List<String> tasks) {

        public static final StreamCodec<RegistryFriendlyByteBuf, Run> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8,
                Run::mode,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()),
                Run::tasks,
                Run::new);

        public Run {
            tasks = tasks == null ? List.of() : List.copyOf(tasks);
        }
    }

    /**
     * What Unreal's {@code showdebug abilitysystem} says of each granted ability ({@code AbilitySystemComponent.cpp:
     * 2987-3041}).
     *
     * @param activeCount       how many runs of it are going — Unreal's {@code ActiveCount}
     * @param blockedBy         why it cannot be activated right now, or empty when it can
     * @param inputId           the input it is bound to; -1 for none
     * @param inputPressed      whether that input is held — Unreal's {@code InputPressed}
     * @param inputBlocked      whether that input is blocked — Unreal's {@code InputBlocked}
     * @param cooldownRemaining seconds left on its cooldown; 0 for none, negative for one that never runs out
     * @param cooldownDuration  how long that cooldown is
     * @param grantingEffect    the handle of the effect that granted it, 0 for none — the {@code Granting Effect} of
     *                          Unreal's Visual Logger snapshot ({@code AbilitySystemComponent.cpp:2041-2051})
     * @param runs              each run going
     */
    public record Ability(
            String id,
            int level,
            int activeCount,
            String blockedBy,
            int inputId,
            boolean inputPressed,
            boolean inputBlocked,
            float cooldownRemaining,
            float cooldownDuration,
            int grantingEffect,
            List<Run> runs) {

        private static final StreamCodec<RegistryFriendlyByteBuf, List<Run>> RUNS =
                Run.STREAM_CODEC.apply(ByteBufCodecs.list());

        /** ⚠️ By hand, for the reason {@link Attribute#STREAM_CODEC} gives — eleven fields, six allowed. */
        public static final StreamCodec<RegistryFriendlyByteBuf, Ability> STREAM_CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeUtf(value.id());
                    buffer.writeVarInt(value.level());
                    buffer.writeVarInt(value.activeCount());
                    buffer.writeUtf(value.blockedBy());
                    buffer.writeVarInt(value.inputId());
                    buffer.writeBoolean(value.inputPressed());
                    buffer.writeBoolean(value.inputBlocked());
                    buffer.writeFloat(value.cooldownRemaining());
                    buffer.writeFloat(value.cooldownDuration());
                    buffer.writeVarInt(value.grantingEffect());
                    RUNS.encode(buffer, value.runs());
                },
                buffer -> new Ability(
                        buffer.readUtf(),
                        buffer.readVarInt(),
                        buffer.readVarInt(),
                        buffer.readUtf(),
                        buffer.readVarInt(),
                        buffer.readBoolean(),
                        buffer.readBoolean(),
                        buffer.readFloat(),
                        buffer.readFloat(),
                        buffer.readVarInt(),
                        RUNS.decode(buffer)));

        public Ability {
            blockedBy = blockedBy == null ? "" : blockedBy;
            runs = runs == null ? List.of() : List.copyOf(runs);
        }

        /** Whether any run of it is going — Unreal's {@code IsActive}, an active count above none. */
        public boolean active() {
            return activeCount > 0;
        }
    }

    /**
     * One tag nothing may start with, and how many are saying so.
     *
     * @param byEffect whether effects on the body say so — Block Abilities With Tags — rather than abilities running
     */
    public record BlockedTag(String name, int count, boolean byEffect) {

        public static final StreamCodec<RegistryFriendlyByteBuf, BlockedTag> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8,
                BlockedTag::name,
                ByteBufCodecs.VAR_INT,
                BlockedTag::count,
                ByteBufCodecs.BOOL,
                BlockedTag::byEffect,
                BlockedTag::new);
    }

    /**
     * @param count      how many things are holding it
     * @param replicated false for the local layer (effects grant into it), which a client is not sent
     */
    public record Tag(String name, int count, boolean replicated) {

        public static final StreamCodec<RegistryFriendlyByteBuf, Tag> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8,
                Tag::name,
                ByteBufCodecs.VAR_INT,
                Tag::count,
                ByteBufCodecs.BOOL,
                Tag::replicated,
                Tag::new);
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, AbilityDebugSnapshot> STREAM_CODEC = StreamCodec.composite(
            Cheats.STREAM_CODEC,
            AbilityDebugSnapshot::cheats,
            Attribute.STREAM_CODEC.apply(ByteBufCodecs.list()),
            AbilityDebugSnapshot::attributes,
            Effect.STREAM_CODEC.apply(ByteBufCodecs.list()),
            AbilityDebugSnapshot::effects,
            Ability.STREAM_CODEC.apply(ByteBufCodecs.list()),
            AbilityDebugSnapshot::abilities,
            Tag.STREAM_CODEC.apply(ByteBufCodecs.list()),
            AbilityDebugSnapshot::tags,
            BlockedTag.STREAM_CODEC.apply(ByteBufCodecs.list()),
            AbilityDebugSnapshot::blockedAbilityTags,
            AbilityDebugSnapshot::new);

    public AbilityDebugSnapshot {
        cheats = cheats == null ? Cheats.NONE : cheats;
        attributes = attributes == null ? List.of() : List.copyOf(attributes);
        effects = effects == null ? List.of() : List.copyOf(effects);
        abilities = abilities == null ? List.of() : List.copyOf(abilities);
        tags = tags == null ? List.of() : List.copyOf(tags);
        blockedAbilityTags = blockedAbilityTags == null ? List.of() : List.copyOf(blockedAbilityTags);
    }

    public boolean hasAnything() {
        return !attributes.isEmpty()
                || !effects.isEmpty()
                || !abilities.isEmpty()
                || !tags.isEmpty()
                || !blockedAbilityTags.isEmpty();
    }

    /** The effect with this handle, or null — what granted an ability, say. */
    public Effect effectOf(int handle) {
        for (Effect effect : effects) {
            if (effect.handle() == handle) {
                return effect;
            }
        }
        return null;
    }

    /** The effect a modifier came from, for the line that explains a number. */
    public Effect effectOf(Modifier modifier) {
        return effectOf(modifier.effectHandle());
    }
}
