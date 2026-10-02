package com.lowdragmc.entitystudio.runtime.warp;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;

/**
 * <b>One Motion Warping window of a montage</b> — Unreal's {@code FMotionWarpingWindowData}
 * ({@code MotionWarpingComponent.h:39-52}): when it is, in track seconds, and the warp target it bends the travel toward.
 * Unreal carries the notify itself, whose target name is what a script reads off it; here the name is the field.
 *
 * @param startTime      where the window opens, track seconds
 * @param endTime        where it shuts
 * @param warpTargetName the target it warps toward; empty for a window that takes none — a root motion scale, a
 *                       script's — or one left unnamed
 */
@ScriptStruct
@ScriptClass(threadSafe = true)
public record MotionWarpingWindowData(@ScriptProperty float startTime, @ScriptProperty float endTime,
                                      @ScriptProperty String warpTargetName) {
}
