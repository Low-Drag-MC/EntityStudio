package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.effects.ActiveEffects;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayCueEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueParameters;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESPackets;
import com.lowdragmc.entitystudio.runtime.entity.ESStateSync;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

/**
 * The cues of effects on a body with no ability system — a zombie, a cow, an end crystal — sent to everybody who sees
 * it, so a hit's spark and a poison's smoke play on a vanilla mob as on a body of ours.
 *
 * <p>An ability system's cues reach its copies through the effect list and its multicasts. A body with none has no
 * copies and nothing replicated ({@link PlainBodyEffects}), so every event of its effects' cues is sent as it happens:
 * the tags, the event and the parameters, played on each client by {@link GameplayCueManager} on the entity — kept by
 * the entity, played on the prefab it is drawn as when it has one. One that comes into view while a lasting
 * effect is on is told its loop ({@link #onStartTracking}), and so is a player whose own client has just made it again
 * ({@link #onChangedDimension}, {@link #onRespawn}): nobody starts tracking themselves.
 *
 * <p>Every removal is sent, with the tags the body still holds: a loop whose tag one of them matches goes on, as on a
 * body whose ability system still holds it — two effects playing one cue, or a child of the notify's tag still on.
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
     * Each of the effect's cues — to {@code only}, or to everybody who sees the body. Through {@link ESPackets}: a
     * connection that never opened the channel (a test's mock player) is skipped rather than thrown at inside a tick.
     *
     * @param held the body's tags, sent with a removal — the effect's own already taken off
     */
    private static void send(
            Entity body,
            EffectSpec spec,
            GameplayCueEvent event,
            Map<String, Float> modified,
            GameplayTagCountContainer held,
            @Nullable ServerPlayer only) {
        if (!(body.level() instanceof ServerLevel level)) {
            return;
        }
        List<ServerPlayer> to = only != null ? List.of(only) : ESStateSync.recipients(level, body);
        if (to.isEmpty()) {
            return;
        }
        String stillHeld =
                event == GameplayCueEvent.REMOVED ? held.explicitTags().write() : "";
        for (EffectCue cue : spec.def().cues()) {
            if (cue.tags().isEmpty()) {
                continue;
            }
            Payload payload = new Payload(
                    body.getId(),
                    cue.tags().write(),
                    event.ordinal(),
                    GameplayCueParameters.of(cue, spec.level(), spec.context(), modified)
                            .write(level),
                    stillHeld);
            for (ServerPlayer player : to) {
                ESPackets.sendTo(player, payload);
            }
        }
    }

    /** A player who starts seeing a body that has lasting effects on it is told their loops. */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            replay(event.getTarget(), player);
        }
    }

    /**
     * A player through a portal is the same body here, with its effects (they go with it), and a new one on its own
     * client, whose loops ended with the old: told them again, as a newcomer would be.
     */
    @SubscribeEvent
    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            replay(player, player);
        }
    }

    /**
     * The same for a player made again by a respawn — which today starts with nothing kept for it, as Minecraft's own
     * effects end with a death, so there is nothing to tell; said here so that a player whose effects did come along
     * would hear them.
     */
    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            replay(player, player);
        }
    }

    /** {@code body}'s lasting effects' loops, to {@code to}. */
    private static void replay(Entity body, ServerPlayer to) {
        PlainBodyTarget parked = PlainBodyEffects.of(body);
        if (parked == null) {
            return;
        }
        GameplayTagCountContainer held = parked.heldTags();
        parked.activeEffects().replayActiveCues(new ActiveEffects.Listener() {
            @Override
            public void gameplayCue(
                    EffectSpec spec, GameplayCueEvent cueEvent, Map<String, Float> modified, boolean sent) {
                send(body, spec, cueEvent, modified, held, to);
            }
        });
    }

    // ---- on the wire ----

    /**
     * @param entity     the body's network id
     * @param tags       the cue tags, as {@link GameplayTagContainer#write()}
     * @param event      the {@link GameplayCueEvent}'s ordinal
     * @param parameters {@link GameplayCueParameters#write}
     * @param stillHeld  with a removal, the tags the body still holds; empty otherwise
     */
    public record Payload(int entity, String tags, int event, CompoundTag parameters, String stillHeld)
            implements CustomPacketPayload {

        public static final Type<Payload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "plain_body_cue"));

        public static final StreamCodec<FriendlyByteBuf, Payload> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeVarInt(payload.entity);
                    buffer.writeUtf(payload.tags);
                    buffer.writeVarInt(payload.event);
                    buffer.writeNbt(payload.parameters);
                    buffer.writeUtf(payload.stillHeld);
                },
                buffer -> new Payload(
                        buffer.readVarInt(),
                        buffer.readUtf(),
                        buffer.readVarInt(),
                        buffer.readNbt(),
                        buffer.readUtf()));

        @Override
        public Type<Payload> type() {
            return TYPE;
        }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Payload.TYPE, Payload.STREAM_CODEC, PlainBodyCues::play);
    }

    /** On a client: the cue, on the entity — on the prefab it is drawn as when it has one. */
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
        PrefabInstance body = ESEntityRuntime.bodyTree(entity);
        GameplayCueParameters parameters = GameplayCueParameters.read(
                payload.parameters() == null ? new CompoundTag() : payload.parameters(),
                level,
                body == null ? null : body.root());
        GameplayCueManager.handle(
                entity,
                tags,
                GameplayCueEvent.values()[payload.event()],
                parameters,
                GameplayTagContainer.parse(payload.stillHeld()));
    }
}
