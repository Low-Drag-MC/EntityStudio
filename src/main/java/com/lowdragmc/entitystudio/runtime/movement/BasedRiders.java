package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A level's bodies standing on a base</b>, carried once more when the level has ticked
 * ({@link MovementComponent#carryAfterTick}).
 *
 * <p>⚠️ {@link EventPriority#LOWEST}: after whatever moves bases at the end of a tick — MineBox3D steps its rigid
 * bodies on the same events — so a body stands where its base ended the tick. A physics mod stepping later than that
 * leaves its riders a tick behind. A client level has its pass from {@code ESClientRuntime}, after the client tick.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class BasedRiders {

    private final List<MovementComponent> riders = new ArrayList<>();
    private final com.lowdragmc.entitystudio.runtime.movement.base.EntityBaseTracks entityBases =
            new com.lowdragmc.entitystudio.runtime.movement.base.EntityBaseTracks();

    /** Where the entities stood on were at the ends of this level's last ticks — what their speed is measured by. */
    public com.lowdragmc.entitystudio.runtime.movement.base.EntityBaseTracks entityBases() {
        return entityBases;
    }

    /** Lists {@code mover} among {@code level}'s riders, once. */
    static void track(MovementComponent mover, Level level) {
        BasedRiders list = ESLevelRuntime.of(level).riders();
        if (mover.listedIn != list) {
            if (mover.listedIn != null) {
                mover.listedIn.riders.remove(mover);
            }
            mover.listedIn = list;
            list.riders.add(mover);
        }
    }

    /** A mover that has stopped: not carried by anything any more. */
    static void untrack(MovementComponent mover) {
        if (mover.listedIn != null) {
            mover.listedIn.riders.remove(mover);
            mover.listedIn = null;
        }
    }

    /**
     * The pass for {@code level}: every rider carried, those no longer riding let go of; then where the entities stood
     * on are, as the tick ends.
     */
    public static void carryRiders(Level level) {
        ESLevelRuntime runtime = ESLevelRuntime.existing(level);
        BasedRiders list = runtime == null ? null : runtime.ridersOrNull();
        if (list == null) {
            return;
        }
        list.carry();
        list.entityBases.sample(level);
    }

    private void carry() {
        if (riders.isEmpty()) {
            return;
        }
        List<MovementComponent> riders = this.riders;
        for (int i = riders.size() - 1; i >= 0; i--) {
            MovementComponent mover = riders.get(i);
            if (!mover.carryAfterTick()) {
                mover.listedIn = null;
                MovementComponent last = riders.removeLast();
                if (i < riders.size()) {
                    riders.set(i, last);
                }
            }
        }
    }

    /** How many bodies {@code level} carries after its tick — tests and the debugger. */
    public static int count(Level level) {
        ESLevelRuntime runtime = ESLevelRuntime.existing(level);
        BasedRiders list = runtime == null ? null : runtime.ridersOrNull();
        return list == null ? 0 : list.riders.size();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!event.getLevel().isClientSide) {
            carryRiders(event.getLevel());
        }
    }
}
