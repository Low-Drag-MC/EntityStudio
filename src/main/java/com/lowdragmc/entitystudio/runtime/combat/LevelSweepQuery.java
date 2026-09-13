package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.CollisionQueries;
import com.lowdragmc.entitystudio.runtime.collision.CollisionQueries.Contact;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.List;

/**
 * {@link AttackWindow.Query} against a level's collision world — the game's answer to the two
 * questions. The channels and the exclusion are fixed for the window; the collector is the
 * window's own, so a tick that meets nothing allocates nothing.
 */
public final class LevelSweepQuery implements AttackWindow.Query {

    private final Level level;
    @Nullable
    private final Entity attacker;
    private final String queryChannel;
    private final String targetChannel;
    @Nullable
    private final CollisionQueries.Exclusion exclude;
    private final boolean plainBodies;
    private final CollisionQueries.CastCollector collector = new CollisionQueries.CastCollector();
    private final List<PlainBodies.PlainHit> plain = new ArrayList<>(2);

    /**
     * @param attacker      whose swing — left out of the plain pass, which asks the level rather
     *                      than the collision world and so has to be told
     * @param queryChannel  what the attack volume <i>is</i> — {@code es:attack}, so a volume that
     *                      ignores attacks is not found and one that blocks them stops the sweep
     * @param targetChannel what it is looking for — {@code es:hurt}
     * @param plainBodies   whether entities carrying no volume of ours are hit as their own box
     */
    public LevelSweepQuery(Level level, @Nullable Entity attacker, String queryChannel, String targetChannel,
                           @Nullable CollisionQueries.Exclusion exclude, boolean plainBodies) {
        this.level = level;
        this.attacker = attacker;
        this.queryChannel = queryChannel;
        this.targetChannel = targetChannel;
        this.exclude = exclude;
        this.plainBodies = plainBodies;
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

    @Override
    public List<PlainBodies.PlainHit> plain(EsShape shape, double fromX, double fromY, double fromZ,
                                            double toX, double toY, double toZ) {
        plain.clear();
        if (plainBodies) {
            PlainBodies.sweep(level, attacker, shape, fromX, fromY, fromZ, toX, toY, toZ,
                    targetChannel, exclude, plain);
        }
        return plain;
    }
}
