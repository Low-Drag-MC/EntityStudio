package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.CollisionQueries;
import com.lowdragmc.entitystudio.runtime.collision.CollisionQueries.Contact;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

import java.util.List;

/**
 * {@link AttackWindow.Query} against a level's collision world — the game's answer to the two
 * questions. The channels and the exclusion are fixed for the window; the collector is the
 * window's own, so a tick that meets nothing allocates nothing.
 */
public final class LevelSweepQuery implements AttackWindow.Query {

    private final Level level;
    private final String queryChannel;
    private final String targetChannel;
    @Nullable
    private final CollisionQueries.Exclusion exclude;
    private final CollisionQueries.CastCollector collector = new CollisionQueries.CastCollector();

    /**
     * @param queryChannel  what the attack volume <i>is</i> — {@code es:attack}, so a volume that
     *                      ignores attacks is not found and one that blocks them stops the sweep
     * @param targetChannel what it is looking for — {@code es:hurt}
     */
    public LevelSweepQuery(Level level, String queryChannel, String targetChannel,
                           @Nullable CollisionQueries.Exclusion exclude) {
        this.level = level;
        this.queryChannel = queryChannel;
        this.targetChannel = targetChannel;
        this.exclude = exclude;
    }

    @Override
    public List<Contact> cast(EsShape shape, double fromX, double fromY, double fromZ, Quaternionf rotation,
                              double toX, double toY, double toZ) {
        return CollisionQueries.cast(level, shape, fromX, fromY, fromZ, rotation, toX, toY, toZ,
                queryChannel, targetChannel, exclude, collector);
    }

    @Override
    public List<Contact> overlap(EsShape shape, double x, double y, double z, Quaternionf rotation) {
        return CollisionQueries.overlapContacts(level, shape, x, y, z, rotation,
                queryChannel, targetChannel, exclude, collector);
    }
}
