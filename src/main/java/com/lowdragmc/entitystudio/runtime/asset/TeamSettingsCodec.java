package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamAttitude;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamSettings;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * NBT form of a {@link TeamSettings} — the {@code data} of an {@code es_team_settings} asset.
 *
 * <pre>
 *   teams:     [ {team: "team.ares", friendlyFire: 1b, description: "…"}, … ]
 *   attitudes: [ {from: "team.mercenary", towards: "team.ares", attitude: "FRIENDLY", bothWays: 1b}, … ]
 * </pre>
 *
 * <p>Empty lists, a false flag and an empty description are omitted, as every codec here does; an unknown attitude
 * reads as neutral rather than failing the table.
 */
public final class TeamSettingsCodec {

    public static final String TYPE = "es_team_settings";

    private TeamSettingsCodec() {}

    public static CompoundTag write(TeamSettings settings) {
        CompoundTag tag = new CompoundTag();
        if (!settings.teams().isEmpty()) {
            ListTag teams = new ListTag();
            for (TeamSettings.TeamDef team : settings.teams()) {
                CompoundTag each = new CompoundTag();
                each.putString("team", team.team().name());
                if (team.friendlyFire()) {
                    each.putBoolean("friendlyFire", true);
                }
                if (!team.description().isEmpty()) {
                    each.putString("description", team.description());
                }
                teams.add(each);
            }
            tag.put("teams", teams);
        }
        if (!settings.attitudes().isEmpty()) {
            ListTag attitudes = new ListTag();
            for (TeamSettings.AttitudeDef attitude : settings.attitudes()) {
                CompoundTag each = new CompoundTag();
                each.putString("from", attitude.from().name());
                each.putString("towards", attitude.towards().name());
                each.putString("attitude", attitude.attitude().name());
                if (attitude.bothWays()) {
                    each.putBoolean("bothWays", true);
                }
                attitudes.add(each);
            }
            tag.put("attitudes", attitudes);
        }
        return tag;
    }

    public static TeamSettings read(CompoundTag tag) {
        List<TeamSettings.TeamDef> teams = new ArrayList<>();
        for (Tag each : tag.getList("teams", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) each;
            teams.add(new TeamSettings.TeamDef(
                    GameplayTag.of(row.getString("team")),
                    row.getBoolean("friendlyFire"),
                    row.getString("description")));
        }
        List<TeamSettings.AttitudeDef> attitudes = new ArrayList<>();
        for (Tag each : tag.getList("attitudes", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) each;
            attitudes.add(new TeamSettings.AttitudeDef(
                    GameplayTag.of(row.getString("from")),
                    GameplayTag.of(row.getString("towards")),
                    attitude(row.getString("attitude")),
                    row.getBoolean("bothWays")));
        }
        return new TeamSettings(teams, attitudes);
    }

    private static TeamAttitude attitude(String name) {
        try {
            return TeamAttitude.valueOf(name.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            return TeamAttitude.NEUTRAL;
        }
    }
}
