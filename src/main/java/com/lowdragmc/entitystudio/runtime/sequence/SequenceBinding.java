package com.lowdragmc.entitystudio.runtime.sequence;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/**
 * A slot of a {@link Sequence}: somebody it moves, animates or looks through, without saying who. Who is decided when
 * it plays — handed in by whoever plays it, or spawned by the playback itself — so one sequence serves every pair of
 * fighters and every place it is played at.
 *
 * @param id         what the rest of the sequence names it by (a camera cut's shot); stable across renames
 * @param name       what code and the editor name it by; unique within its sequence
 * @param kind       where its target comes from
 * @param prefab     for {@link Kind#SPAWN}, the prefab spawned; for {@link Kind#ROLE}, a stand-in an editor previews
 *                   with, or empty
 * @param clientOnly for {@link Kind#SPAWN}: spawned by each client that plays the sequence, for itself, with no
 *                   entity under it — a camera, a prop nobody collides with. Never on a server
 * @param keep       for {@link Kind#SPAWN} on a server: left standing when the sequence ends rather than taken away
 * @param tracks     what happens to it
 * @implNote Unreal's object binding. {@link Kind#ROLE} is its replaceable binding resolved by the player's binding
 *     overrides ({@code ALevelSequenceActor::SetBinding}), {@link Kind#SPAWN} its spawnable, {@link Kind#CAMERA} a
 *     spawnable camera actor.
 */
public record SequenceBinding(
        UUID id, String name, Kind kind, String prefab, boolean clientOnly, boolean keep, List<SequenceTrack> tracks) {

    public enum Kind {
        /** Bound by whoever plays the sequence. */
        ROLE,
        /** Spawned for the playback, at its origin, and taken away with it. */
        SPAWN,
        /**
         * A camera of the sequence's own ({@link SequenceCamera}): made by each client playing it, for itself, and
         * evaluated on that client's frames. Needs no prefab.
         */
        CAMERA,
        /**
         * A light of the sequence's own: an object with a {@code light} component and nothing else, made by each
         * client playing it, as its cameras are. Needs no prefab.
         */
        LIGHT;

        /** Made in code by each client, for itself: no prefab, no entity. */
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
        tracks = List.copyOf(tracks);
        if (kind.isBuiltIn()) {
            clientOnly = true;
            keep = false;
        } else if (kind != Kind.SPAWN) {
            clientOnly = false;
            keep = false;
        }
    }

    /** Whether each client makes its target for itself, and no server ever has one. */
    public boolean isLocal() {
        return clientOnly;
    }

    /**
     * The id a binding of {@code name} has when nothing gave it another: the same on every side that builds the same
     * sequence in code, which is what lets a server name a binding to a client that built its own copy.
     */
    public static UUID idOf(String name) {
        return UUID.nameUUIDFromBytes(("es:sequence_binding:" + name).getBytes(StandardCharsets.UTF_8));
    }
}
