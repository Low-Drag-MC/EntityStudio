package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.debug.ObjectAddress;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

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

    private static final StreamCodec<ByteBuf, Vec3> VEC3 = StreamCodec.composite(
            ByteBufCodecs.DOUBLE, Vec3::x, ByteBufCodecs.DOUBLE, Vec3::y, ByteBufCodecs.DOUBLE, Vec3::z, Vec3::new);

    /** A change to what is in the sandbox, made from the editor's Game view (doc 63 §11.12). */
    public record Change(Kind kind, ResourceLocation prefab, int entity, Vec3 position, float yaw)
            implements CustomPacketPayload {

        public enum Kind {
            /** The prefab put down at the position. */
            PLACE,
            /** The entity taken out. */
            REMOVE,
            /** The entity put at the position, facing the yaw. */
            MOVE;

            public static final StreamCodec<ByteBuf, Kind> STREAM_CODEC =
                    ByteBufCodecs.idMapper(i -> values()[i], Enum::ordinal);
        }

        public static final Type<Change> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "simulation_change"));

        public static final StreamCodec<ByteBuf, Change> STREAM_CODEC = StreamCodec.composite(
                Kind.STREAM_CODEC, Change::kind,
                ResourceLocation.STREAM_CODEC, Change::prefab,
                ByteBufCodecs.VAR_INT, Change::entity,
                VEC3, Change::position,
                ByteBufCodecs.FLOAT, Change::yaw,
                Change::new);

        public static Change place(ResourceLocation prefab, Vec3 at) {
            return new Change(Kind.PLACE, prefab, -1, at, 0f);
        }

        public static Change remove(int entity) {
            return new Change(Kind.REMOVE, NO_PREFAB, entity, Vec3.ZERO, 0f);
        }

        public static Change move(int entity, Vec3 at, float yaw) {
            return new Change(Kind.MOVE, NO_PREFAB, entity, at, yaw);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** What a {@link Change} placed, to its editor: selected once it has arrived, as Unreal selects what is dropped. */
    public record Placed(int entity) implements CustomPacketPayload {

        public static final Type<Placed> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "simulation_placed"));

        public static final StreamCodec<ByteBuf, Placed> STREAM_CODEC =
                ByteBufCodecs.VAR_INT.map(Placed::new, Placed::entity);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** The object whose server copy the editor's Inspector shows (doc 63 §11.15); none to stop. */
    public record Inspect(Optional<ObjectAddress> address) implements CustomPacketPayload {

        public static final Inspect NONE = new Inspect(Optional.empty());

        public static final Type<Inspect> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "simulation_inspect"));

        public static final StreamCodec<ByteBuf, Inspect> STREAM_CODEC =
                ByteBufCodecs.optional(ObjectAddress.STREAM_CODEC).map(Inspect::new, Inspect::address);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * @param object none when the server has no such object
     * @param edit   the watcher's last {@link Edit#sequence()} applied when this was read: a copy older than an edit the
     *               editor sent would undo it
     */
    public record ServerCopy(ObjectAddress address, Optional<CompoundTag> object, int edit)
            implements CustomPacketPayload {

        public static final Type<ServerCopy> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "simulation_server_copy"));

        public static final StreamCodec<ByteBuf, ServerCopy> STREAM_CODEC = StreamCodec.composite(
                ObjectAddress.STREAM_CODEC, ServerCopy::address,
                ByteBufCodecs.optional(ByteBufCodecs.COMPOUND_TAG), ServerCopy::object,
                ByteBufCodecs.VAR_INT, ServerCopy::edit,
                ServerCopy::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * One property edited on the server's copy: see {@link ServerCopies#apply}.
     *
     * @param sequence counts the editor's edits, so a copy read before this one was applied can be told apart
     */
    public record Edit(ObjectAddress address, Optional<UUID> component, List<String> path, CompoundTag data,
                       int sequence) implements CustomPacketPayload {

        public static final Type<Edit> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "simulation_edit"));

        public static final StreamCodec<ByteBuf, Edit> STREAM_CODEC = StreamCodec.composite(
                ObjectAddress.STREAM_CODEC, Edit::address,
                ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC), Edit::component,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list(16)), Edit::path,
                ByteBufCodecs.COMPOUND_TAG, Edit::data,
                ByteBufCodecs.VAR_INT, Edit::sequence,
                Edit::new);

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
