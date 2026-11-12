package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.CollisionSettings;
import com.lowdragmc.entitystudio.runtime.asset.AssetFile;
import com.lowdragmc.entitystudio.runtime.asset.CollisionSettingsCodec;
import com.lowdragmc.lowdraglib2.LDLib2;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Reads every collision settings table in the asset library</b> and declares what they hold —
 * what Unreal's collision profile does with the {@code [/Script/Engine.CollisionProfile]} sections of
 * every ini it loads (doc 41 §3.6).
 *
 * <p>Both sides, at startup, and again on the server before a level starts — the library on disk is
 * what an integrated client and a dedicated server both read, as for tag tables ({@code TagTables}).
 * Nothing about collision crosses the wire, bits included — a volume is found by the side that asks,
 * with the bits that side handed out — so there is no table to send a joining client, unlike the tag
 * table's indices; the two sides agree because they read the same library, as they must for every
 * prefab in it.
 *
 * <p>A table is any file named {@code *.es_collision_settings.nbt} under a namespace of the library;
 * the derived {@code cache} and the {@code sources} folders are skipped. Each is declared under its
 * path, in path order, so a table read again replaces what it declared before, and two machines
 * reading one library declare the same things in the same order.
 *
 * <p>⭐ <b>A read is the whole library, every time</b> — Unreal reloads every profile from config when
 * the settings page changes ({@code UCollisionProfile::LoadProfileConfig}). A table gone from disk
 * since the last read has what it declared taken back; a profile deleted from a table is gone the
 * moment the table is saved.
 */
@EventBusSubscriber(modid = EntityStudio.MODID)
public final class CollisionSettingsTables {

    /** The file suffix a table is saved under; the resource name is {@link CollisionSettingsCodec#TYPE}. */
    public static final String SUFFIX = "." + CollisionSettingsCodec.TYPE + ".nbt";

    /**
     * What a table the editor reads or writes is declared under until the next read of the library —
     * the editor's resource layer hands over a table's contents, not its path. Taken back by
     * {@link #reload}, which declares every table under its own path instead.
     */
    public static final String EDITOR = "editor";

    /** The import cache and the model files, under the library root; see {@code TagTables.SKIPPED}. */
    private static final Set<String> SKIPPED = Set.of("entitystudio/cache", "entitystudio/sources");

    /** The paths the last read declared, so that the next can take back a table no longer there. */
    private static Set<String> declared = Set.of();

    private CollisionSettingsTables() {}

    /** The server reads the library again before it has a level to put a volume in. */
    @SubscribeEvent
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        int tables = load();
        if (tables > 0) {
            EntityStudio.LOGGER.info("[es] {} collision settings tables read", tables);
        }
    }

    /** Reads and declares every table under the library root; returns how many were read. */
    public static int load() {
        File root;
        try {
            root = LDLib2.getAssetsDir();
        } catch (RuntimeException e) {
            // no game directory — a unit test, or a launcher that has not decided one
            return 0;
        }
        return load(root);
    }

    /**
     * <b>After the editor wrote a table</b>: the library is read again, and what the editor declared
     * on the way is taken back — so the registries hold exactly what is on disk, as after a start.
     *
     * <p>In that order: the read registers every table's rows over the editor's, so a profile still in
     * a table is replaced rather than missing for a moment in between.
     */
    public static void reload() {
        load();
        CollisionProfiles.removeSource(EDITOR);
        CollisionChannels.removeRedirects(EDITOR);
    }

    /** {@link #load()} against an explicit root, for tests. */
    public static synchronized int load(@Nullable File root) {
        if (root == null || !root.isDirectory()) {
            return 0;
        }
        List<File> files = new ArrayList<>();
        File[] namespaces = root.listFiles(File::isDirectory);
        if (namespaces == null) {
            return 0;
        }
        for (File namespace : namespaces) {
            collect(root, namespace, files);
        }
        // Keyed by the path under the library — what the registries record as the source, and what a
        // second read of the same file replaces — and walked in path order rather than the order the
        // file system lists them in: when two tables declare one id the later wins, and which is later
        // has to be the same on every machine.
        TreeMap<String, File> byPath = new TreeMap<>();
        for (File file : files) {
            byPath.put(root.toPath().relativize(file.toPath()).toString().replace('\\', '/'), file);
        }
        Set<String> now = new LinkedHashSet<>();
        for (Map.Entry<String, File> table : byPath.entrySet()) {
            CollisionSettings settings = read(table.getValue());
            if (settings != null) {
                settings.applyTo(table.getKey());
                now.add(table.getKey());
            }
        }
        for (String gone : declared) {
            if (!now.contains(gone)) {
                CollisionProfiles.removeSource(gone);
                CollisionChannels.removeRedirects(gone);
            }
        }
        declared = Set.copyOf(now);
        return now.size();
    }

    private static void collect(File root, File dir, List<File> into) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                if (!SKIPPED.contains(
                        root.toPath().relativize(child.toPath()).toString().replace('\\', '/'))) {
                    collect(root, child, into);
                }
            } else if (child.getName().endsWith(SUFFIX)) {
                into.add(child);
            }
        }
    }

    /** The table in a file, or null when it is not one. */
    @Nullable
    public static CollisionSettings read(File file) {
        CompoundTag data = AssetFile.read(file, CollisionSettingsCodec.TYPE);
        return data == null ? null : CollisionSettingsCodec.read(data);
    }

    /** Writes a table in the library's envelope, so the editor's resource panel lists it. */
    public static boolean write(File file, CollisionSettings settings) {
        return AssetFile.write(file, CollisionSettingsCodec.TYPE, CollisionSettingsCodec.write(settings));
    }
}
