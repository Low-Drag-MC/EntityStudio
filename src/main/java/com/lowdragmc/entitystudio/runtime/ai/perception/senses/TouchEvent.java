package com.lowdragmc.entitystudio.runtime.ai.perception.senses;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * <b>A body touched</b> — Unreal's {@code FAITouchEvent} ({@code AISense_Touch.h:13-38}).
 *
 * @param touchReceiver the body touched — whose perception perceives it
 * @param otherActor    who touched it — the stimulus's source
 * @param location      where — the stimulus's place, and the receiver's
 */
public record TouchEvent(Entity touchReceiver, Entity otherActor, Vec3 location) {
}
