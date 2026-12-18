package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.effects.ActiveEffects;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayCueEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueParameters;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

/**
 * The cues of effects on a body with no ability system — a zombie, a cow, an end crystal — sent to everybody who sees
 * it, so a hit's spark and a poison's smoke play on a vanilla mob as on a body of ours.
 *
 * <p>An ability system's cues reach its copies through the effect list and its multicasts. A body with none has no
 * copies and nothing replicated ({@link PlainBodyEffects}), so every event of its effects' cues is sent as it happens:
 * the tags, the event and the parameters, played on each client by {@link GameplayCueManager} — on the entity's prefab
 * when it carries one, else on the entity itself. One that comes into view while a lasting effect is on is told its
 * loop ({@link #onStartTracking}). A cue's removal is sent only once the last effect playing it has come off, as an
 * ability system's copy waits for its tags to go.
 *
 * @implNote Unreal plays nothing on an actor without an ability system unless asked locally
 *     ({@code UGameplayCueFunctionLibrary::ExecuteGameplayCueOnActor} without one takes the non-replicated path), and an
 *     effect cannot land on one at all. Here an effect does land on such a body ({@link PlainBodyTarget}), and a cue
 *     that played only on the server would be a cue nobody sees.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class PlainBodyCues {

    private PlainBodyCues() {}

    /** What {@code body}'s effects tell: their cues, to everybody who sees it. {@code held} is the body's tags. */
    static ActiveEffects.Listener listener(Entity body, GameplayTagCountContainer held) {
        return new ActiveEffects.Listener() {
            @Override
            public void gameplayCue(
                    EffectSpec spec, GameplayCueEvent event, Map<String, Float> modified, boolean sent) {
                send(body, spec, event, modified, held, null);
            }
        };
    }

    /**
     * Each of the effect's cues — to {@code only}, or to everybody who sees the body.
     *
     * @param held the body's tags: a cue's tag one is still held by another effect is not taken off
     */
    private static void send(
            Entity body,
            EffectSpec spec,
            GameplayCueEvent event,
            Map<String, Float> modified,
            GameplayTagCountContainer held,
            @Nullable ServerPlayer only) {
        Level level = body.level();
        if (level.isClientSide()) {
            return;
        }
        for (EffectCue cue : spec.def().cues()) {
            GameplayTagContainer tags = cue.tags();
            if (event == GameplayCueEvent.REMOVED) {
                GameplayTagContainer off = new GameplayTagContainer();
                for (GameplayTag tag : tags) {
                    if (!held.hasTag(tag)) {
                        off.add(tag);
                    }
                }
                tags = off;
            }
            if (tags.isEmpty()) {
                continue;
            }
            Payload payload = new Payload(
                    body.getId(),
                    tags.write(),
                    event.ordinal(),
                    GameplayCueParameters.of(cue, spec.level(), spec.context(), modified)
                            .write(level));
            if (only != null) {
                PacketDistributor.sendToPlayer(only, payload);
            } else {
                PacketDistributor.sendToPlayersTrackingEntityAndSelf(body, payload);
            }
        }
    }

    /** A player who starts seeing a body that has lasting effects on it is told their loops. */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        PlainBodyTarget parked = PlainBodyEffects.of(event.getTarget());
        if (parked == null) {
            return;
        }
        Entity body = event.getTarget();
        GameplayTagCountContainer held = parked.heldTags();
        parked.activeEffects().replayActiveCues(new ActiveEffects.Listener() {
            @Override
            public void gameplayCue(
                    EffectSpec spec, GameplayCueEvent cueEvent, Map<String, Float> modified, boolean sent) {
                send(body, spec, cueEvent, modified, held, player);
            }
        });
    }

    // ---- on the wire ----

    /**
     * @param entity     the body's network id
     * @param tags       the cue tags, as {@link GameplayTagContainer#write()}
     * @param event      the {@link GameplayCueEvent}'s ordinal
     * @param parameters {@link GameplayCueParameters#write}
     */
    public record Payload(int entity, String tags, int event, CompoundTag parameters) implements CustomPacketPayload {

        public static final Type<Payload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "plain_body_cue"));

        public static final StreamCodec<FriendlyByteBuf, Payload> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeVarInt(payload.entity);
                    buffer.writeUtf(payload.tags);
                    buffer.writeVarInt(payload.event);
                    buffer.writeNbt(payload.parameters);
                },
                buffer -> new Payload(buffer.readVarInt(), buffer.readUtf(), buffer.readVarInt(), buffer.readNbt()));

        @Override
        public Type<Payload> type() {
            return TYPE;
        }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Payload.TYPE, Payload.STREAM_CODEC, PlainBodyCues::play);
    }

    /** On a client: the cue, on the entity's prefab when it carries one, else on the entity. */
    private static void play(Payload payload, IPayloadContext context) {
        Level level = context.player().level();
        Entity entity = level.getEntity(payload.entity());
        GameplayTagContainer tags = GameplayTagContainer.parse(payload.tags());
        if (entity == null
                || tags.isEmpty()
                || payload.event() < 0
                || payload.event() >= GameplayCueEvent.values().length) {
            return;
        }
        GameplayCueEvent event = GameplayCueEvent.values()[payload.event()];
        ESObject body = bodyOf(entity);
        GameplayCueParameters parameters = GameplayCueParameters.read(
                payload.parameters() == null ? new CompoundTag() : payload.parameters(), level, body);
        if (body != null) {
            GameplayCueManager.handle(body, tags, event, parameters);
        } else {
            GameplayCueManager.handle(entity, tags, event, parameters);
        }
    }

    /** The body prefab the entity carries, or the first it carries; null for none. */
    @Nullable
    private static ESObject bodyOf(Entity entity) {
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        if (runtime == null) {
            return null;
        }
        PrefabInstance body = runtime.instance(ESMount.BODY);
        if (body != null) {
            return body.root();
        }
        List<PrefabInstance> all = runtime.all();
        return all.isEmpty() ? null : all.getFirst().root();
    }
}
