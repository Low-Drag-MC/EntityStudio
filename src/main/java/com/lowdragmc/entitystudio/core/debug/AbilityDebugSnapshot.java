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
 * @param entityId   the entity this reading is of, so a client can match it to what it is looking at
 * @param name       what to call it in a list
 * @param attributes every attribute, with what is acting on it
 * @param effects    every active effect
 * @param abilities  every granted ability
 * @param tags       every tag held, and from which layer
 */
public record AbilityDebugSnapshot(int entityId, String name,
                                   List<Attribute> attributes,
                                   List<Effect> effects,
                                   List<Ability> abilities,
                                   List<Tag> tags) {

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
     * @param handle    what {@link Modifier#effectHandle()} points at
     * @param remaining seconds left; negative for one that never expires
     * @param inhibited dormant — on the body, granting its tags, doing nothing
     */
    public record Effect(int handle, String id, float remaining, float duration, float period,
                         float untilNextTick, int stacks, int level, boolean inhibited, int sourceId) {

        /** ⚠️ By hand, for the reason {@link Attribute#STREAM_CODEC} gives — ten fields, six allowed. */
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
                }, buffer -> new Effect(buffer.readVarInt(), buffer.readUtf(),
                        buffer.readFloat(), buffer.readFloat(), buffer.readFloat(), buffer.readFloat(),
                        buffer.readVarInt(), buffer.readVarInt(), buffer.readBoolean(),
                        buffer.readVarInt()));
    }

    /** @param blockedBy why it cannot be activated right now, or empty when it can */
    public record Ability(String id, int level, boolean active, String blockedBy) {

        public static final StreamCodec<RegistryFriendlyByteBuf, Ability> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.STRING_UTF8, Ability::id,
                        ByteBufCodecs.VAR_INT, Ability::level,
                        ByteBufCodecs.BOOL, Ability::active,
                        ByteBufCodecs.STRING_UTF8, Ability::blockedBy,
                        Ability::new);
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
                    ByteBufCodecs.VAR_INT, AbilityDebugSnapshot::entityId,
                    ByteBufCodecs.STRING_UTF8, AbilityDebugSnapshot::name,
                    Attribute.STREAM_CODEC.apply(ByteBufCodecs.list()), AbilityDebugSnapshot::attributes,
                    Effect.STREAM_CODEC.apply(ByteBufCodecs.list()), AbilityDebugSnapshot::effects,
                    Ability.STREAM_CODEC.apply(ByteBufCodecs.list()), AbilityDebugSnapshot::abilities,
                    Tag.STREAM_CODEC.apply(ByteBufCodecs.list()), AbilityDebugSnapshot::tags,
                    AbilityDebugSnapshot::new);

    public AbilityDebugSnapshot {
        name = name == null ? "" : name;
        attributes = attributes == null ? List.of() : List.copyOf(attributes);
        effects = effects == null ? List.of() : List.copyOf(effects);
        abilities = abilities == null ? List.of() : List.copyOf(abilities);
        tags = tags == null ? List.of() : List.copyOf(tags);
    }

    /** A reading of a body that has no ability system — so the panel can say so rather than blank. */
    public static AbilityDebugSnapshot empty(int entityId, String name) {
        return new AbilityDebugSnapshot(entityId, name, List.of(), List.of(), List.of(), List.of());
    }

    public boolean hasAnything() {
        return !attributes.isEmpty() || !effects.isEmpty() || !abilities.isEmpty() || !tags.isEmpty();
    }

    /** The effect a modifier came from, for the line that explains a number. */
    public Effect effectOf(Modifier modifier) {
        for (Effect effect : effects) {
            if (effect.handle() == modifier.effectHandle()) {
                return effect;
            }
        }
        return null;
    }
}
