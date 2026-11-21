package com.lowdragmc.entitystudio.runtime.sequence;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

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
 * @param keep       for {@link Kind#SPAWN} on a server: left standing when the sequence ends rather than taken away
 * @param disabled   left out of every playing ({@link Sequence#played}): nothing is spawned or bound for it and none
 *                   of its tracks plays. What names it (a shot through it, a look-at at it) finds nobody, as with a
 *                   role nobody fills. Kept in the file, to be switched back on
 * @param settings   for {@link Kind#LIGHT}: its light component's fields as the component saves them — what is set
 *                   once rather than keyed (its type, its cone, its shadows). Empty for a light as it is made. Not to
 *                   be changed: copy it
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
        settings = settings == null || kind != Kind.LIGHT ? new CompoundTag() : settings.copy();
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
     * The id of a binding named {@code name} when nothing gave it another. Deterministic, so a server can name a
     * binding to a client that built its own copy of the sequence in code.
     */
    public static UUID idOf(String name) {
        return UUID.nameUUIDFromBytes(("es:sequence_binding:" + name).getBytes(StandardCharsets.UTF_8));
    }
}
