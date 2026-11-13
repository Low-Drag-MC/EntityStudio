package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.Platform;
import net.minecraft.core.RegistryAccess;

/**
 * The {@link RegistryAccess} component serialization hands to LDLib2's reflective serializer.
 *
 * <p>Not {@code Platform.getFrozenRegistry()} alone: it routes through {@code LDLib2.isRemote()} into
 * {@code Minecraft.getInstance()}, so it cannot answer in a plain JUnit process, and unit tests serialize components
 * without a game.
 *
 * <p>The fallback is {@link RegistryAccess#EMPTY}, not {@code fromRegistryOfRegistries(BuiltInRegistries.REGISTRY)},
 * which drags in {@code BuiltInRegistries}: its class initialiser throws {@code "Not bootstrapped"} outside a launched
 * game and stays broken for the rest of the JVM, taking every later test with it. The empty lookup serves only such a
 * process; a registry-backed field (an item renderer's {@code ItemStack}) is serialized in a game, where the platform
 * answers.
 */
public final class ESRegistries {

    /**
     * Set once {@link Platform} has proved it cannot answer here. Latched because the failure is permanent (there is
     * no game and will not be one) and not cheap: the throw happens inside a class initialiser, so every later attempt
     * costs a {@code NoClassDefFoundError}, and this runs per component per save and per instantiation.
     */
    private static volatile boolean platformUnavailable;

    private ESRegistries() {}

    public static RegistryAccess lookup() {
        if (!platformUnavailable) {
            try {
                RegistryAccess access = Platform.getFrozenRegistry();
                if (access != null) {
                    return access;
                }
            } catch (Throwable ignored) {
                // no game around (unit tests, headless tooling)
            }
            platformUnavailable = true;
        }
        return RegistryAccess.EMPTY;
    }
}
