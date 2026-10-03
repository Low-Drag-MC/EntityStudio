package com.lowdragmc.entitystudio.runtime.navigation;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * <b>The client's copy of the cells {@code /es nav show} sent</b> — what the navigation renderer draws.
 *
 * <p>⚠️ Here in {@code runtime}, holding data only: {@code runtime} may not name
 * {@code net.minecraft.client} ({@code ArchitectureGuardTest}), so the drawing lives in
 * {@code client.render.NavDebugRenderer} and reads from this. A picture of the server a moment ago,
 * for drawing — nothing may act on it.
 */
public final class NavDebugView {

    private static final Long2ObjectOpenHashMap<long[]> SECTIONS = new Long2ObjectOpenHashMap<>();

    private NavDebugView() {
    }

    static void receive(NavDebugPayloads.Sections payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            for (NavDebugPayloads.SectionCells section : payload.sections()) {
                SECTIONS.put(section.key(), section.cells());
            }
        });
    }

    static void receive(NavDebugPayloads.Forget payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (payload.all()) {
                SECTIONS.clear();
                return;
            }
            for (long key : payload.keys()) {
                SECTIONS.remove(key);
            }
        });
    }

    public static boolean isEmpty() {
        return SECTIONS.isEmpty();
    }

    /** Each section's key and cells — the entry is reused from one to the next, as fastutil's fast iteration does. Client thread. */
    public static Iterable<Long2ObjectMap.Entry<long[]>> sections() {
        return Long2ObjectMaps.fastIterable(SECTIONS);
    }

    /** Leaving a world leaves nothing drawn. */
    public static void reset() {
        SECTIONS.clear();
    }
}
