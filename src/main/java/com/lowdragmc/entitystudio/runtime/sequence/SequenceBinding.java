package com.lowdragmc.entitystudio.runtime.sequence;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * A slot of a {@link Sequence}: somebody it moves, animates or looks through, without saying who. Who is decided at
 * play time — handed in by the caller or spawned by the playback — so one sequence serves any cast in any place.
 *
 * @param id         what the rest of the sequence names it by (a camera cut's shot); stable across renames
 * @param name       what code and the editor name it by; unique within its sequence
 * @param kind       where its target comes from
 * @param prefab     for {@link Kind#SPAWN}, the prefab spawned; for {@link Kind#ROLE}, a stand-in an editor previews
 *                   with, or empty
 * @param clientOnly for {@link Kind#SPAWN}: spawned by each client that plays the sequence, for itself, with no
 *                   entity under it — a camera, a prop nobody collides with. Never on a server
 * @param keep       for {@link Kind#SPAWN} on a server: left standing when the sequence ends rather than taken away.
 *                   Not one that is {@code clientOnly}, nor one of an editor's preview
 * @param disabled   left out of every playing ({@link Sequence#played}): nothing is spawned or bound for it and none
 *                   of its tracks plays. What names it (a shot through it, a look-at at it) finds nobody, as with a
 *                   role nobody fills. Kept in the file, to be switched back on
 * @param settings   for {@link Kind#LIGHT}: its light component's fields as the component saves them — what is set
 *                   once rather than keyed (its type, its cone, its shadows). Empty for a light as it is made. For
 *                   {@link Kind#ROLE}: where its stand-in stands ({@link #standIn}) and the object of the preview
 *                   scene that plays it there ({@link #sceneObject}). Not to be changed: copy it
 * @implNote Unreal's object binding: {@link Kind#ROLE} is a replaceable binding resolved by the player's binding
 *     overrides ({@code ALevelSequenceActor::SetBinding}), {@link Kind#SPAWN} a spawnable, {@link Kind#CAMERA} a
 *     spawnable camera actor; {@code settings} is what a spawnable's template holds. {@code disabled} is Sequencer's
 *     Deactivate ({@code UMovieSceneTrack::bIsEvalDisabled} on every track under the binding, saved with the asset),
 *     not its Mute, which lasts only the editor's session.
 */
public record SequenceBinding(
        UUID id,
        String name,
        Kind kind,
        String prefab,
        boolean clientOnly,
        boolean keep,
        boolean disabled,
        CompoundTag settings,
        List<SequenceTrack> tracks) {

    public enum Kind {
        /** Bound by whoever plays the sequence. */
        ROLE,
        /** Spawned for the playback, at its origin, and taken away with it. */
        SPAWN,
        /**
         * A camera of the sequence's own ({@link SequenceCamera}), made by each playing client for itself and
         * evaluated on its frames. Needs no prefab.
         */
        CAMERA,
        /** A light of the sequence's own (a lone {@code light} component), made per client like a camera. */
        LIGHT;

        /** Made in code by each client for itself: no prefab, no entity. */
        public boolean isBuiltIn() {
            return this == CAMERA || this == LIGHT;
        }

        static Kind parse(String name) {
            for (Kind kind : values()) {
                if (kind.name().equals(name)) {
                    return kind;
                }
            }
            return ROLE;
        }
    }

    public SequenceBinding {
        name = name == null ? "" : name;
        prefab = prefab == null ? "" : prefab;
        settings = settings == null || (kind != Kind.LIGHT && kind != Kind.ROLE) ? new CompoundTag() : settings.copy();
        tracks = List.copyOf(tracks);
        if (kind.isBuiltIn()) {
            clientOnly = true;
            keep = false;
        } else if (kind != Kind.SPAWN) {
            clientOnly = false;
            keep = false;
        }
    }

    /** Each client makes its target for itself; no server ever has one. */
    public boolean isLocal() {
        return clientOnly;
    }

    /**
     * Where a role's stand-in stands in an editor's preview, from the origin; at the origin for any other kind. Only
     * the stand-in: who fills the role in the game stands where they stand.
     */
    public StandIn standIn() {
        return kind == Kind.ROLE ? StandIn.of(settings) : StandIn.ORIGIN;
    }

    private static final String SCENE_OBJECT_KEY = "sceneObject";

    /**
     * For a role: the object of the sequence's preview scene ({@link Sequence#preview}) that plays it in an editor's
     * preview, by its id in the scene; null for none. Only the preview: who fills the role in the game is bound there.
     */
    @Nullable
    public UUID sceneObject() {
        return kind == Kind.ROLE ? sceneObjectOf(settings) : null;
    }

    @Nullable
    public static UUID sceneObjectOf(CompoundTag settings) {
        return settings.hasUUID(SCENE_OBJECT_KEY) ? settings.getUUID(SCENE_OBJECT_KEY) : null;
    }

    /** A copy of a role's settings with the scene object set, or taken off for null. */
    public static CompoundTag withSceneObject(CompoundTag settings, @Nullable UUID object) {
        CompoundTag copy = settings.copy();
        if (object == null) {
            copy.remove(SCENE_OBJECT_KEY);
        } else {
            copy.putUUID(SCENE_OBJECT_KEY, object);
        }
        return copy;
    }

    /**
     * @param x   blocks, from the origin: its left
     * @param y   up
     * @param z   ahead
     * @param yaw degrees the stand-in is turned from the origin's facing
     * @implNote Unreal's preview spawnable of a replaceable binding stands where its template's transform has it.
     */
    public record StandIn(float x, float y, float z, float yaw) {

        public static final StandIn ORIGIN = new StandIn(0f, 0f, 0f, 0f);

        private static final String KEY = "standIn";

        /** What a role's settings say; {@link #ORIGIN} for settings that say nothing of it. */
        public static StandIn of(CompoundTag settings) {
            ListTag at = settings.getList(KEY, Tag.TAG_FLOAT);
            return at.size() == 4
                    ? new StandIn(at.getFloat(0), at.getFloat(1), at.getFloat(2), at.getFloat(3))
                    : ORIGIN;
        }

        /** A role's settings holding just this; empty for {@link #ORIGIN}, as a role made new has. */
        public static CompoundTag settingsOf(StandIn at) {
            return with(new CompoundTag(), at);
        }

        /** A copy of a role's settings with the stand-in standing {@code at}; the rest of them kept. */
        public static CompoundTag with(CompoundTag settings, StandIn at) {
            CompoundTag copy = settings.copy();
            copy.remove(KEY);
            if (!at.equals(ORIGIN)) {
                ListTag list = new ListTag();
                list.add(FloatTag.valueOf(at.x));
                list.add(FloatTag.valueOf(at.y));
                list.add(FloatTag.valueOf(at.z));
                list.add(FloatTag.valueOf(at.yaw));
                copy.put(KEY, list);
            }
            return copy;
        }
    }

    /**
     * The id of a binding named {@code name} when nothing gave it another. Deterministic, so a server can name a
     * binding to a client that built its own copy of the sequence in code.
     */
    public static UUID idOf(String name) {
        return UUID.nameUUIDFromBytes(("es:sequence_binding:" + name).getBytes(StandardCharsets.UTF_8));
    }
}
