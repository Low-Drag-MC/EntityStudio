package com.lowdragmc.entitystudio.runtime.targeting.tasks;

import com.lowdragmc.entitystudio.runtime.combat.AttackExclusion;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingRequest;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingResult;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingTaskTypes;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.world.entity.Entity;

/**
 * <b>Keeps foes, or friends</b> — ours; Unreal has no notion of sides in the engine and leaves this to a
 * Blueprint filter. "Allied" is Minecraft's own answer, asked both ways round, as an attack's
 * {@code Hit Allies} asks it ({@link AttackExclusion#allied}): two bodies on teams of ours that are friends — where both
 * are on one, that is the whole answer — else a scoreboard team, a tamed animal and its owner.
 *
 * <p>The source itself is never kept, either way — it is neither its own foe nor its own ally. A search with
 * no source keeps everyone for {@link Keep#NOT_ALLIED} and no one for {@link Keep#ALLIED}.
 */
public class AllegianceFilter extends FilterTask {

    public enum Keep {
        /** Everyone not on the source's side — the foes. */
        NOT_ALLIED,
        /** Only those on its side. */
        ALLIED
    }

    @Configurable(name = "es.targeting.allegiance.keep", tips = "es.targeting.allegiance.keep.tips")
    public Keep keep = Keep.NOT_ALLIED;

    @Override
    public TargetingTaskTypes.Type<?> type() {
        return TargetingTaskTypes.ALLEGIANCE;
    }

    @Override
    protected boolean shouldRemove(TargetingRequest request, TargetingResult result) {
        Entity actor = result.actor();
        Entity source = request.context().sourceActor();
        if (actor == null || actor == source) {
            return true;
        }
        boolean allied = source != null && AttackExclusion.allied(source, actor);
        return keep == Keep.ALLIED ? !allied : allied;
    }
}
