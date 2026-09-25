package com.lowdragmc.entitystudio.runtime.targeting.tasks;

import com.lowdragmc.entitystudio.runtime.collision.LoadedBlocks;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingRequest;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingResult;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingTaskTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Drops what a wall hides</b> — ours; Unreal leaves it to a Blueprint filter. A line of blocks from the
 * source's eyes (or the context's location) to the middle of the body; a block in the way drops it. Blocks
 * only, from loaded chunks — the same test an attack's {@code Line Of Sight} makes, so a lock-on and the
 * swing it aims agree about what a wall is.
 */
public class LineOfSightFilter extends FilterTask {

    @Override
    public TargetingTaskTypes.Type<?> type() {
        return TargetingTaskTypes.LINE_OF_SIGHT;
    }

    @Override
    protected boolean shouldRemove(TargetingRequest request, TargetingResult result) {
        Entity actor = result.actor();
        Level level = request.context().level();
        if (actor == null || level == null) {
            return true;
        }
        Entity source = request.context().sourceActor();
        Vec3 from = source != null ? source.getEyePosition() : request.context().location();
        Vec3 to = actor.getBoundingBox().getCenter();
        BlockHitResult wall = new LoadedBlocks(level).clip(from, to);
        return wall != null && wall.getType() != HitResult.Type.MISS;
    }
}
