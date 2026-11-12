package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.runtime.ability.target.TargetActorClasses;
import com.lowdragmc.entitystudio.runtime.movement.TemporaryMovers;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Prefabs the mod itself builds, addressed like any other</b> — a {@code ResourceLocation} that
 * resolves to a tree made in code rather than to a file in the project library.
 *
 * <p>A mount carries a name and each side resolves it against its own library ({@link ESMount}).
 * That is exactly right for content an author made and useless for a prefab the <i>engine</i> needs
 * — {@code TemporaryMovers}' mover-only tree, which has to exist on a fresh install, on a dedicated
 * server with no assets, and inside a GameTest world. Writing it into the project library on first
 * use would put a synthetic prefab in an author's file list and still leave a client that had never
 * run the code without it.
 *
 * <p>So instantiating asks here first ({@link PrefabInstance.Builder#instantiate}). A built-in
 * shadows a file of the same id, which is deliberate — an id in this registry is a name the engine
 * relies on, and a file that happened to take it would break the engine rather than override it.
 * It is not a library asset: nothing nests one or reads it as a template.
 *
 * <h2>⚠️ Registered eagerly on both dists, for the reason {@code LayeredMoves} documents</h2>
 *
 * <p>Registration by class-load cannot be relied on: which classes a side has touched depends on
 * what that side has happened to <i>do</i>, and a mount arrives before anything has done anything.
 * A client that had not loaded the class would fail to build the tree, retry, and end up with a
 * mount the server has and it does not — which presents as the two sides disagreeing about whether
 * a body is being driven, silently. {@link #bootstrap()} is called from common setup, and
 * {@code BuiltInPrefabsBootstrapTest} checks the list is complete.
 */
public final class BuiltInPrefabs {

    private static final Map<ResourceLocation, Supplier<ESObject>> BY_ID = new LinkedHashMap<>();

    private BuiltInPrefabs() {}

    /**
     * <b>Every built-in, so that both ends of a connection have the same set.</b> Idempotent.
     */
    public static synchronized void bootstrap() {
        // Named rather than scanned, like LayeredMoves.bootstrap: an annotation scan needs the mod
        // list, and a list somebody has to edit is a list that fails loudly when they forget.
        TemporaryMovers.register();
        // The world-UI example (doc 40). Both sides, like everything here: the server builds the
        // tree for the mount and a client that had never loaded the class would end up with a mount
        // the server has and it does not.
        HealthBarPrefab.register();
        // Unreal's native target actor classes (doc 41 §17.10.9): Wait Target Data spawns them on either side
        TargetActorClasses.register();
    }

    /**
     * Declares a built-in.
     *
     * <p>The supplier is called <b>once per instantiation</b> and must hand back a fresh tree — the
     * caller owns and mutates it. Registering twice under one id keeps the first, so a class
     * initialiser that runs twice cannot split one prefab in two.
     */
    public static synchronized void register(ResourceLocation id, Supplier<ESObject> build) {
        BY_ID.putIfAbsent(id, build);
    }

    /**
     * A fresh tree for this id, or null when nothing registered one. Its ids are derived from the id,
     * so both sides (and every instantiation) name its objects and components alike.
     */
    @Nullable
    public static synchronized ESObject instantiate(ResourceLocation id) {
        Supplier<ESObject> build = id == null ? null : BY_ID.get(id);
        ESObject tree = build == null ? null : build.get();
        return tree == null ? null : ImportedIds.assign(tree, "builtin|" + id);
    }

    public static synchronized boolean has(@Nullable ResourceLocation id) {
        return id != null && BY_ID.containsKey(id);
    }

    /** Every built-in, in registration order — what a class picker offers beside the library's prefabs. */
    public static synchronized List<ResourceLocation> ids() {
        return List.copyOf(BY_ID.keySet());
    }
}
