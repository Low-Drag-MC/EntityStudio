package com.lowdragmc.entitystudio.runtime.movement.base;

import com.lowdragmc.entitystudio.core.movement.MovementBase;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Every kind of movement base. A {@code BaseRef} names a kind by its position here, ordered by id, so two ends with
 * the same mods agree on the number whatever order the mods loaded in.
 *
 * <p>Register in mod construction or common setup, before any world exists: a registration shifts the positions of
 * every kind sorted after it, and a base already found carries its kind's position.
 */
public final class MovementBaseKinds {

    private static final Map<ResourceLocation, MovementBaseKind> BY_ID = new HashMap<>();
    private static volatile MovementBaseKind[] sorted = new MovementBaseKind[0];

    private MovementBaseKinds() {}

    /** Registers {@code kind}, or answers the one already registered under its id. */
    @SuppressWarnings("unchecked")
    public static synchronized <K extends MovementBaseKind> K register(K kind) {
        MovementBaseKind existing = BY_ID.putIfAbsent(kind.id(), kind);
        if (existing != null) {
            return (K) existing;
        }
        MovementBaseKind[] next = BY_ID.values().toArray(MovementBaseKind[]::new);
        // as written, namespace first — ResourceLocation's own order compares the path first
        Arrays.sort(next, Comparator.comparing(each -> each.id().toString()));
        sorted = next;
        return kind;
    }

    /** The built-in kinds, both sides, from common setup. */
    public static void bootstrap() {
        register(EntityBaseKind.INSTANCE);
        MineBox3DBodyKind.bootstrap();
        // with no ships to find as well: the kinds' order is the same on two ends of which one has a mod with them
        register(ShipBaseKind.INSTANCE);
    }

    public static List<MovementBaseKind> all() {
        return List.of(sorted);
    }

    /** Linear: there are a handful of kinds, and this is asked once per base found. */
    public static int indexOf(MovementBaseKind kind) {
        MovementBaseKind[] kinds = sorted;
        for (int i = 0; i < kinds.length; i++) {
            if (kinds[i] == kind) {
                return i;
            }
        }
        throw new IllegalStateException("movement base kind not registered: " + kind.id());
    }

    @Nullable
    public static MovementBaseKind byIndex(int index) {
        MovementBaseKind[] kinds = sorted;
        return index >= 0 && index < kinds.length ? kinds[index] : null;
    }

    @Nullable
    public static MovementBaseKind byId(ResourceLocation id) {
        MovementBaseKind[] kinds = sorted;
        for (MovementBaseKind kind : kinds) {
            if (kind.id().equals(id)) {
                return kind;
            }
        }
        return null;
    }

    /** Asks every kind what {@code search}'s body stands on. */
    static void findAll(BaseSearch search) {
        MovementBaseKind[] kinds = sorted;
        for (MovementBaseKind kind : kinds) {
            kind.find(search);
        }
    }

    /** What a {@code BaseRef} names, for a reader. */
    public static String describe(Level level, int kind, long key, int part) {
        MovementBaseKind found = byIndex(kind);
        return found == null ? "unknown kind " + kind + " #" + key : found.describe(level, key, part);
    }

    /** The base a {@code BaseRef} names, in {@code level}; null for a kind this side does not know. */
    @Nullable
    public static MovementBase resolve(Level level, int kind, long key, int part) {
        MovementBaseKind found = byIndex(kind);
        return found == null ? null : found.resolve(level, key, part);
    }
}
