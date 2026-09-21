package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.animgraph.AnimBlueprintSource;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>Animation Blueprints the mod itself builds in Java, addressed like any other</b> — the same
 * move {@link BuiltInPrefabs} makes for prefabs: one lookup in front of the asset library.
 *
 * <p>Resolving a name against each side's own library is right for content an author saved and
 * useless for a blueprint code owns — one that has to exist on a fresh install, on a dedicated
 * server with no assets, and inside a GameTest world.
 *
 * <p><b>Registered ids shadow a file of the same name</b>, deliberately: an id in here is a name
 * something relies on, and a file that took it would break that rather than override it.
 *
 * <p>⚠️ <b>Registered eagerly on both dists</b> ({@link #bootstrap()}, from common setup).
 * Class-load registration cannot be relied on — a component resolves its blueprint before anything
 * has happened to touch the class, and a client that missed it renders bind pose while the server
 * thinks the character is animating. {@link BuiltInPrefabs} spells this out at length.
 */
public final class BuiltInBlueprints {

    private static final Map<ResourceLocation, AnimBlueprintSource> BY_ID = new LinkedHashMap<>();

    private BuiltInBlueprints() {
    }

    /**
     * <b>Every built-in this mod ships, so that both ends of a connection have the same set.</b>
     * Idempotent.
     *
     * <p>Named rather than scanned, like {@code BuiltInPrefabs.bootstrap}: an annotation scan needs
     * the mod list, and a list somebody has to edit is a list that fails loudly when they forget.
     *
     * <p><b>Empty today, and that is the honest state.</b> EntityStudio itself ships no Java
     * blueprint yet — the two places that build a graph in code (the montage editor's preview, and
     * a host handing a component a graph directly) name theirs explicitly through
     * {@code AnimationBlueprintComponent.setBlueprintSource} rather than by reference. This exists
     * for the case that <i>is</i> reference-addressed: a mod writing a character's blueprint in
     * Java and naming it from a prefab, which was the reason for the Java path in the first place.
     */
    public static synchronized void bootstrap() {
    }

    /**
     * Declares a built-in.
     *
     * <p>⚠️ The source is kept and asked for a graph <b>per rebuild</b>, not once — a host may ask
     * again with a different root motion mode, or with debug info, and those are different graphs.
     * Registering twice under one id keeps the first, so a class initialiser that runs twice cannot
     * leave two different blueprints under one name.
     */
    public static synchronized void register(ResourceLocation id, AnimBlueprintSource source) {
        BY_ID.putIfAbsent(id, source);
    }

    /**
     * The source registered under this reference, or {@code null} — in which case the caller falls
     * through to the asset library.
     *
     * <p>⚠️ Parsed as a {@link ResourceLocation} rather than matched as a string, which is what
     * keeps an asset reference from ever colliding with one of these: an asset is addressed by
     * {@code file(./ldlib2/assets/…)}, whose brackets are not legal in a resource location, so it
     * cannot parse and cannot be found here.
     */
    @Nullable
    public static synchronized AnimBlueprintSource get(@Nullable String ref) {
        if (ref == null || ref.isEmpty()) {
            return null;
        }
        ResourceLocation id = ResourceLocation.tryParse(ref);
        return id == null ? null : BY_ID.get(id);
    }

    /**
     * Every registered id, in registration order — what the editor offers beside the file library.
     *
     * <p>⚠️ <b>Beside it, never inside it.</b> A built-in has no file and no asset value, so listing
     * it as a library entry would mean inventing one — a synthetic blueprint in an author's file
     * list, which is the thing {@link BuiltInPrefabs} says at length this kind of registry exists to
     * avoid. The picker therefore offers these as a second source of choices, not as assets.
     */
    public static synchronized List<ResourceLocation> ids() {
        return List.copyOf(BY_ID.keySet());
    }
}
