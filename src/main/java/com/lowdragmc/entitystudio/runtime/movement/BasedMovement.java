package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MovementBase;
import com.lowdragmc.entitystudio.core.movement.MovementBaseResolver;
import com.lowdragmc.entitystudio.runtime.movement.base.BaseSearch;
import com.lowdragmc.entitystudio.runtime.movement.base.MovementBaseKinds;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3fc;

/**
 * Finds what a body is standing on, among every registered kind ({@link MovementBaseKinds}) — the world half of
 * Unreal's based movement. The carrying is {@code MoveState}'s: it stores the location relative to the base.
 */
public final class BasedMovement implements MovementBaseResolver {

    private final BaseSearch search = new BaseSearch();

    @Nullable
    private Level resolveIn;

    /**
     * What {@code body} is standing on, along its {@code up}, or null.
     *
     * @param grounded whether the body stands on anything at all: nothing is looked for in the air, which also keeps
     *                 every falling body off this path
     * @param sweptHere whether its last move was not {@code Entity.move}'s ({@link BaseSearch#movedByMinecraft})
     * @param current  the base the body is already on, handed back when it is found again
     */
    @Nullable
    public MovementBase find(
            @Nullable Entity body, boolean grounded, Vector3fc up, boolean sweptHere, @Nullable MovementBase current) {
        resolveIn = body == null ? null : body.level();
        if (body == null || !grounded) {
            return null;
        }
        return search.run(body, up, sweptHere, current);
    }

    /** Which level {@link #resolve} looks in, for a caller that resolves before it finds. */
    public void resolveIn(@Nullable Level level) {
        resolveIn = level;
    }

    /**
     * In the mover's own level: an entity id names nothing outside its level, and resolving one in the wrong
     * dimension would attach the body to whatever happened to share the number.
     */
    @Nullable
    @Override
    public MovementBase resolve(int kind, long key, int part) {
        return resolveIn == null ? null : MovementBaseKinds.resolve(resolveIn, kind, key, part);
    }
}
