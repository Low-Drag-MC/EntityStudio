package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MoveIntentBlockType;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.Nullable;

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
 * registered types. A type registered as client-only is not asked — a mover simulates on both sides, so none
 * is — and a type whose sample cannot be made or described outside a tree is skipped, and said once. The
 * editor asks first on the render thread ({@code MoveInputDocs}, {@code EsMovementTypeHandles}), so a search
 * running on a picker's own thread finds the answer already made.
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
    public record MoverClass(String typeId, String labelKey, Set<MoveIntentBlockType<?>> reads, List<String> modeIds) {}

    private static volatile List<MoverClass> all = List.of();
    private static volatile int knownTypes = -1;

    private MoverClasses() {}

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

    private static synchronized void rebuild() {
        int count = ESComponents.count();
        if (knownTypes == count) {
            return;
        }
        List<MoverClass> found = new ArrayList<>();
        for (ESComponentType type : ESComponents.all()) {
            if (type.isClientOnly()) {
                continue;
            }
            try {
                ESComponent sample = ESComponents.create(type.id());
                if (sample instanceof MovementComponent mover) {
                    found.add(new MoverClass(
                            type.id(), type.displayName(), mover.inputBlocksRead(), mover.declaredModeIds()));
                }
            } catch (RuntimeException refused) {
                WarnOnce.warn(
                        "mover-class-sample:" + type.id(),
                        "The component type '{}' could not be made and asked what it is outside a tree ({}), so "
                                + "it is not listed as a mover even if it is one.",
                        type.id(),
                        refused.toString());
            }
        }
        all = List.copyOf(found);
        knownTypes = count;
    }
}
