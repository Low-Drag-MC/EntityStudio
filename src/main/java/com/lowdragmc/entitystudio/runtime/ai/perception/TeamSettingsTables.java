package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.asset.AssetFolders;
import com.lowdragmc.entitystudio.runtime.asset.TeamSettingsCodec;
import java.io.File;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Reads every team settings table in the asset library and declares what they hold ({@link Teams#declare}) —
 * doc 52 §4.19.21, the way {@code CollisionSettingsTables} reads collision settings.
 *
 * <p>Both sides, at startup, and again on the server before a level starts: the library on disk is what an integrated
 * client and a dedicated server both read. A table is any file named {@code *.es_team_settings.nbt} under a namespace of
 * the library; the derived {@code cache} and the {@code sources} folders are skipped. Each is declared under its path,
 * in path order, so two machines reading one library agree which of two rows for the same pair wins; a table gone from
 * disk since the last read has what it declared taken back.
 *
 * <p>And when the server stops, what was set about teams while it ran goes with it ({@link Teams#resetOverrides}).
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class TeamSettingsTables {

    /** The file suffix a table is saved under; the resource name is {@link TeamSettingsCodec#TYPE}. */
    public static final String SUFFIX = "." + TeamSettingsCodec.TYPE + ".nbt";

    /** The paths the last read declared, so that the next can take back a table no longer there. */
    private static Set<String> declared = Set.of();

    private TeamSettingsTables() {}

    /** The server reads the library again before it has a level. */
    @SubscribeEvent
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        int tables = load();
        if (tables > 0) {
            EntityStudio.LOGGER.info("[es] {} team settings tables read", tables);
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        Teams.resetOverrides();
    }

    /** Reads and declares every table in the library, mods' included ({@link AssetFolders}); returns how many. */
    public static int load() {
        Map<String, File> namespaces;
        try {
            namespaces = AssetFolders.all();
        } catch (RuntimeException e) {
            // no game directory — a unit test, or a launcher that has not decided one
            return 0;
        }
        return load(namespaces);
    }

    /**
     * After the editor wrote a table: the library is read again, and what the editor declared on the way is taken
     * back — so the teams declared are exactly what is on disk, as after a start.
     */
    public static void reload() {
        load();
        Teams.removeSource(Teams.EDITOR);
    }

    /** {@link #load()} against an explicit root laid out as the assets directory is, for tests. */
    public static int load(@Nullable File root) {
        if (root == null || !root.isDirectory()) {
            return 0;
        }
        return load(AssetFolders.under(root));
    }

    private static synchronized int load(Map<String, File> namespaces) {
        Set<String> now = new LinkedHashSet<>();
        for (Map.Entry<String, File> table :
                AssetFolders.collect(namespaces, SUFFIX).entrySet()) {
            TeamSettings settings = read(table.getValue());
            if (settings != null) {
                Teams.declare(table.getKey(), settings);
                now.add(table.getKey());
            }
        }
        for (String gone : declared) {
            if (!now.contains(gone)) {
                Teams.removeSource(gone);
            }
        }
        declared = Set.copyOf(now);
        return now.size();
    }

    /** The table in a file, or null when it is not one. */
    @Nullable
    public static TeamSettings read(File file) {
        CompoundTag data = AssetFile.read(file, TeamSettingsCodec.TYPE);
        return data == null ? null : TeamSettingsCodec.read(data);
    }

    /** Writes a table in the library's envelope, so the editor's resource panel lists it. */
    public static boolean write(File file, TeamSettings settings) {
        return AssetFile.write(file, TeamSettingsCodec.TYPE, TeamSettingsCodec.write(settings));
    }
}
