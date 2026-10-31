package com.lowdragmc.entitystudio.runtime.movement.base;

import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * <b>Where each entity something stands on was at the end of a level's last two ticks</b> — what its speed is measured
 * by. Its own {@code xo} is where its own tick began, and an entity is not always moved in its own tick: a boat rowed by
 * another player is moved when that player's packet is handled, one MineBox3D carries after the level's entities, and
 * either way its own tick saw it stand still. Two ends of whole level ticks see every move, whoever made it.
 *
 * <p>One per level ({@code BasedRiders}), on that level's thread. Only entities asked about are kept, and dropped once
 * nothing has asked for a while.
 */
public final class EntityBaseTracks {

    /** Ticks an entity nobody has asked about is still kept. */
    private static final int FORGET_AFTER = 40;

    private final Map<Entity, Track> tracks = new IdentityHashMap<>();

    /** Where an entity was at the end of the last level tick ({@code x1}) and the one before ({@code x2}). */
    static final class Track {
        double x1, y1, z1, x2, y2, z2;
        float yaw1, yaw2;
        int samples;
        long askedAt;
    }

    /** {@code level}'s tracks. */
    static EntityBaseTracks of(Level level) {
        return ESLevelRuntime.of(level).riders().entityBases();
    }

    /** {@code entity}'s track, kept from now on while it is asked about. */
    Track watch(Entity entity) {
        Track track = tracks.computeIfAbsent(entity, e -> new Track());
        track.askedAt = entity.level().getGameTime();
        return track;
    }

    /** The end of a level tick: where each kept entity is now. */
    public void sample(Level level) {
        if (tracks.isEmpty()) {
            return;
        }
        long now = level.getGameTime();
        for (Iterator<Map.Entry<Entity, Track>> it = tracks.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Entity, Track> entry = it.next();
            Entity entity = entry.getKey();
            Track track = entry.getValue();
            if (entity.isRemoved() || entity.level() != level || now - track.askedAt > FORGET_AFTER) {
                it.remove();
                continue;
            }
            track.x2 = track.x1;
            track.y2 = track.y1;
            track.z2 = track.z1;
            track.yaw2 = track.yaw1;
            track.x1 = entity.getX();
            track.y1 = entity.getY();
            track.z1 = entity.getZ();
            track.yaw1 = entity.getYRot();
            track.samples++;
        }
    }

    /** How many entities are kept — tests. */
    public int size() {
        return tracks.size();
    }
}
