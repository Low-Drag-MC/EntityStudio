package com.lowdragmc.entitystudio.test;

import java.nio.file.Files;
import net.neoforged.fml.loading.FMLPaths;

/**
 * Whether this process's asset library came from the private dev assets (EntityStudio-Dev-Assets), which the example
 * models come from. A scenario that needs those models skips without it.
 *
 * <p>Read from the library itself rather than from a launch property: every test process (each parallel shard, the
 * multi-process server and clients) is seeded separately, and the marker travels with the seed.
 */
public final class DevAssets {
    public static final String MISSING =
            "needs the private dev assets (EntityStudio-Dev-Assets), which this run's library was not seeded from";

    private DevAssets() {}

    public static boolean present() {
        return Files.exists(FMLPaths.GAMEDIR.get().resolve("ldlib2").resolve(".dev-assets"));
    }
}
