package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;

/**
 * Minecraft's own states of a body, held as the standard tags that name them: on fire is {@code state.burning}, poisoned
 * is {@code state.poisoned}, withered is {@code state.withered} — however it got there, lava or a potion as much as one
 * of our effects. So whatever reads the tag (an effect's requirement, a script, a reaction) answers a body set alight by
 * vanilla as one set alight by us.
 *
 * <p>A table, open to other mods: {@link #register} adds a state, from a predicate or a vanilla effect. Read on the
 * server, every tick of the body ({@link Held#reconcile}) — a predicate is a field or a map lookup, and there are a
 * handful; a body with an ability system holds them replicated, so its clients see them as its effects' tags.
 *
 * <p>Only states with a standard name are in it. Freezing has one ({@code state.frozen}) and is not here: the frozen
 * state is not decided yet (the built-in standards line, 2026-11-22).
 */
public final class VanillaStates {

    /** One state: held while {@code holds} says so. */
    public record Entry(GameplayTag tag, Predicate<LivingEntity> holds) {
        public Entry {
            Objects.requireNonNull(tag, "tag");
            Objects.requireNonNull(holds, "holds");
        }
    }

    private static final List<Entry> ENTRIES = new CopyOnWriteArrayList<>();

    static {
        register(EsGameplayTags.STATE_BURNING, LivingEntity::isOnFire);
        register(EsGameplayTags.STATE_POISONED, MobEffects.POISON);
        register(EsGameplayTags.STATE_WITHERED, MobEffects.WITHER);
    }

    private VanillaStates() {}

    /** {@code tag} on every body for which {@code holds} is true. Call during common setup. */
    public static void register(GameplayTag tag, Predicate<LivingEntity> holds) {
        ENTRIES.add(new Entry(tag, holds));
    }

    /** {@code tag} on every body under {@code effect}, at any level. */
    public static void register(GameplayTag tag, Holder<MobEffect> effect) {
        Objects.requireNonNull(effect, "effect");
        register(tag, body -> body.hasEffect(effect));
    }

    /** The table, in the order it was registered. */
    public static List<Entry> entries() {
        return List.copyOf(ENTRIES);
    }

    /** What changed: {@code tag} to be held, or let go. */
    @FunctionalInterface
    public interface Changes {
        void changed(GameplayTag tag, boolean held);
    }

    /** Which of the table one body holds now — kept on the body, so only a change is told. */
    public static final class Held {

        private boolean[] held = new boolean[0];

        /** Tells {@code changes} of every state {@code body} has come into or out of since the last call. */
        public void reconcile(LivingEntity body, Changes changes) {
            List<Entry> entries = ENTRIES;
            int size = entries.size();
            if (held.length < size) {
                held = Arrays.copyOf(held, size);
            }
            for (int i = 0; i < size; i++) {
                Entry entry = entries.get(i);
                boolean now = entry.holds().test(body);
                if (now != held[i]) {
                    held[i] = now;
                    changes.changed(entry.tag(), now);
                }
            }
        }

        /** How many of the states held now are {@code tag}. */
        public int count(GameplayTag tag) {
            List<Entry> entries = ENTRIES;
            int count = 0;
            for (int i = 0; i < held.length && i < entries.size(); i++) {
                if (held[i] && entries.get(i).tag().equals(tag)) {
                    count++;
                }
            }
            return count;
        }

        /** Lets go of everything held, as a body that stops being watched. */
        public void releaseAll(Changes changes) {
            List<Entry> entries = ENTRIES;
            for (int i = 0; i < held.length && i < entries.size(); i++) {
                if (held[i]) {
                    held[i] = false;
                    changes.changed(entries.get(i).tag(), false);
                }
            }
        }
    }
}
