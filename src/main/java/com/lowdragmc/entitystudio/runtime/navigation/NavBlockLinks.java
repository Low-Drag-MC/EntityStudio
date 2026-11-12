package com.lowdragmc.entitystudio.runtime.navigation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavIds;
import com.lowdragmc.entitystudio.core.navigation.NavLink;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * The registry of {@link NavBlockLink}s (doc 60 §3.2): none built in — a door is opened, not linked — whatever an add-on
 * registers, the last that matches a block winning, as {@link NavOpenables}'. Registering an id twice gives back the
 * first. A world with none registered pays nothing for any of it.
 */
public final class NavBlockLinks {

    private static final Map<String, NavBlockLink> BY_ID = new ConcurrentHashMap<>();
    private static final List<Registered> ORDERED = new CopyOnWriteArrayList<>();
    /** The ids that threw, said in the log once each. */
    private static final Set<String> FAILED = ConcurrentHashMap.newKeySet();

    private NavBlockLinks() {}

    /**
     * Registers {@code link} under {@code id}, or gives back the one already there. Match only your own blocks, from
     * common setup's {@code enqueueWork}; one registered after a world loaded counts from its blocks' next change, or
     * their chunks' next load.
     *
     * @throws IllegalArgumentException for an id that is not {@code namespace:path}
     */
    public static synchronized NavBlockLink register(String id, NavBlockLink link) {
        NavBlockLink existing = BY_ID.get(id);
        if (existing != null) {
            return existing;
        }
        if (!NavIds.valid(id)) {
            throw new IllegalArgumentException("navigation block link '" + id + "': not a namespace:path id");
        }
        ORDERED.add(new Registered(id, link));
        BY_ID.put(id, link);
        return link;
    }

    /** Whether anything is registered: nothing to look at otherwise. */
    public static boolean any() {
        return !ORDERED.isEmpty();
    }

    /**
     * What makes links for blocks of {@code state}: the last registered that matches — null for none. One that throws,
     * a mistake or a class an optional dependency did not bring, is taken not to match, and said in the log once.
     */
    @Nullable
    public static NavBlockLink find(BlockState state) {
        for (int i = ORDERED.size() - 1; i >= 0; i--) {
            Registered entry = ORDERED.get(i);
            try {
                if (entry.link().matches(state)) {
                    return entry.link();
                }
            } catch (Exception | LinkageError e) {
                if (FAILED.add(entry.id())) {
                    EntityStudio.LOGGER.warn(
                            "[es] navigation block link '{}' could not say whether {} makes links;"
                                    + " taken as not, and said no more",
                            entry.id(),
                            state,
                            e);
                }
            }
        }
        return null;
    }

    /** The links the block of {@code state} at {@code pos} makes — none when nothing matches it, or what does throws. */
    static List<NavLink> linksAt(ServerLevel level, BlockPos pos, BlockState state) {
        NavBlockLink link = find(state);
        if (link == null) {
            return List.of();
        }
        List<NavLink> made = new ArrayList<>();
        try {
            link.links(level, pos, state, made::add);
        } catch (Exception | LinkageError e) {
            if (FAILED.add("links:" + link.getClass().getName())) {
                EntityStudio.LOGGER.warn(
                        "[es] navigation block link {} threw making the links of {}; it has none",
                        link.getClass().getName(),
                        state,
                        e);
            }
            return List.of();
        }
        return made;
    }

    record Registered(String id, NavBlockLink link) {}

    @Nullable
    public static NavBlockLink byId(String id) {
        return BY_ID.get(id);
    }
}
