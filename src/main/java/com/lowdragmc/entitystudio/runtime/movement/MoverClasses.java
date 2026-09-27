package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>Every kind of mover a prefab can carry, and what each one has</b> — the modes its class builds and the
 * input blocks those modes and the component read.
 *
 * <p>What the editor lists a mover's inputs and modes by. A question about the <b>class</b>, and answerable
 * without a prefab, because which modes exist is {@link MovementComponent#buildModes}'s — a prefab tunes a
 * mode's numbers, not whether it is there. (Unreal's is the other way round: its modes are a map on the
 * component that a Blueprint fills in, {@code MoverComponent.h:208-209}.)
 *
 * <p>Found by asking each registered component type for a sample and keeping the movers, once per set of
 * registered types; a type that cannot be made outside a tree is skipped, and said once.
 */
public final class MoverClasses {

    /**
     * One kind of mover.
     *
     * @param typeId    its component type id — {@code character_movement}
     * @param labelKey  what the Add Component menu calls it
     * @param reads     the input blocks it reads — {@link MovementComponent#inputBlocksRead()}
     * @param modeIds   the modes it is built with — {@link MovementComponent#declaredModeIds()}
     */
    public record MoverClass(String typeId, String labelKey, Set<MoveIntentBlockType<?>> reads,
                             List<String> modeIds) {
    }

    private static volatile List<MoverClass> all = List.of();
    private static volatile int knownTypes = -1;
    private static final Map<Class<?>, MoverClass> BY_CLASS = new ConcurrentHashMap<>();

    private MoverClasses() {
    }

    /** Every registered kind of mover, in registration order. */
    public static List<MoverClass> all() {
        if (knownTypes != ESComponents.count()) {
            rebuild();
        }
        return all;
    }

    /** The kind of mover registered under {@code typeId}, or null. */
    @Nullable
    public static MoverClass byType(String typeId) {
        for (MoverClass mover : all()) {
            if (mover.typeId().equals(typeId)) {
                return mover;
            }
        }
        return null;
    }

    /**
     * What {@code mover}'s class reads and has — from the running component itself, and remembered per class,
     * since asking builds a mode table.
     */
    public static MoverClass of(MovementComponent mover) {
        return BY_CLASS.computeIfAbsent(mover.getClass(), ignored -> describe(mover.type(), mover.type(), mover));
    }

    private static synchronized void rebuild() {
        int count = ESComponents.count();
        if (knownTypes == count) {
            return;
        }
        List<MoverClass> found = new ArrayList<>();
        for (ESComponentType type : ESComponents.all()) {
            ESComponent sample;
            try {
                sample = ESComponents.create(type.id());
            } catch (RuntimeException refused) {
                WarnOnce.warn("mover-class-sample:" + type.id(),
                        "[es] The component type '{}' could not be made outside a tree ({}), so it is not "
                                + "listed as a mover even if it is one.", type.id(), refused.toString());
                continue;
            }
            if (sample instanceof MovementComponent mover) {
                MoverClass described = describe(type.id(), type.displayName(), mover);
                BY_CLASS.putIfAbsent(mover.getClass(), described);
                found.add(described);
            }
        }
        all = List.copyOf(found);
        knownTypes = count;
    }

    private static MoverClass describe(String typeId, String labelKey, MovementComponent mover) {
        return new MoverClass(typeId, labelKey, mover.inputBlocksRead(), mover.declaredModeIds());
    }
}
