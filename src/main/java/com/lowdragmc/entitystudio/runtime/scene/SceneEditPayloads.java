package com.lowdragmc.entitystudio.runtime.scene;

import com.lowdragmc.entitystudio.EntityStudio;
import io.netty.buffer.ByteBuf;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** The editor asking for a scene's edit level, and the server saying where it stands (doc 65 §10.3). */
public final class SceneEditPayloads {

    private SceneEditPayloads() {}

    public enum Action {
        /** Into an edit level made of the scene's file (or of nothing, for a scene never saved) and these settings. */
        OPEN,
        CLOSE,
        /** A new edit level for new settings (a background), made of what the current one has inside the bounds. */
        REOPEN,
        UNDO,
        REDO,
        /** The document's settings changed: what its unsaved blocks are kept by, should the player leave the world. */
        SETTINGS,
        /**
         * The scene's file written with the blocks read at {@link Request#step} as a revision, inside {@link
         * Request#settings}' bounds: nothing unsaved to keep.
         */
        SAVED,
        /** Into an edit level that is a copy of the world the player stands in: a new scene started from it. */
        OPEN_FROM_WORLD;

        public static final StreamCodec<ByteBuf, Action> STREAM_CODEC =
                ByteBufCodecs.idMapper(i -> values()[i], Enum::ordinal);

        /** Moves the player: its editor waits for the answer. */
        public boolean isTrip() {
            return this == OPEN || this == REOPEN || this == CLOSE || this == OPEN_FROM_WORLD;
        }
    }

    /**
     * @param settings    {@link SceneSettings#write}, for {@link Action#OPEN}, {@link Action#REOPEN} and {@link
     *                    Action#SETTINGS}
     * @param step        a history step's id, for {@link Action#UNDO} and {@link Action#REDO}
     * @param recoveryKey for {@link Action#OPEN} and {@link Action#SETTINGS}: what the level's unsaved blocks are kept
     *                    under ({@link SceneRecovery}) — a scene first saved, or saved as another, is kept by its id
     * @param restoreKey  for {@link Action#OPEN}: the kept blocks to make the level of instead of the scene's file; empty
     *                    for none
     */
    public record Request(
            Action action,
            Optional<ResourceLocation> scene,
            CompoundTag settings,
            int step,
            String recoveryKey,
            String restoreKey)
            implements CustomPacketPayload {

        public static final Type<Request> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "scene_edit_request"));

        public static final StreamCodec<ByteBuf, Request> STREAM_CODEC = StreamCodec.composite(
                Action.STREAM_CODEC,
                Request::action,
                ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC),
                Request::scene,
                ByteBufCodecs.COMPOUND_TAG,
                Request::settings,
                ByteBufCodecs.VAR_INT,
                Request::step,
                ByteBufCodecs.STRING_UTF8,
                Request::recoveryKey,
                ByteBufCodecs.STRING_UTF8,
                Request::restoreKey,
                Request::new);

        public static Request open(
                Optional<ResourceLocation> scene, SceneSettings settings, String recoveryKey, String restoreKey) {
            return new Request(Action.OPEN, scene, settings.write(), 0, recoveryKey, restoreKey);
        }

        public static Request openFromWorld(SceneSettings settings, String recoveryKey) {
            return new Request(Action.OPEN_FROM_WORLD, Optional.empty(), settings.write(), 0, recoveryKey, "");
        }

        public static Request reopen(SceneSettings settings) {
            return of(Action.REOPEN, settings.write(), 0);
        }

        public static Request settings(SceneSettings settings, String recoveryKey) {
            return new Request(Action.SETTINGS, Optional.empty(), settings.write(), 0, recoveryKey, "");
        }

        public static Request saved(
                Optional<ResourceLocation> scene, int revision, SceneSettings settings, String recoveryKey) {
            return new Request(Action.SAVED, scene, settings.write(), revision, recoveryKey, "");
        }

        public static Request close() {
            return of(Action.CLOSE, new CompoundTag(), 0);
        }

        public static Request undo(int step) {
            return of(Action.UNDO, new CompoundTag(), step);
        }

        public static Request redo(int step) {
            return of(Action.REDO, new CompoundTag(), step);
        }

        private static Request of(Action action, CompoundTag settings, int step) {
            return new Request(action, Optional.empty(), settings, step, "", "");
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * @param level    the edit level's dimension, while editing
     * @param revision how many times its blocks have changed: the editor's terrain is unsaved while this is not what it
     *                 was at the last save
     * @param refusal  a translation key, empty unless the last request was refused
     */
    public record State(
            boolean editing,
            Optional<ResourceLocation> scene,
            Optional<ResourceLocation> level,
            int revision,
            String refusal,
            String refusalArg)
            implements CustomPacketPayload {

        public static final State IDLE = new State(false, Optional.empty(), Optional.empty(), 0, "", "");

        public static final Type<State> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "scene_edit_state"));

        public static final StreamCodec<ByteBuf, State> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL,
                State::editing,
                ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC),
                State::scene,
                ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC),
                State::level,
                ByteBufCodecs.VAR_INT,
                State::revision,
                ByteBufCodecs.STRING_UTF8,
                State::refusal,
                ByteBufCodecs.STRING_UTF8,
                State::refusalArg,
                State::new);

        public boolean refused() {
            return !refusal.isEmpty();
        }

        public State refusing(String key, String arg) {
            return new State(editing, scene, level, revision, key, arg);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * A history step made in the edit level, for the editor's History.
     *
     * @param level    the edit level it was made in: ids count from 1 in each, so one arriving after the next level's
     *                 state is not that level's
     * @param label    a translation key, with {@code labelArg} — a block's description id, or a count
     * @param revision the level's, with this step made
     */
    /**
     * @param merge the object a step only changed, which the editor's History makes one entry of with the steps before it
     *     that did the same — a drag is a step a tick; empty for any other step
     */
    public record Step(ResourceLocation level, int id, int revision, String label, String labelArg, String merge)
            implements CustomPacketPayload {

        public static final Type<Step> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "scene_edit_step"));

        public static final StreamCodec<ByteBuf, Step> STREAM_CODEC = StreamCodec.composite(
                ResourceLocation.STREAM_CODEC,
                Step::level,
                ByteBufCodecs.VAR_INT,
                Step::id,
                ByteBufCodecs.VAR_INT,
                Step::revision,
                ByteBufCodecs.STRING_UTF8,
                Step::label,
                ByteBufCodecs.STRING_UTF8,
                Step::labelArg,
                ByteBufCodecs.STRING_UTF8,
                Step::merge,
                Step::new);

        Step(ResourceLocation level, int id, int revision, String label, String labelArg) {
            this(level, id, revision, label, labelArg, "");
        }

        /** Named for what it did: one block or object placed, broken or changed, or how many changed. */
        static Step of(ResourceLocation level, SceneEditHistory.Step step, int revision) {
            if (step.label() != null) {
                return new Step(
                        level,
                        step.id(),
                        revision,
                        step.label().key(),
                        step.label().arg());
            }
            int blocks = step.changes().size();
            int objects = step.objects().size();
            if (blocks == 0 && objects == 1) {
                var change = step.objects().getFirst();
                if (change.before() != null && change.after() != null) {
                    return new Step(
                            level,
                            step.id(),
                            revision,
                            "es.scene.history.change",
                            change.name(),
                            change.id().toString());
                }
                String label = change.before() == null ? "es.scene.history.place" : "es.scene.history.remove";
                return new Step(level, step.id(), revision, label, change.name());
            }
            if (objects > 0) {
                return new Step(
                        level, step.id(), revision, "es.scene.history.many", Integer.toString(blocks + objects));
            }
            if (step.changes().size() == 1) {
                var change = step.changes().getFirst();
                if (change.before().isAir()) {
                    return new Step(
                            level,
                            step.id(),
                            revision,
                            "es.scene.history.place",
                            change.after().getBlock().getDescriptionId());
                }
                if (change.after().isAir()) {
                    return new Step(
                            level,
                            step.id(),
                            revision,
                            "es.scene.history.break",
                            change.before().getBlock().getDescriptionId());
                }
            }
            return new Step(
                    level,
                    step.id(),
                    revision,
                    "es.scene.history.blocks",
                    Integer.toString(step.changes().size()));
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
