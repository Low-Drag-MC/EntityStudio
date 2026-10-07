package com.lowdragmc.entitystudio.core.debug;

import com.lowdragmc.entitystudio.core.attributes.ModOp;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.List;

/**
 * <b>One body's gameplay state, as a reading</b> — what the attribute debugger draws, and the only
 * form it ever sees.
 *
 * <h2>⚠️⚠️⚠️ Why this exists at all, rather than the debugger reading the components</h2>
 *
 * <p><b>The client does not have the answer.</b> What an {@code AbilitySystemComponent} replicates
 * ({@code defineState}) is its tags, its attributes' <b>base</b> values and — under Full, or to the
 * owner under Mixed — copies of its active effects, from which a client works out their modifiers and
 * tags. It never replicates meta attributes ({@code replicate = false} by definition), set-by-caller
 * values, captures, the local tag layer, or which effects the <b>server</b> holds inhibited; and under
 * Minimal, or Mixed to anyone but the owner, a client holds no effects at all. So on a client:
 *
 * <ul>
 *   <li>{@code current} is only as right as the copies it was sent;</li>
 *   <li>the effects list may be <b>empty</b>, depending on the mode;</li>
 *   <li>"which effect made this number what it is", as the server sees it, <b>does not exist</b>.</li>
 * </ul>
 *
 * <p>A debugger built on what the client holds would show what that client happens to be told. So
 * the server takes this reading and sends it.
 *
 * <p>⚠️ <b>And singleplayer does not escape it.</b> The integrated server runs on its own thread;
 * reading its components from the render thread is a data race whatever the numbers look like. The
 * same reading, over the same channel, is the answer on both.
 *
 * <p>⚠️ <b>Read-only, deliberately.</b> Unreal's two GAS debug tools are both read-only too, and
 * making this one writable would mean a permission model, a rollback story and an argument with
 * prediction — for a window whose job is to answer "why is this number 17".
 *
 * <p>Which component it is of is not here: it travels in the envelope every reading of one component
 * shares ({@code ComponentReport}).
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
public record AbilityDebugSnapshot(Cheats cheats,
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
     * body's; on the reading because "why did that cost nothing" is asked looking at a body — Unreal's display has no
     * line for them, so this one is ours.
     */
    public record Cheats(boolean ignoreCooldowns, boolean ignoreCosts, float globalAbilityScale) {

        public static final Cheats NONE = new Cheats(false, false, 1f);

        public static final StreamCodec<RegistryFriendlyByteBuf, Cheats> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.BOOL, Cheats::ignoreCooldowns,
                        ByteBufCodecs.BOOL, Cheats::ignoreCosts,
                        ByteBufCodecs.FLOAT, Cheats::globalAbilityScale,
                        Cheats::new);

        /** Whether any is changing what happens. */
        public boolean anyOn() {
            return ignoreCooldowns || ignoreCosts || globalAbilityScale != 1f;
        }
    }

    /**
     * One term in an attribute's aggregator — <b>and which effect put it there</b>.
     *
     * <p>⚠️ The link is free and nobody had used it: {@code ActiveEffects.addModifiers} passes the
     * {@link Effect#handle() active effect's handle} as the modifier's source
     * ({@code attributes.addModifier(effect.handle(), …)}), so every term already knows its effect.
     * Unreal has the same information and splits it across two tools that cannot be shown together —
     * {@code AbilitySystem.DebugIncludeModifiers} draws the terms, the Gameplay Debugger draws the
     * effects, and neither says which belongs to which.
     *
     * @param effectHandle the {@link Effect#handle()} that added it, or {@code 0} for a term nothing
     *                     active accounts for — which is itself worth seeing, because it means a
     *                     modifier outlived the effect that added it
     */
    public record Modifier(int effectHandle, ModOp op, float magnitude) {

        public static final StreamCodec<RegistryFriendlyByteBuf, Modifier> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.VAR_INT, Modifier::effectHandle,
                        ByteBufCodecs.STRING_UTF8.map(ModOp::byName, ModOp::name), Modifier::op,
                        ByteBufCodecs.FLOAT, Modifier::magnitude,
                        Modifier::new);
    }

    /**
     * @param meta       ⚠️ a scratchpad that exists only inside one execution. It is shown because a
     *                   non-zero one <b>between</b> executions is a bug worth seeing, not because an
     *                   author is meant to watch it
     * @param replicated whether a client would have been told this one at all — the honest marker on
     *                   the panel
     */
    public record Attribute(String id, float base, float current, float min, float max,
                            boolean meta, boolean replicated, List<Modifier> modifiers) {

        private static final StreamCodec<RegistryFriendlyByteBuf, List<Modifier>> MODIFIERS =
                Modifier.STREAM_CODEC.apply(ByteBufCodecs.list());

        /**
         * ⚠️ Written out by hand because {@code StreamCodec.composite} stops at <b>six</b> fields
         * and this has eight. The order below is the contract between the two halves and nothing
         * checks it at compile time — which is why there is a round-trip test.
         */
        public static final StreamCodec<RegistryFriendlyByteBuf, Attribute> STREAM_CODEC =
                StreamCodec.of((buffer, value) -> {
                    buffer.writeUtf(value.id());
                    buffer.writeFloat(value.base());
                    buffer.writeFloat(value.current());
                    buffer.writeFloat(value.min());
                    buffer.writeFloat(value.max());
                    buffer.writeBoolean(value.meta());
                    buffer.writeBoolean(value.replicated());
                    MODIFIERS.encode(buffer, value.modifiers());
                }, buffer -> new Attribute(buffer.readUtf(),
                        buffer.readFloat(), buffer.readFloat(), buffer.readFloat(), buffer.readFloat(),
                        buffer.readBoolean(), buffer.readBoolean(), MODIFIERS.decode(buffer)));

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

        public static final StreamCodec<RegistryFriendlyByteBuf, EffectMod> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.STRING_UTF8, EffectMod::attribute,
                        ByteBufCodecs.STRING_UTF8.map(ModOp::byName, ModOp::name), EffectMod::op,
                        ByteBufCodecs.FLOAT, EffectMod::magnitude,
                        EffectMod::new);
    }

    /**
     * @param handle      what {@link Modifier#effectHandle()} points at
     * @param remaining   seconds left; negative for one that never expires
     * @param inhibited   dormant — on the body, granting its tags, doing nothing
     * @param grantedTags what it grants, its application's included — Unreal's {@code Granted Tags} line
     * @param mods        its modifiers, one stack's worth each
     */
    public record Effect(int handle, String id, float remaining, float duration, float period,
                         float untilNextTick, int stacks, int level, boolean inhibited, int sourceId,
                         List<String> grantedTags, List<EffectMod> mods) {

        private static final StreamCodec<io.netty.buffer.ByteBuf, List<String>> STRINGS =
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list());
        private static final StreamCodec<RegistryFriendlyByteBuf, List<EffectMod>> MODS =
                EffectMod.STREAM_CODEC.apply(ByteBufCodecs.list());

        /** ⚠️ By hand, for the reason {@link Attribute#STREAM_CODEC} gives — twelve fields, six allowed. */
        public static final StreamCodec<RegistryFriendlyByteBuf, Effect> STREAM_CODEC =
                StreamCodec.of((buffer, value) -> {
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
                }, buffer -> new Effect(buffer.readVarInt(), buffer.readUtf(),
                        buffer.readFloat(), buffer.readFloat(), buffer.readFloat(), buffer.readFloat(),
                        buffer.readVarInt(), buffer.readVarInt(), buffer.readBoolean(),
                        buffer.readVarInt(), STRINGS.decode(buffer), MODS.decode(buffer)));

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

        public static final StreamCodec<RegistryFriendlyByteBuf, Run> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.STRING_UTF8, Run::mode,
                        ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Run::tasks,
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
    public record Ability(String id, int level, int activeCount, String blockedBy, int inputId, boolean inputPressed,
                          boolean inputBlocked, float cooldownRemaining, float cooldownDuration, int grantingEffect,
                          List<Run> runs) {

        private static final StreamCodec<RegistryFriendlyByteBuf, List<Run>> RUNS =
                Run.STREAM_CODEC.apply(ByteBufCodecs.list());

        /** ⚠️ By hand, for the reason {@link Attribute#STREAM_CODEC} gives — eleven fields, six allowed. */
        public static final StreamCodec<RegistryFriendlyByteBuf, Ability> STREAM_CODEC =
                StreamCodec.of((buffer, value) -> {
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
                }, buffer -> new Ability(buffer.readUtf(), buffer.readVarInt(), buffer.readVarInt(), buffer.readUtf(),
                        buffer.readVarInt(), buffer.readBoolean(), buffer.readBoolean(), buffer.readFloat(),
                        buffer.readFloat(), buffer.readVarInt(), RUNS.decode(buffer)));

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

        public static final StreamCodec<RegistryFriendlyByteBuf, BlockedTag> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.STRING_UTF8, BlockedTag::name,
                        ByteBufCodecs.VAR_INT, BlockedTag::count,
                        ByteBufCodecs.BOOL, BlockedTag::byEffect,
                        BlockedTag::new);
    }

    /**
     * @param count      how many things are holding it — a tag is a counter, and "granted twice,
     *                   removed once" is a real state
     * @param replicated ⚠️ the local layer is <b>not</b> replicated (effects grant into it), so this
     *                   is the marker that says "a client would not have known about this one"
     */
    public record Tag(String name, int count, boolean replicated) {

        public static final StreamCodec<RegistryFriendlyByteBuf, Tag> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.STRING_UTF8, Tag::name,
                        ByteBufCodecs.VAR_INT, Tag::count,
                        ByteBufCodecs.BOOL, Tag::replicated,
                        Tag::new);
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, AbilityDebugSnapshot> STREAM_CODEC =
            StreamCodec.composite(
                    Cheats.STREAM_CODEC, AbilityDebugSnapshot::cheats,
                    Attribute.STREAM_CODEC.apply(ByteBufCodecs.list()), AbilityDebugSnapshot::attributes,
                    Effect.STREAM_CODEC.apply(ByteBufCodecs.list()), AbilityDebugSnapshot::effects,
                    Ability.STREAM_CODEC.apply(ByteBufCodecs.list()), AbilityDebugSnapshot::abilities,
                    Tag.STREAM_CODEC.apply(ByteBufCodecs.list()), AbilityDebugSnapshot::tags,
                    BlockedTag.STREAM_CODEC.apply(ByteBufCodecs.list()), AbilityDebugSnapshot::blockedAbilityTags,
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
        return !attributes.isEmpty() || !effects.isEmpty() || !abilities.isEmpty() || !tags.isEmpty()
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
