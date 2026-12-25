package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import java.util.List;
import java.util.function.Function;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * The tags a body holds, whichever kind of body it is, on the server and on a client: its ability system's, or for one
 * with none those of the lasting effects on it ({@link PlainBodyEffects}; a client's copy, {@link PlainBodyCopies}).
 * What everything that asks an entity for its tags reads — a zombie an effect made invulnerable is refused a hit as a
 * character is.
 *
 * <p>Minecraft's own states ({@code state.burning}) an ability system holds always, and a body with none only while an
 * effect is on it: watching every mob in the world for them is not worth it.
 */
public final class BodyTags {

    private BodyTags() {}

    /** Whether {@code body} holds {@code tag}, or one under it. */
    public static boolean has(@Nullable Entity body, @Nullable GameplayTag tag) {
        if (body == null || tag == null) {
            return false;
        }
        // its counts answer without a walk of the tags
        AbilitySystemComponent system = AbilitySystems.of(body);
        return system != null ? system.hasTag(tag) : plain(body).hasTag(tag);
    }

    /**
     * The first of {@code rows} whose tag {@code body} holds, as {@link #has} has it, or null. For something asked every
     * tick or frame: the body's ability system is kept from the last time.
     */
    @Nullable
    public static <T> T first(Entity body, List<T> rows, Function<T, GameplayTag> tagOf) {
        AbilitySystemComponent system = ESEntityRuntime.findCached(body, AbilitySystemComponent.class);
        GameplayTagContainer plain = system == null ? plain(body) : GameplayTagContainer.EMPTY;
        if (system == null && plain.isEmpty()) {
            return null;
        }
        for (T row : rows) {
            GameplayTag tag = tagOf.apply(row);
            if (tag.isValid() && (system != null ? system.hasTag(tag) : plain.hasTag(tag))) {
                return row;
            }
        }
        return null;
    }

    /** Every tag {@code body} holds: a set nobody can change, empty for one that holds none. */
    public static GameplayTagContainer of(@Nullable Entity body) {
        return view(body).frozenCopy();
    }

    /** {@link #of} to ask at once and not keep: it changes as the body's tags do. */
    public static GameplayTagContainer view(@Nullable Entity body) {
        if (body == null) {
            return GameplayTagContainer.EMPTY;
        }
        AbilitySystemComponent system = AbilitySystems.of(body);
        return system != null ? system.ownedTags() : plain(body);
    }

    /**
     * Seconds until the last of the effects that put {@code tag} on {@code body} runs out: -1 when one of them never
     * does, and when something else has put it on too. The server's, whose effects these are.
     */
    static float secondsLeft(Entity body, GameplayTag tag) {
        AbilitySystemComponent system = AbilitySystems.of(body);
        if (system != null) {
            return system.effects().timeRemaining(tag, system.tagCount(tag));
        }
        PlainBodyTarget parked = PlainBodyEffects.of(body);
        return parked == null ? -1f : parked.secondsLeft(tag);
    }

    /** Ticks a client has had a body it still takes what it is told of it for what was so before. */
    private static final int JUST_HERE = 5;

    private static final int LONG_AGO = 200;

    /**
     * Ticks this client has seen {@code body} hold what it holds, at least; a long time when it held it as it came into
     * sight.
     */
    public static int ticksHeld(Entity body) {
        AbilitySystemComponent system = ESEntityRuntime.findCached(body, AbilitySystemComponent.class);
        int since = system != null ? system.tagsMovedAt() : PlainBodyCopies.toldAt(body);
        return since <= JUST_HERE ? LONG_AGO : body.tickCount - since;
    }

    private static GameplayTagContainer plain(Entity body) {
        if (body.level().isClientSide()) {
            return PlainBodyCopies.tags(body);
        }
        PlainBodyTarget parked = PlainBodyEffects.of(body);
        return parked == null ? GameplayTagContainer.EMPTY : parked.ownedTags();
    }
}
