package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.prefab.ESUpdateList;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * The lasting gameplay effects on bodies that have no ability system — the poison on a zombie, the plague on a pig.
 *
 * <p>{@link PlainBodyTarget} is built per hit and thrown away with it, which is right for an instant effect and leaves
 * nothing to hold a lasting one. Without this, a damage-over-time authored here worked against other authored
 * characters and silently did nothing to every mob in the game — a feature that only works against our own bodies
 * looks broken the first time anybody points it at a cow.
 *
 * <p>So a lasting effect parks its target here instead of being refused. The parked object is the same
 * {@link PlainBodyTarget} — one class, two lifetimes — and this is only what keeps it alive, ticks it, and lets it go.
 *
 * <p>Server only. What a client draws or asks of it is told apart ({@link PlainBodySync}): the effects' cues and the tags
 * held, which it reads through {@link BodyTags}. The effects themselves and the attributes are not — the body's health is
 * replicated by Minecraft, and nothing on a client works out the rest.
 *
 * <p>What ends an entry:
 *
 * <ul>
 *   <li>its last effect expiring or being cured — {@link #tick} drops it the moment it holds nothing,</li>
 *   <li>the body dying or being removed — the same {@link #tick},</li>
 *   <li>the level going away — {@link #unload}, which is the one that stands between this static table and a retained
 *       world.</li>
 * </ul>
 *
 * <p>A body that changes level keeps its entry, which goes with it: a player stepping through a portal is the same
 * object in the other dimension, and its poison, its armour taken and its tags come along — ticked by the level it is
 * in now, and by no other. A mob going through is a new object (Minecraft copies it over), which starts with nothing
 * parked, as before.
 */
public final class PlainBodyEffects {

    private PlainBodyEffects() {}

    /**
     * entity UUID -> the body's parked effects, whatever level it is on: by UUID and not by level and entity id, so a
     * player that changes dimension finds its one entry there.
     *
     * <p>Holds the bodies, and so their levels, strongly: {@link #unload} is what lets a level go, and {@link #count} is
     * how a missed one would be noticed.
     */
    private static final Map<UUID, PlainBodyTarget> PARKED = new ConcurrentHashMap<>();

    /**
     * The parked effects of {@code victim}, made if this is the first one.
     *
     * @return null on a client level, or for a body that is not alive — a lasting effect has nowhere
     *         to go in either case
     */
    @Nullable
    public static PlainBodyTarget park(@Nullable Entity victim, @Nullable Entity attacker) {
        if (!(victim instanceof LivingEntity living) || !living.isAlive()) {
            return null;
        }
        Level level = living.level();
        if (level == null || level.isClientSide) {
            return null;
        }
        PlainBodyTarget kept = PARKED.get(living.getUUID());
        if (kept != null && kept.body() == living) {
            return kept;
        }
        PlainBodyTarget made = PlainBodyTarget.parked(living, attacker);
        PlainBodyTarget was = PARKED.put(living.getUUID(), made);
        // one of an object this body replaced — a respawned player's old self, a mob's copy before it went through a
        // portal — that its level's tick has not swept yet
        if (was != null) {
            was.release();
        }
        return made;
    }

    /**
     * The parked effects of {@code victim}, or null when it has none.
     *
     * <p>This is how gameplay asks "is that mob plagued" — {@link PlainBodyTarget#ownedTags()} on
     * the answer. Nothing is created.
     */
    @Nullable
    public static PlainBodyTarget of(@Nullable Entity victim) {
        if (victim == null || PARKED.isEmpty()) {
            return null;
        }
        PlainBodyTarget parked = PARKED.get(victim.getUUID());
        return parked != null && parked.body() == victim ? parked : null;
    }

    /**
     * Drops {@code body}'s parked effects without taking anything off it, as it gets an ability system: Minecraft's
     * numbers are that system's to push from now on, and an entry left ticking would take its push off again. Its cues and
     * tags do come off the clients' copies: the system replicates its own.
     *
     * @return whether there were any
     */
    public static boolean forget(LivingEntity body) {
        PlainBodyTarget parked = of(body);
        if (parked == null || !PARKED.remove(body.getUUID(), parked)) {
            return false;
        }
        parked.sync().release();
        return true;
    }

    /** Whether {@code victim} is carrying {@code tag} from a parked effect. */
    public static boolean hasTag(@Nullable Entity victim, @Nullable GameplayTag tag) {
        PlainBodyTarget parked = of(victim);
        return parked != null && parked.ownedTags().hasTag(tag);
    }

    /**
     * One tick of every parked body on {@code level}, the sweep that lets the finished ones go, and the clients told what
     * became of them all since the last ({@link PlainBodySync#flush}).
     *
     * <p>The drop test is "holds nothing", not "has no effects": an effect can expire on the tick that its
     * {@code GrantTagsToTarget} takes the tag back off, and an entry whose tags outlived its effects would be a body
     * permanently marked by a plague that is over.
     */
    public static void tick(@Nullable Level level) {
        if (level == null || level.isClientSide) {
            return;
        }
        tickParked(level);
        // after the sweep, and with nothing parked too: a body hit once has something to tell
        PlainBodySync.flush(level);
    }

    private static void tickParked(Level level) {
        // removing as it goes, and a tick may park or let go of another body (a death it causes): a concurrent map's
        // iterator sees either and never throws
        Iterator<PlainBodyTarget> it = PARKED.values().iterator();
        while (it.hasNext()) {
            PlainBodyTarget parked = it.next();
            if (parked.body().level() != level) {
                continue;
            }
            if (!parked.isAlive()) {
                it.remove();
                parked.release();
                continue;
            }
            parked.tick(ESUpdateList.TICK_SECONDS);
            if (parked.holdsNothing()) {
                it.remove();
                parked.release();
            }
        }
    }

    /** A level that unloaded takes the parked bodies on it with it. */
    public static void unload(@Nullable Level level) {
        if (level != null) {
            PARKED.values().removeIf(parked -> parked.body().level() == level);
            PlainBodySync.unload(level);
        }
    }

    /**
     * Parked bodies on one level — how a leak here would be noticed. This table is static and outlives every level,
     * so an entry nobody dropped holds a mob, its level and every chunk in it, with nothing in a heap dump naming this
     * mod. {@link #tick} drops the finished ones and {@link #unload} drops the rest; a count that only goes up says one
     * of them stopped running.
     */
    public static int count(@Nullable Level level) {
        if (level == null) {
            return 0;
        }
        int count = 0;
        for (PlainBodyTarget parked : PARKED.values()) {
            if (parked.body().level() == level) {
                count++;
            }
        }
        return count;
    }
}
