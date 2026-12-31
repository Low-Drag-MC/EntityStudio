package com.lowdragmc.entitystudio.runtime.simulation;

import com.lowdragmc.entitystudio.EntityStudio;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/** The editor asking for a simulation, and the server saying where it stands (doc 63 §5.5). */
public final class SimulationPayloads {

    /** The prefab of a request about the running simulation. */
    public static final ResourceLocation NO_PREFAB = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "none");

    /** The refusal of a scene the server has no file of, by lang key; its argument is the scene. */
    public static final String REFUSED_SCENE_MISSING = "es.simulation.refused.scene_missing";

    private SimulationPayloads() {}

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

    /** @param options what a start asks of its stage besides which it is */
    public record Request(
            Action action,
            ResourceLocation prefab,
            SimulationMode mode,
            SimulationStage stage,
            SimulationStage.Options options)
            implements CustomPacketPayload {

        public static final Type<Request> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "simulation_request"));

        public static final StreamCodec<ByteBuf, Request> STREAM_CODEC = StreamCodec.composite(
                Action.STREAM_CODEC,
                Request::action,
                ResourceLocation.STREAM_CODEC,
                Request::prefab,
                SimulationMode.STREAM_CODEC,
                Request::mode,
                SimulationStage.STREAM_CODEC,
                Request::stage,
                SimulationStage.Options.STREAM_CODEC,
                Request::options,
                Request::new);

        public static Request start(
                ResourceLocation prefab, SimulationMode mode, SimulationStage stage, SimulationStage.Options options) {
            return new Request(Action.START, prefab, mode, stage, options);
        }

        public static Request of(Action action) {
            return new Request(
                    action, NO_PREFAB, SimulationMode.PLAY, SimulationStage.FLAT, SimulationStage.Options.NONE);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static final StreamCodec<ByteBuf, Vec3> VEC3 = StreamCodec.composite(
            ByteBufCodecs.DOUBLE, Vec3::x, ByteBufCodecs.DOUBLE, Vec3::y, ByteBufCodecs.DOUBLE, Vec3::z, Vec3::new);

    /**
     * A change to what is in the sandbox, made from the editor's Game view or Runtime pane (doc 63 §11.12, §11.24).
     *
     * @param mount the id of the mount placed, put on or taken off; {@code flags} how it is worn
     */
    public record Change(
            Kind kind,
            ResourceLocation prefab,
            int entity,
            Vec3 position,
            float yaw,
            float pitch,
            String mount,
            int flags)
            implements CustomPacketPayload {

        public enum Kind {
            /** A body wearing the prefab as the mount put down at the position. */
            PLACE,
            /** The entity taken out. */
            REMOVE,
            /** The entity put at the position, facing the yaw and the pitch. */
            MOVE,
            /** The prefab put on the entity as the mount: a new one, or one of that id worn otherwise. */
            MOUNT,
            /** The mount taken off the entity. */
            UNMOUNT;

            public static final StreamCodec<ByteBuf, Kind> STREAM_CODEC =
                    ByteBufCodecs.idMapper(i -> values()[i], Enum::ordinal);
        }

        public static final Type<Change> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "simulation_change"));

        // by hand: more fields than StreamCodec.composite takes
        public static final StreamCodec<ByteBuf, Change> STREAM_CODEC = StreamCodec.of(
                (buffer, change) -> {
                    Kind.STREAM_CODEC.encode(buffer, change.kind);
                    ResourceLocation.STREAM_CODEC.encode(buffer, change.prefab);
                    ByteBufCodecs.VAR_INT.encode(buffer, change.entity);
                    VEC3.encode(buffer, change.position);
                    ByteBufCodecs.FLOAT.encode(buffer, change.yaw);
                    ByteBufCodecs.FLOAT.encode(buffer, change.pitch);
                    ByteBufCodecs.STRING_UTF8.encode(buffer, change.mount);
                    ByteBufCodecs.VAR_INT.encode(buffer, change.flags);
                },
                buffer -> new Change(
                        Kind.STREAM_CODEC.decode(buffer),
                        ResourceLocation.STREAM_CODEC.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        VEC3.decode(buffer),
                        ByteBufCodecs.FLOAT.decode(buffer),
                        ByteBufCodecs.FLOAT.decode(buffer),
                        ByteBufCodecs.STRING_UTF8.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer)));

        public static Change place(ResourceLocation prefab, Vec3 at, String mount, int flags) {
            return new Change(Kind.PLACE, prefab, -1, at, 0f, 0f, mount, flags);
        }

        public static Change remove(int entity) {
            return new Change(Kind.REMOVE, NO_PREFAB, entity, Vec3.ZERO, 0f, 0f, "", 0);
        }

        public static Change move(int entity, Vec3 at, float yaw, float pitch) {
            return new Change(Kind.MOVE, NO_PREFAB, entity, at, yaw, pitch, "", 0);
        }

        public static Change mount(int entity, ResourceLocation prefab, String mount, int flags) {
            return new Change(Kind.MOUNT, prefab, entity, Vec3.ZERO, 0f, 0f, mount, flags);
        }

        public static Change unmount(int entity, String mount) {
            return new Change(Kind.UNMOUNT, NO_PREFAB, entity, Vec3.ZERO, 0f, 0f, mount, 0);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** An entity of a type, wearing nothing, put down at the position: one of any mod's, as a summon makes it. */
    public record Spawn(ResourceLocation entityType, Vec3 position) implements CustomPacketPayload {

        public static final Type<Spawn> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "simulation_spawn"));

        public static final StreamCodec<ByteBuf, Spawn> STREAM_CODEC = StreamCodec.composite(
                ResourceLocation.STREAM_CODEC, Spawn::entityType, VEC3, Spawn::position, Spawn::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * The editor asking to be shown the scene its prefab is to be simulated on (doc 65 §10.25), from home or from a
     * preview of another; with none, to go home.
     */
    public record Preview(Optional<ResourceLocation> scene) implements CustomPacketPayload {

        public static final Type<Preview> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "simulation_preview"));

        public static final StreamCodec<ByteBuf, Preview> STREAM_CODEC =
                ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC).map(Preview::new, Preview::scene);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * The scene the player is in a preview of, or none: after each trip, and in answer to a {@link Preview} — with why
     * it was turned down, by lang key, when it was.
     */
    public record Previewing(Optional<ResourceLocation> scene, String refusal, String refusalArg)
            implements CustomPacketPayload {

        public static final Previewing NONE = new Previewing(Optional.empty(), "", "");

        public static final Type<Previewing> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "simulation_previewing"));

        public static final StreamCodec<ByteBuf, Previewing> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC),
                Previewing::scene,
                ByteBufCodecs.STRING_UTF8,
                Previewing::refusal,
                ByteBufCodecs.STRING_UTF8,
                Previewing::refusalArg,
                Previewing::new);

        public boolean refused() {
            return !refusal.isEmpty();
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * What a {@link Change} or a {@link Spawn} placed, to its editor: selected once it has arrived, as Unreal selects
     * what is dropped.
     */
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

    /**
     * @param scene   the scene a {@link SimulationStage#SCENE_FILE} stage is made of
     * @param refusal  the lang key of why a request was turned down, empty when none was
     * @param leftOut  the prefab's Pre-mounts the simulation just started without, and why (doc 76 §9.20); empty but
     *                 on the start
     */
    public record State(
            boolean active,
            ResourceLocation prefab,
            SimulationMode mode,
            SimulationStage stage,
            Optional<ResourceLocation> scene,
            String refusal,
            String refusalArg,
            List<PreMounts.Issue> leftOut)
            implements CustomPacketPayload {

        public static final State INACTIVE = new State(
                false, NO_PREFAB, SimulationMode.PLAY, SimulationStage.FLAT, Optional.empty(), "", "", List.of());

        public static final Type<State> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "simulation_state"));

        private static final StreamCodec<ByteBuf, Optional<ResourceLocation>> SCENE =
                ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC);
        private static final StreamCodec<ByteBuf, List<PreMounts.Issue>> ISSUES =
                PreMounts.Issue.STREAM_CODEC.apply(ByteBufCodecs.list());

        // by hand: more fields than StreamCodec.composite takes
        public static final StreamCodec<ByteBuf, State> STREAM_CODEC = StreamCodec.of(
                (buffer, state) -> {
                    ByteBufCodecs.BOOL.encode(buffer, state.active);
                    ResourceLocation.STREAM_CODEC.encode(buffer, state.prefab);
                    SimulationMode.STREAM_CODEC.encode(buffer, state.mode);
                    SimulationStage.STREAM_CODEC.encode(buffer, state.stage);
                    SCENE.encode(buffer, state.scene);
                    ByteBufCodecs.STRING_UTF8.encode(buffer, state.refusal);
                    ByteBufCodecs.STRING_UTF8.encode(buffer, state.refusalArg);
                    ISSUES.encode(buffer, state.leftOut);
                },
                buffer -> new State(
                        ByteBufCodecs.BOOL.decode(buffer),
                        ResourceLocation.STREAM_CODEC.decode(buffer),
                        SimulationMode.STREAM_CODEC.decode(buffer),
                        SimulationStage.STREAM_CODEC.decode(buffer),
                        SCENE.decode(buffer),
                        ByteBufCodecs.STRING_UTF8.decode(buffer),
                        ByteBufCodecs.STRING_UTF8.decode(buffer),
                        ISSUES.decode(buffer)));

        static State of(SimulationSnapshot snapshot) {
            return new State(
                    true, snapshot.prefab(), snapshot.mode(), snapshot.stage(), snapshot.scene(), "", "", List.of());
        }

        State leavingOut(List<PreMounts.Issue> issues) {
            return new State(active, prefab, mode, stage, scene, refusal, refusalArg, List.copyOf(issues));
        }

        State refusing(String key, String arg) {
            return new State(active, prefab, mode, stage, scene, key, arg, List.of());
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
