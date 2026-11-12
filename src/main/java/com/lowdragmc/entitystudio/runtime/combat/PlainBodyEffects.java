package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.prefab.ESUpdateList;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The lasting gameplay effects on bodies that have no ability system</b> — the poison on a
 * zombie, the plague on a pig.
 *
 * <h2>⚠️⚠️⚠️ Why this exists</h2>
 *
 * <p>{@link PlainBodyTarget} is built per hit and thrown away with it, which is exactly right for an
 * instant effect and leaves nothing at all to hold a lasting one. For one round that was written
 * down as a limitation — and it meant that a damage-over-time authored in this system worked against
 * other authored characters and <b>silently did nothing to every mob in the game</b>. That is the
 * same mistake the collision layer's bodies exist to have already not made one layer down: a feature that
 * only works against our own bodies looks broken the first time anybody points it at a cow.
 *
 * <p>So a lasting effect parks its target here instead of being refused. The parked object is the
 * same {@link PlainBodyTarget} — one class, two lifetimes — and this is only what keeps it alive,
 * ticks it, and lets it go.
 *
 * <h2>⚠️⚠️ Server only, and not replicated</h2>
 *
 * <p>An ability system replicates its tags and attributes because a client draws them. There is
 * nothing here for a client to draw: the body is a vanilla mob whose health bar is already
 * replicated by Minecraft, and the tags are read by gameplay, which is the server's. A client-side
 * copy would be a second source of truth about a mob nobody authored.
 *
 * <h2>What ends an entry</h2>
 *
 * <ul>
 *   <li>its last effect expiring or being cured — {@link #tick} drops it the moment it holds
 *       nothing,</li>
 *   <li>the body dying or being removed — the same {@link #tick},</li>
 *   <li>the level going away — {@link #unload}, which is the one that stands between this static
 *       table and a retained world.</li>
 * </ul>
 */
public final class PlainBodyEffects {

    private PlainBodyEffects() {}

    /**
     * level -> entity id -> the body's parked effects.
     *
     * <p>⚠️ Holds the {@link Level} strongly, for the reason {@code ESLevelRuntime} spells out at
     * length: the value reaches the key ({@code PlainBodyTarget → LivingEntity → level}), so a weak
     * key would buy nothing. {@link #unload} is what makes it correct, and {@link #count} is how a
     * missed one would be noticed.
     */
    private static final Map<Level, Int2ObjectMap<PlainBodyTarget>> LEVELS = new ConcurrentHashMap<>();

    /**
     * <b>The parked effects of {@code victim}, made if this is the first one.</b>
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
        return LEVELS.computeIfAbsent(level, ignored -> new Int2ObjectOpenHashMap<>())
                .computeIfAbsent(living.getId(), ignored -> PlainBodyTarget.parked(living, attacker));
    }

    /**
     * The parked effects of {@code victim}, or null when it has none.
     *
     * <p>This is how gameplay asks "is that mob plagued" — {@link PlainBodyTarget#ownedTags()} on
     * the answer. Nothing is created.
     */
    @Nullable
    public static PlainBodyTarget of(@Nullable Entity victim) {
        if (victim == null || victim.level() == null) {
            return null;
        }
        Int2ObjectMap<PlainBodyTarget> bodies = LEVELS.get(victim.level());
        return bodies == null ? null : bodies.get(victim.getId());
    }

    /** Whether {@code victim} is carrying {@code tag} from a parked effect. */
    public static boolean hasTag(@Nullable Entity victim, @Nullable GameplayTag tag) {
        PlainBodyTarget parked = of(victim);
        return parked != null && parked.ownedTags().hasTag(tag);
    }

    /**
     * One tick of every parked body on {@code level}, and the sweep that lets the finished ones go.
     *
     * <p>⚠️ The drop test is "holds nothing", not "has no effects": an effect can expire on the tick
     * that its {@code GrantTagsToTarget} takes the tag back off, and an entry whose tags outlived its
     * effects would be a body permanently marked by a plague that is over.
     */
    public static void tick(@Nullable Level level) {
        if (level == null || level.isClientSide) {
            return;
        }
        Int2ObjectMap<PlainBodyTarget> bodies = LEVELS.get(level);
        if (bodies == null || bodies.isEmpty()) {
            return;
        }
        ObjectIterator<Int2ObjectMap.Entry<PlainBodyTarget>> it =
                bodies.int2ObjectEntrySet().iterator();
        while (it.hasNext()) {
            PlainBodyTarget parked = it.next().getValue();
            if (!parked.isAlive()) {
                it.remove();
                continue;
            }
            parked.tick(ESUpdateList.TICK_SECONDS);
            if (parked.holdsNothing()) {
                it.remove();
            }
        }
        if (bodies.isEmpty()) {
            LEVELS.remove(level);
        }
    }

    /** A level that unloaded takes its parked bodies with it — ids mean nothing once it is gone. */
    public static void unload(@Nullable Level level) {
        if (level != null) {
            LEVELS.remove(level);
        }
    }

    /**
     * Parked bodies on one level.
     *
     * <p>How a leak here would be noticed — this table is static and outlives every level, so an
     * entry nobody dropped holds a mob, its level and every chunk in it, with nothing in a heap dump
     * naming this mod. {@link #tick} drops the finished ones and {@link #unload} drops the rest; a
     * count that only goes up says one of them stopped running.
     */
    public static int count(@Nullable Level level) {
        Int2ObjectMap<PlainBodyTarget> bodies = level == null ? null : LEVELS.get(level);
        return bodies == null ? 0 : bodies.size();
    }
}
