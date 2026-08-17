package com.lowdragmc.entitystudio.mixin;

import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Makes every entity an {@link IESEntity}.
 *
 * <p>The interface is all defaults reading a data attachment, so this adds no field and no state to
 * {@code Entity} — an entity carrying nothing pays one map lookup on tick and nothing else. That is
 * the reason it can be applied this broadly: the alternative, a base class or a marker interface
 * mods opt into, would mean vanilla mobs could never wear EntityStudio content, and "attach a pair
 * of wings to a pig" is the case this whole layer exists for.
 *
 * <p><b>Why a mixin at all.</b> There is no other way to make a class you do not own implement an
 * interface. That is the whole of it — this file adds no method and no field, and the interface's
 * defaults read a data attachment, so an entity carrying nothing is unchanged in every observable
 * way.
 *
 * <p>Ticking is <b>not</b> done here. An earlier version injected into {@code Entity.tick}, which
 * looked equivalent and is not: eight vanilla families ({@code Display}, {@code Interaction},
 * {@code Marker}, {@code EndCrystal}, {@code BlockAttachedEntity} and so item frames and paintings,
 * {@code FallingBlockEntity}, {@code PrimedTnt}, {@code AbstractMinecart}) override {@code tick()}
 * and never call {@code super}, so mounting on any of them was accepted, replicated, and then
 * silently did nothing forever. {@code EntityTickEvent.Post} fires at the call site in
 * {@code tickNonPassenger} instead, which reaches all of them — see {@code ESEntityTicker}.
 */
@Mixin(Entity.class)
public abstract class EntityMixin implements IESEntity {
}
