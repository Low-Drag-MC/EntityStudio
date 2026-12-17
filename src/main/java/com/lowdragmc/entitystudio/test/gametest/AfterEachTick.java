package com.lowdragmc.entitystudio.test.gametest;

import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * A listener at the end of every entity's tick, after its trees ran (ESEntityTicker, NORMAL): stopped by the test, or
 * by itself once the entity is gone or the test is past its time, so one that fails leaves nothing listening.
 */
final class AfterEachTick implements Consumer<EntityTickEvent.Post> {
    private final Entity entity;
    private final long until;
    private final Consumer<EntityTickEvent.Post> listener;

    AfterEachTick(GameTestHelper helper, Entity entity, Consumer<EntityTickEvent.Post> listener) {
        this.entity = entity;
        this.until = helper.getLevel().getGameTime() + 1300;
        this.listener = listener;
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, EntityTickEvent.Post.class, this);
    }

    @Override
    public void accept(EntityTickEvent.Post event) {
        if (entity.isRemoved() || entity.level().getGameTime() > until) {
            stop();
            return;
        }
        listener.accept(event);
    }

    void stop() {
        NeoForge.EVENT_BUS.unregister(this);
    }
}
