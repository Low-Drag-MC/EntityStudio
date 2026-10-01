package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * <b>What a trace met</b> — Unreal's {@code OutHits}, its {@code OutHit} and the {@code bool} its traces answer, all
 * three from one query, so a trace node is a single trace and a multi trace at once.
 *
 * @param hits        everything met, nearest first, up to and including the first thing that blocked
 * @param blockingHit the first thing that blocked, or none
 * @param hit         whether anything blocked — not whether anything was met: an attack overlaps a hurt box, so a
 *                    trace by the attack channel straight through a body says no and still lists the body in Hits
 */
@ScriptStruct
@ScriptClass(category = "es_collision", threadSafe = true)
public record TraceResults(@ScriptProperty List<HitResult> hits, @ScriptProperty @Nullable HitResult blockingHit,
                           @ScriptProperty boolean hit) {

    /** The three answers out of a multi trace's hits. */
    public static TraceResults of(List<HitResult> hits) {
        HitResult blocking = HitResult.firstBlocking(hits);
        return new TraceResults(hits, blocking, blocking != null);
    }
}
