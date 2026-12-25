package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.runtime.ability.target.TargetActorClasses;
import com.lowdragmc.entitystudio.runtime.combat.BodyPresets;
import com.lowdragmc.entitystudio.runtime.combat.DamageNumberPresets;
import com.lowdragmc.entitystudio.runtime.combat.LockOnPresets;
import com.lowdragmc.entitystudio.runtime.movement.TemporaryMovers;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Prefabs built in Java, addressed like any other: a {@code ResourceLocation} that resolves to a tree made in code
 * rather than a file in the project library. This class registers the ones the mod itself needs ({@link #bootstrap()});
 * another mod registers its own.
 *
 * <p>A mount carries a name and each side resolves it against its own library ({@link ESMount}). Right for authored
 * content, useless for a prefab the engine needs ({@code TemporaryMovers}' mover-only tree), which has to exist on a
 * fresh install, on a dedicated server with no assets and in a GameTest world. Writing it into the library on first use
 * would put a synthetic prefab in an author's file list and still leave a client that never ran the code without it.
 *
 * <p>So instantiating asks here first ({@link PrefabInstance.Builder#instantiate}). A built-in shadows a file of the
 * same id, deliberately: the id is a name the engine relies on, and a file that took it would break the engine rather
 * than override it. It is not a library asset: nothing nests one or reads it as a template.
 *
 * <p>Registered eagerly on both dists from common setup ({@link #bootstrap()}), as {@code LayeredMoves} is: which
 * classes a side has loaded depends on what it happened to do, and a mount arrives before anything has. A client that
 * had not loaded the class would end up without a mount the server has, and the two sides would silently disagree
 * about whether a body is being driven.
 */
public final class Prefabs {

    private static final Map<ResourceLocation, Supplier<ESObject>> BY_ID = new LinkedHashMap<>();

    private Prefabs() {}

    /** Every built-in, so that both ends of a connection have the same set. Idempotent. */
    public static synchronized void bootstrap() {
        // named rather than scanned, like LayeredMoves.bootstrap: an annotation scan needs the mod list
        TemporaryMovers.register();
        // the world-UI example (doc 40)
        HealthBarPrefab.register();
        BarPrefabs.register();
        // the target lock on its own, and the search and marker it uses by default (doc 87 §17)
        LockOnPresets.register();
        // damage numbers on their own (doc 87 §22)
        DamageNumberPresets.register();
        // mobs that stand up to crowd control, the bosses' among them (doc 87 §36)
        BodyPresets.register();
        // Unreal's native target actor classes (doc 41 §17.10.9): Wait Target Data spawns them on either side
        TargetActorClasses.register();
        // the built-in player (doc 71 §11): its model comes from PlayerModelAssets, a source common setup registers
        PlayerPrefab.register();
    }

    /**
     * Declares a built-in. The supplier is called once per instantiation and must hand back a fresh tree, which the
     * caller owns and mutates. Registering twice under one id keeps the first, so a class initialiser that runs twice
     * cannot split one prefab in two.
     */
    public static synchronized void register(ResourceLocation id, Supplier<ESObject> build) {
        BY_ID.putIfAbsent(id, build);
    }

    public static synchronized void unregister(ResourceLocation id) {
        BY_ID.remove(id);
    }

    /**
     * A fresh tree for this id, or null when nothing registered one. Its ids are derived from the id,
     * so both sides (and every instantiation) name its objects and components alike.
     *
     * <p>Built under {@link InspectorRefresh#whileLoading()}, as a prefab read from a file is: the builder calls the
     * setters an Inspector row does. Without it, an Inspector row that builds the pre-mounted player to list its
     * objects asked the editor to rebuild the Inspector, which built the row again, until the stack ran out.
     */
    @Nullable
    public static synchronized ESObject instantiate(ResourceLocation id) {
        Supplier<ESObject> build = id == null ? null : BY_ID.get(id);
        if (build == null) {
            return null;
        }
        ESObject tree;
        try (var ignored = InspectorRefresh.whileLoading()) {
            tree = build.get();
        }
        return tree == null ? null : ImportedIds.assign(tree, "builtin|" + id);
    }

    /** The prefab under {@code id} as the server has it, a built-in or its library's; null for neither. To be read. */
    @Nullable
    public static ESObject onServer(ResourceLocation id) {
        return has(id) ? instantiate(id) : ESAssets.server().get(ESAssetKinds.PREFAB, id.toString());
    }

    public static synchronized boolean has(@Nullable ResourceLocation id) {
        return id != null && BY_ID.containsKey(id);
    }

    /** Every built-in, in registration order — what a class picker offers beside the library's prefabs. */
    public static synchronized List<ResourceLocation> ids() {
        return List.copyOf(BY_ID.keySet());
    }
}
