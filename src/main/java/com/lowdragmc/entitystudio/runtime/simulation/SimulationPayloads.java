package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** The editor asking for a simulation, and the server saying where it stands (doc 63 §5.5). */
public final class SimulationPayloads {

    /** The prefab of a request about the running simulation. */
    public static final ResourceLocation NO_PREFAB = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "none");

    private SimulationPayloads() {
    }

    public enum Action {
        START,
        STOP,
        /** A prefab was saved: build the sandbox's trees again. */
        RELOAD,
        PAUSE,
        RESUME,
        /** One tick on while paused: Unreal's Frame Skip. */
        STEP;

        public static final StreamCodec<ByteBuf, Action> STREAM_CODEC =
                ByteBufCodecs.idMapper(i -> values()[i], Enum::ordinal);
    }

    public record Request(Action action, ResourceLocation prefab, SimulationMode mode, SimulationStage stage)
            implements CustomPacketPayload {

        public static final Type<Request> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "simulation_request"));

        public static final StreamCodec<ByteBuf, Request> STREAM_CODEC = StreamCodec.composite(
                Action.STREAM_CODEC, Request::action,
                ResourceLocation.STREAM_CODEC, Request::prefab,
                SimulationMode.STREAM_CODEC, Request::mode,
                SimulationStage.STREAM_CODEC, Request::stage,
                Request::new);

        public static Request start(ResourceLocation prefab, SimulationMode mode, SimulationStage stage) {
            return new Request(Action.START, prefab, mode, stage);
        }

        public static Request of(Action action) {
            return new Request(action, NO_PREFAB, SimulationMode.PLAY, SimulationStage.FLAT);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** @param refusal the lang key of why a request was turned down, empty when none was */
    public record State(boolean active, ResourceLocation prefab, SimulationMode mode, SimulationStage stage,
                        String refusal, String refusalArg) implements CustomPacketPayload {

        public static final State INACTIVE =
                new State(false, NO_PREFAB, SimulationMode.PLAY, SimulationStage.FLAT, "", "");

        public static final Type<State> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "simulation_state"));

        public static final StreamCodec<ByteBuf, State> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, State::active,
                ResourceLocation.STREAM_CODEC, State::prefab,
                SimulationMode.STREAM_CODEC, State::mode,
                SimulationStage.STREAM_CODEC, State::stage,
                ByteBufCodecs.STRING_UTF8, State::refusal,
                ByteBufCodecs.STRING_UTF8, State::refusalArg,
                State::new);

        static State of(SimulationSnapshot snapshot) {
            return new State(true, snapshot.prefab(), snapshot.mode(), snapshot.stage(), "", "");
        }

        State refusing(String key, String arg) {
            return new State(active, prefab, mode, stage, key, arg);
        }

        public boolean refused() {
            return !refusal.isEmpty();
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
