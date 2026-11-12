package com.lowdragmc.entitystudio.runtime.ai.perception.senses;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ai.perception.Teams;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * <b>A body telling its team about an enemy</b> — Unreal's {@code FAITeamStimulusEvent} ({@code AISense_Team.h:13-49}):
 * where the broadcaster stands and what team it is on are taken when it is made, as Unreal's constructor does.
 *
 * @param broadcaster       who tells
 * @param enemy             whom about — the stimulus's source
 * @param lastKnownLocation where the enemy was last known to be — the stimulus's place
 * @param range             how far from the broadcaster a teammate hears it, blocks
 * @param informationAge    how old the news is, seconds — the stimulus's age
 * @param strength          the stimulus's strength
 * @param broadcastLocation where the broadcaster stood — the receiver's place on the stimulus
 * @param team              the broadcaster's team; only a listener on the same one hears it
 */
public record TeamStimulusEvent(
        Entity broadcaster,
        Entity enemy,
        Vec3 lastKnownLocation,
        float range,
        float informationAge,
        float strength,
        Vec3 broadcastLocation,
        GameplayTag team) {

    /** Made as Unreal's: the broadcaster's place and team taken now. */
    public static TeamStimulusEvent of(
            Entity broadcaster,
            Entity enemy,
            Vec3 lastKnownLocation,
            float range,
            float informationAge,
            float strength) {
        return new TeamStimulusEvent(
                broadcaster,
                enemy,
                lastKnownLocation,
                range,
                informationAge,
                strength,
                SightSense.targetLocation(broadcaster),
                Teams.teamOf(broadcaster));
    }
}
