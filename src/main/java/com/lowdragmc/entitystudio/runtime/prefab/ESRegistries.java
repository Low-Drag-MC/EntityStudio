package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.lowdraglib2.Platform;
import net.minecraft.core.RegistryAccess;

/**
 * The {@link RegistryAccess} component serialization hands to LDLib2's reflective serializer.
 *
 * <p>Not {@code Platform.getFrozenRegistry()} directly, which is the obvious choice and the wrong
 * one: it routes through {@code LDLib2.isRemote()} into {@code Minecraft.getInstance()}, so it
 * cannot answer in a plain JUnit process — and four of this package's test classes serialize
 * components without a game (see {@code PersistedParserHeadlessTest}).
 *
 * <p>A prefab holds no registry-backed values — every field is a string, a number or a uuid — so
 * the fallback is not a degraded mode here, it is simply the unused argument. {@link
 * RegistryAccess#EMPTY} rather than {@code fromRegistryOfRegistries(BuiltInRegistries.REGISTRY)}
 * for the same reason, and because the latter drags in {@code BuiltInRegistries}, whose class
 * initialiser throws {@code "Not bootstrapped"} outside a launched game — and once it has thrown,
 * it stays broken for the rest of the JVM, taking every later test in the run with it.
 *
 * <p>If a component ever does persist a {@code Block} or an {@code ItemStack}, that is the day this
 * stops being true and the field has to carry its own codec.
 */
public final class ESRegistries {

    /**
     * Set once {@link Platform} has proved it cannot answer here.
     *
     * <p>Latched rather than retried because the failure is permanent (there is no game and there
     * will not be one) and because it is not cheap: the throw happens inside a class initialiser, so
     * every later attempt costs a {@code NoClassDefFoundError}. This runs once per component per
     * save and per prefab instantiation.
     */
    private static volatile boolean platformUnavailable;

    private ESRegistries() {
    }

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
