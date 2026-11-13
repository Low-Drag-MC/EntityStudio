package com.lowdragmc.entitystudio.runtime.targeting;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Who is looking for targets, and from where — Unreal's {@code FTargetingSourceContext}, every field of it.
 *
 * <p>Unreal's {@code SourceSocketName} is here and, as in Unreal, no built-in task reads it — it is for a task somebody
 * writes. {@code SourceObject} likewise.
 *
 * @param sourceActor     the body the search is centred on and aimed from; the AOE and Trace tasks read
 *                        its position and turn, Source Actor adds it
 * @param instigatorActor who is responsible, when that is someone else — what "ignore the instigator" leaves out
 * @param sourceLocation  where to search from when there is no source actor, or null for the level's zero
 * @param sourceSocketName a name a custom task may read
 * @param sourceObject    anything else a custom task may read
 */
public record TargetingSourceContext(
        @Nullable Entity sourceActor,
        @Nullable Entity instigatorActor,
        @Nullable Vec3 sourceLocation,
        String sourceSocketName,
        @Nullable Object sourceObject) {

    public TargetingSourceContext {
        sourceSocketName = sourceSocketName == null ? "" : sourceSocketName;
    }

    /** Centred on a body — what the ability task and the script node make. */
    public static TargetingSourceContext of(Entity sourceActor) {
        return new TargetingSourceContext(sourceActor, null, null, "", null);
    }

    public TargetingSourceContext withInstigator(@Nullable Entity instigator) {
        return new TargetingSourceContext(sourceActor, instigator, sourceLocation, sourceSocketName, sourceObject);
    }

    /**
     * Where the search starts: the source actor, else the written location, else the level's zero — Unreal's
     * {@code UTargetingSelectionTask_AOE::GetSourceLocation}.
     */
    public Vec3 location() {
        if (sourceActor != null) {
            return sourceActor.position();
        }
        return sourceLocation != null ? sourceLocation : Vec3.ZERO;
    }

    /**
     * The level to search — the source actor's, else the instigator's.
     *
     * <p>Unreal's {@code UTargetingTask::GetSourceContextWorld} falls back to the task's own world, which is null for a
     * task inside a preset, so a context with only a location silently finds nothing there. A location needs a level
     * here too, and one without either body is said out loud by {@link Targeting}.
     */
    @Nullable
    public Level level() {
        if (sourceActor != null) {
            return sourceActor.level();
        }
        return instigatorActor != null ? instigatorActor.level() : null;
    }
}
