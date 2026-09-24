package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.movement.EntityLocator;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;

/**
 * <b>A {@link MoveToMove} whose target moves</b> — Unreal's {@code FLayeredMove_MoveToDynamic}
 * ({@code BasicLayeredMoves.h:312-339}, {@code .cpp:521-569}).
 *
 * <p>Either follow an entity, whose position becomes {@link #target} at the start of every tick, or
 * leave {@link #locationEntity} at {@link EntityLocator#NONE} and move {@link #target} yourself. The
 * line still starts at {@link #start}, so a target that runs away makes the line longer and the body
 * faster — Unreal's, exactly.
 *
 * <p>⚠️ An entity this side cannot find — gone, unloaded — leaves the target where it last was, as
 * Unreal's null {@code LocationActor} does.
 */
public final class MoveToDynamicMove extends MoveToMove {

    public static final LayeredMoveType<MoveToDynamicMove> TYPE =
            LayeredMoves.register("es:move_to_dynamic", MoveToDynamicMove::new);

    /** The entity to move to — Unreal's {@code LocationActor}. {@link EntityLocator#NONE} to move {@link #target} by hand. */
    public int locationEntity = EntityLocator.NONE;

    public MoveToDynamicMove() {
    }

    @Override
    public LayeredMoveType<?> type() {
        return TYPE;
    }

    @Override
    public boolean generateMove(MoveState state, MoveInput input, MoveEnv env,
                                SharedSettings settings, ProposedMove out) {
        if (locationEntity != EntityLocator.NONE && env.entities != null) {
            env.entities.locate(locationEntity, target);
        }
        return super.generateMove(state, input, env, settings, out);
    }

    @Override
    public void write(ESStateOut out) {
        super.write(out);
        out.i32(locationEntity);
    }

    @Override
    public void read(ESStateIn in) {
        super.read(in);
        locationEntity = in.i32();
    }

    @Override
    public LayeredMove copy() {
        MoveToDynamicMove copy = copyMoveTo(new MoveToDynamicMove());
        copy.locationEntity = locationEntity;
        return copy;
    }
}
