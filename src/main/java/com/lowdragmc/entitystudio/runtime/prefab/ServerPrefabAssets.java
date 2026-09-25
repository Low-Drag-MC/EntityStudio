package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;


/**
 * What the server side may know about assets: <b>the tree, and nothing that only exists to be
 * looked at</b>.
 *
 * <p>Doc 17 §3' settles the principle — "the tree is entity data, present on both sides; only the
 * assets are client-only" — and this is where the line is actually drawn. A prefab template is
 * structure: it says an object carries a renderer, which joint it hangs off, which prefab is nested
 * inside it. The server needs all of that to hold a tree whose components can be addressed by the
 * same path on both sides. It does not need the geometry, the textures, the compiled pose graph or a
 * blend space, because it draws nothing and evaluates no animation graph (doc 16 §4.1).
 *
 * <p>This is the same split Unreal cooks: a dedicated server package keeps the objects and strips
 * their audio-visual payload ({@code FStripDataFlags::AudioVisual}), rather than removing the
 * objects. The one thing Unreal deliberately does <i>not</i> strip is the root motion of an
 * animation, because the server stays authoritative over movement — that is the next thing to add
 * here, and it is why {@link #clip} is called out below rather than lumped in with the rest.
 *
 * <p><b>Prefab files have to be present.</b> Nothing here reads the editor's library — {@code
 * runtime} may not — so an id resolves through {@link PrefabLoader}, the same mapping the client
 * and the editor use. On an integrated server that is the same file the editor wrote. A dedicated
 * server needs those files shipped to it, which is a distribution question this class cannot
 * answer; an unresolved id degrades to an entity with no tree, which is the same thing a client
 * without the asset already does.
 */
public final class ServerPrefabAssets implements PrefabAssets.Resolver {

    /** Parsed trees, this side's own — see {@link PrefabLoader.Cache}. */
    private final PrefabLoader.Cache prefabs = new PrefabLoader.Cache();
    /**
     * A script's asset is its graph, so the decode is identity — see
     * {@link com.lowdragmc.entitystudio.runtime.script.ScriptFile}.
     */
    private final com.lowdragmc.entitystudio.runtime.asset.AssetFile.Cache<CompoundTag> scripts =
            new com.lowdragmc.entitystudio.runtime.asset.AssetFile.Cache<>(
                    com.lowdragmc.entitystudio.runtime.script.ScriptFile.TYPE, graph -> graph);
    /**
     * The two animation assets a server does read (doc 24 §4.6): a montage, because the server
     * advances montages itself — their notify windows are where gameplay is decided — and a clip,
     * because a montage's root motion is one curve out of one clip and the server is authoritative
     * over movement. The type ids are the editor resources' names, which is what the file says.
     */
    private final com.lowdragmc.entitystudio.runtime.asset.AssetFile.Cache<com.lowdragmc.entitystudio.core.montage.Montage> montages =
            new com.lowdragmc.entitystudio.runtime.asset.AssetFile.Cache<>("es_montage",
                    com.lowdragmc.entitystudio.runtime.asset.MontageCodec::read);
    private final com.lowdragmc.entitystudio.runtime.asset.AssetFile.Cache<Clip> clips =
            new com.lowdragmc.entitystudio.runtime.asset.AssetFile.Cache<>("es_animation",
                    com.lowdragmc.entitystudio.runtime.asset.ClipCodec::read);
    /**
     * And a skeleton, for the one server-side pose there is: a montage laid over the bind pose
     * while it plays ({@link ServerPoseEvaluation#WHILE_MONTAGE_PLAYING}), so that an object bound
     * to a joint has a real matrix for a hit test. Joints and bind pose only — no mesh.
     */
    private final com.lowdragmc.entitystudio.runtime.asset.AssetFile.Cache<Skeleton> skeletons =
            new com.lowdragmc.entitystudio.runtime.asset.AssetFile.Cache<>("es_skeleton",
                    com.lowdragmc.entitystudio.runtime.asset.SkeletonCodec::read);
    /**
     * And a gameplay effect, which is the most server-side asset there is: every attribute it moves
     * is the authority's number, and a client that applied one would be overwritten by the next
     * update. ⚠️ Decoded with the reference, because an effect's id <b>is</b> its file name.
     */
    private final com.lowdragmc.entitystudio.runtime.asset.AssetFile.Cache<
            com.lowdragmc.entitystudio.core.effects.EffectDef> effects =
            new com.lowdragmc.entitystudio.runtime.asset.AssetFile.Cache<>(
                    com.lowdragmc.entitystudio.runtime.asset.EffectCodec.TYPE,
                    com.lowdragmc.entitystudio.runtime.asset.EffectCodec::read);
    /** And an ability, for the same reason: the server decides whether one may run. */
    private final com.lowdragmc.entitystudio.runtime.asset.AssetFile.Cache<
            com.lowdragmc.entitystudio.core.ability.AbilityDef> abilities =
            new com.lowdragmc.entitystudio.runtime.asset.AssetFile.Cache<>(
                    com.lowdragmc.entitystudio.runtime.asset.AbilityCodec.TYPE,
                    com.lowdragmc.entitystudio.runtime.asset.AbilityCodec::read);
    /** And an authored attribute set, which is what a body's numbers may be declared by. */
    private final com.lowdragmc.entitystudio.runtime.asset.AssetFile.Cache<
            com.lowdragmc.entitystudio.core.attributes.AttributeSetDef> attributeSets =
            new com.lowdragmc.entitystudio.runtime.asset.AssetFile.Cache<>(
                    com.lowdragmc.entitystudio.runtime.asset.AttributeSetCodec.TYPE,
                    com.lowdragmc.entitystudio.runtime.asset.AttributeSetCodec::read);
    /** And a targeting preset — what an ability's lock-on and area pick are made of. */
    private final com.lowdragmc.entitystudio.runtime.asset.AssetFile.Cache<
            com.lowdragmc.entitystudio.runtime.targeting.TargetingPreset> targetingPresets =
            new com.lowdragmc.entitystudio.runtime.asset.AssetFile.Cache<>(
                    com.lowdragmc.entitystudio.runtime.targeting.TargetingPresetCodec.TYPE,
                    com.lowdragmc.entitystudio.runtime.targeting.TargetingPresetCodec::read);
    /**
     * An authored damage formula. Identity, like a script: the asset <b>is</b> the graph, and
     * whoever runs it builds its own runner from the tag (see {@code CalculationExecution}).
     *
     * <p>⚠️ A server-side asset, unlike every other graph here, and that is the point of executions:
     * a damage number is decided by the authority and sent, never worked out twice.
     */
    private final com.lowdragmc.entitystudio.runtime.asset.AssetFile.Cache<CompoundTag> calculations =
            new com.lowdragmc.entitystudio.runtime.asset.AssetFile.Cache<>("es_calculation", graph -> graph);

    /**
     * The template tree of a prefab.
     *
     * <p>Parsed once and re-read only when the file's timestamp moves, for the same reason the
     * editor's resolver caches: spawning an entity must not mean reading and deserializing a file,
     * and a crowd of a thousand must not mean reading it a thousand times.
     */
    @Nullable
    @Override
    public ESObject prefabTemplate(ResourceLocation ref) {
        return prefabs.template(ref);
    }

    /**
     * A script, read from the file its reference names — the one kind of asset besides a prefab
     * a server needs, because a {@code ScriptComponent} runs on it (doc 24 §5.3). Anything not
     * written as a file answers null, as every other kind below does.
     */
    @Nullable
    @Override
    public CompoundTag script(String ref) {
        return scripts.get(ref);
    }

    // ---- "Drops every parsed asset": NOT HERE ANY MORE
    //
    // ⚠️⚠️⚠️ It had zero callers, and it dropped SEVEN of the eleven caches on this class — the four
    // the ability system added (effects, abilities, attribute sets, calculations) were never added
    // to it, and nothing said so. A method like that is worse than no method: the first caller gets
    // a library four caches stale and no way to tell.
    //
    // It is deleted rather than completed because the job it names is already done. Its comment said
    // "for a server shutting down, so one world does not feed the next" — but every cache here keys
    // on a file and re-reads it when its timestamp moves (PrefabLoader.Cache, AssetFile.Cache), so an
    // asset edited between worlds, or saved by the editor mid-session, is picked up without anybody
    // dropping anything. That is also why ESLevelRuntime.reloadPrefabs only drops the TREES.

    /** A montage, read from its file: the server plays them (doc 24 §4.5). */
    @Nullable
    @Override
    public com.lowdragmc.entitystudio.core.montage.Montage montage(String ref) {
        return montages.get(ref);
    }

    /** A gameplay effect, read from its file — see the field for why this is a server-side asset. */
    @Nullable
    @Override
    public com.lowdragmc.entitystudio.core.effects.EffectDef effect(String ref) {
        return effects.get(ref);
    }

    /** A gameplay ability, read from its file. */
    @Nullable
    @Override
    public com.lowdragmc.entitystudio.core.ability.AbilityDef ability(String ref) {
        return abilities.get(ref);
    }

    /** An authored attribute set, read from its file. */
    @Nullable
    @Override
    public com.lowdragmc.entitystudio.core.attributes.AttributeSetDef attributeSet(String ref) {
        return attributeSets.get(ref);
    }

    /** A targeting preset, read from its file. */
    @Nullable
    @Override
    public com.lowdragmc.entitystudio.runtime.targeting.TargetingPreset targetingPreset(String ref) {
        return targetingPresets.get(ref);
    }

    /** An authored damage formula's graph, read from its file. */
    @Nullable
    @Override
    public CompoundTag calculation(String ref) {
        return calculations.get(ref);
    }

    // ---- everything below is client-only, on purpose ----

    /**
     * Geometry. Never on the server: it exists to be drawn, and nothing here draws.
     *
     * <p>A hit query against an animated body will want bone positions, not vertices — that is
     * {@code SkinnedMeshRendererComponent.boneMatrices()}, which is structure and already works
     * wherever the tree does.
     */
    @Nullable
    @Override
    public Mesh mesh(String ref) {
        return null;
    }

    @Nullable
    @Override
    public MaterialData material(String ref) {
        return null;
    }

    /**
     * A clip, read from its file.
     *
     * <p>The one of these that stopped being null: a montage's root motion is one curve out of
     * one clip and the server is authoritative over movement (doc 16 §4.2), and a montage's
     * notifies live on its clips as well as on its own track. A clip the server never plays
     * through a graph costs it a file read and nothing more.
     */
    @Nullable
    @Override
    public Clip clip(String ref) {
        return clips.get(ref);
    }

    /** A skeleton, read from its file: what the server poses a montage on (doc 24 §4.6). */
    @Nullable
    @Override
    public Skeleton skeleton(String ref) {
        return skeletons.get(ref);
    }

    @Nullable
    @Override
    public BlendSpace blendSpace(String ref) {
        return null;
    }

    /** The compiled pose graph. The server does not run one — doc 16 §4.1, and that rule stands. */
    @Nullable
    @Override
    public CompoundTag blueprintIr(String ref) {
        return null;
    }

    /**
     * ⚠️⚠️ <b>The server DOES read this one</b>, unlike the pose graph above, and the line between
     * them is the same one doc 24 §4.6 draws for montages: a pose is a picture and the server does
     * not draw, but an authored layered move <b>moves the body</b>, and movement is the server's.
     * A move that only the client compiled would be a move the next correction removes.
     *
     * <p>It reads the asset's {@code ir} segment and never its node models — which is what makes
     * this possible at all on a dedicated server, where the editor and the graph toolkit are not
     * there to be loaded. See {@code MoveGraphCache}.
     */
    @Nullable
    @Override
    public com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph moveGraph(String ref) {
        return moveGraphs.get(ref, moveGraphAssets.get(ref));
    }

    private final com.lowdragmc.entitystudio.runtime.asset.AssetFile.Cache<CompoundTag> moveGraphAssets =
            new com.lowdragmc.entitystudio.runtime.asset.AssetFile.Cache<>("move_graph", tag -> tag);
    private final com.lowdragmc.entitystudio.runtime.asset.MoveGraphCache moveGraphs =
            new com.lowdragmc.entitystudio.runtime.asset.MoveGraphCache();

    @Nullable
    @Override
    public CompoundTag blueprintEventGraph(String ref) {
        return null;
    }

    /**
     * ⚠️⚠️⚠️ <b>The server reads this one too, and it is the only side that has to.</b> Everything
     * else about a blueprint is a picture — the server draws nothing, so it reads neither the pose
     * graph nor the Event Graph above. This segment is not a picture: it is the list of variables
     * the author ticked <b>Replicate</b> on, and deciding what goes on the wire is the server's job
     * by definition. Left unimplemented it answered null for every blueprint, and the ticks worked
     * only in a single-player editor — which nothing in a single-player editor could ever show.
     *
     * <p>⚠️ It reads the asset file's {@code exposed} list and never its node models, the same thing
     * that makes {@code moveGraph} above possible here: no editor classes, no graph toolkit.
     */
    @Nullable
    @Override
    public net.minecraft.nbt.ListTag blueprintExposedVariables(String ref) {
        return blueprintExposed.get(ref);
    }

    private final com.lowdragmc.entitystudio.runtime.asset.AssetFile.Cache<net.minecraft.nbt.ListTag>
            blueprintExposed = new com.lowdragmc.entitystudio.runtime.asset.AssetFile.Cache<>(
                    com.lowdragmc.entitystudio.runtime.animation.ExposedVariables.ASSET_TYPE,
                    tag -> tag.get(com.lowdragmc.entitystudio.runtime.animation.ExposedVariables
                            .SEGMENT) instanceof net.minecraft.nbt.ListTag list ? list : null);
}
