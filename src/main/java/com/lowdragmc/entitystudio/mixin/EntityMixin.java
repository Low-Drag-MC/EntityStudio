package com.lowdragmc.entitystudio.mixin;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityInstances;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Makes every entity an {@link IESEntity}.
 *
 * <p>The interface is all defaults reading a data attachment, so this adds no field and no state to
 * {@code Entity} — an entity carrying nothing pays one map lookup on tick and nothing else. That is
 * the reason it can be applied this broadly: the alternative, a base class or a marker interface
 * mods opt into, would mean vanilla mobs could never wear EntityStudio content, and "attach a pair
 * of wings to a pig" is the case this whole layer exists for.
 *
 * <p><b>Why a mixin at all.</b> NeoForge has no event for "an entity ticked" that can also make it
 * implement an interface, and the tick hooks it does have ({@code EntityTickEvent}) are not fired
 * on the path {@code ServerPlayer} actually takes. Making the seam an interface + one injection
 * keeps everything else — the mounts, the trees, the components — in ordinary code that tests can
 * reach without a mixin environment.
 */
@Mixin(Entity.class)
public abstract class EntityMixin implements IESEntity {

    /**
     * Advances this entity's prefab trees.
     *
     * <p>TAIL rather than HEAD so the trees see the position and rotation this tick produced, and
     * on the entity tick rather than the render frame so an entity that is off screen — or on a
     * dedicated server, where there are no frames at all — keeps running.
     */
    @Inject(method = "tick", at = @At("TAIL"))
    private void entitystudio$tickMounts(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        // The overwhelming majority of entities carry nothing, so this is the fast path out — but
        // it cannot be "has content" alone: the tick is also what tears the trees down, and an
        // entity whose last mount was just removed has no content and still has a tree. Skipping it
        // there left the tree running forever, drawn by nothing and freed by nothing.
        if (hasESContent() || ESEntityInstances.isTracked(self)) {
            ESEntityInstances.tick(self);
        }
    }
}
