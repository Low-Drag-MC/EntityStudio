package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.ChainPresets;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsAssetSolverType;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsChain;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.physics.gen.ChainGenerator;
import com.lowdragmc.entitystudio.core.physics.gen.GeneratorSettings;
import com.lowdragmc.entitystudio.core.physics.gen.PhysicsAssetGenerator;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportIssue;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportSettings;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.PhysicsAssetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * <b>Physics assets ready to simulate</b> (doc 56 §17.13.5) — what the physics asset editor's Simulate is for, without
 * building one by hand first. Each opens on its model with a walk as its preview animation (the editor's own record).
 *
 * <p>Her single mesh weights 276 joints, more than one draw carries: it imports as two meshes ({@code BoneChunks}).
 *
 * <ul>
 *   <li><b>{@code <name>Yunling}</b> — a character whose every loose part is rigged on a {@code PHY_} bone: skirt panels
 *       and folds, wide sleeves and their ribbons, a long braid with its wisps, bangs and side locks, hair ribbons,
 *       earrings, charms, pendants, tassels and belt chains. Every {@code PHY_} part simulates, in a chain of what it is
 *       ({@link Kind}) loading that kind's preset, and meets her body; her body is Default — following the animation as an animation
 *       blueprint's Rigid Body node has it (the asset's solver type RBAN, what Simulate shows), a ragdoll when the game
 *       turns her to physics (switch the solver type to World to see it). She has no clips of her own: her body is the
 *       snow sword's rig bone for bone (both files put {@code Root} at {@value #ROOT_HEIGHT}), so imported at its scale
 *       every one of its clips plays on her — the walk, held on the spot, is her preview, and any other can be picked.</li>
 *   <li><b>{@code <name>Ragdoll}</b> — mc_man generated as it comes: every body simulates, to fall, poke and grab.</li>
 * </ul>
 */
public final class PhysicsAssetExample {

    public static final String SOURCE_FILE = "yunling.glb";
    public static final String SOURCE_NAME = "yunling";
    private static final String RAGDOLL_FILE = "mc_man.glb";
    /** Every part that is to move by itself is on a bone named so */
    private static final String LOOSE = "PHY_";
    /** Where both her file and the snow sword's put the {@code Root} joint, authored units: what tells their scales apart */
    private static final float ROOT_HEIGHT = 0.970f;

    /**
     * What a loose part is, by its bone's name: the chain it is in and the preset that chain loads — the tuning this example
     * found (§17.13.5), now the presets every project has. The first that matches decides.
     */
    enum Kind {
        /** Hair, sleeve and skirt ribbons and the bows: long, flat and loose — they trail */
        RIBBON("Ribbons", "ribbon", "Ribbon", "Bow"),
        /** Charms, earrings, pendants, tassels, belt chains: they hang and swing, held by nothing */
        DANGLE("Charms", "pendant", "Charm", "Earring", "Pendant", "Tassel", "Chain"),
        /** The braid, its wisps, the bangs and side locks: hair keeps its shape, loosely */
        HAIR("Hair", "long_hair", "Braid", "Fringe", "SideLock"),
        /** Short sleeve flaps at the shoulder */
        FLAP("Sleeve Flaps", "sleeve_flap", "UpperSleeve"),
        /** The wide sleeves: cloth hanging off the forearm */
        SLEEVE("Sleeves", "sleeve", "Sleeve"),
        /** The skirt's panels and folds: cloth, held at the waist and free at the hem */
        CLOTH("Skirt", "skirt", "");

        final String chainName;
        final ChainPresets.Preset preset;
        private final String[] words;

        Kind(String chainName, String preset, String... words) {
            this.chainName = chainName;
            this.preset = Objects.requireNonNull(ChainPresets.byId(preset), preset);
            this.words = words;
        }

        static Kind of(String bone) {
            for (Kind kind : values()) {
                for (String word : kind.words) {
                    if (bone.contains(word)) {
                        return kind;
                    }
                }
            }
            return CLOTH;
        }
    }

    private PhysicsAssetExample() {
    }

    /**
     * What was written: each asset's reference, the animation yunling plays, and the character she walks about as ("" for
     * both with the snow sword missing).
     */
    public record Installed(String yunling, String ragdoll, String walk, String ragdollSkipped, String character) {
    }

    /** Where her character goes: the prefab's name and the library folder of what it is made of. */
    public static final String CHARACTER_FOLDER = "physics_yunling";

    public static Installed install(String name) {
        String[] walk = new String[1];
        String[] character = new String[1];
        String yunling = installYunling(name + "Yunling", walk, character);
        // the ragdoll is the smaller half: without mc_man she is still worth opening
        try {
            return new Installed(yunling, installRagdoll(name + "Ragdoll"), walk[0], "", character[0]);
        } catch (IllegalStateException skipped) {
            return new Installed(yunling, "", walk[0], skipped.getMessage(), character[0]);
        }
    }

    // ---- yunling ----

    private static String installYunling(String name, String[] walk, String[] character) {
        SnowSwordExample.Registered snow = snowSword();
        // her file faces −Z as the snow sword's does; at the snow sword's scale its clips' bone lengths are hers
        ImportSettings settings = snow == null ? ImportSettings.DEFAULT.facingAuthoredForward()
                : new ImportSettings(scaleOf(skeletonOf(snow.model())), false, true, true, 0f);
        Registered registered = register(SOURCE_FILE, SOURCE_NAME, settings);
        // ⚠️ the library answers from before an import for half a second: what was just parsed is not listed yet
        AssetLookup.invalidate();
        PhysicsAsset asset = yunling(skeletonOf(registered.model()), meshesOf(registered.model()));
        walk[0] = snow == null ? "" : heldWalk(snow, name + "Walk");
        String assetRef = write(name, asset, registered.ref(), walk[0]);
        // and her walking about (doc 56 §18): the snow sword's character on her body, her asset simulated by its
        // blueprint's Rigid Body node
        character[0] = snow == null ? "" : SnowSwordExample.install(SnowSwordExample.SOURCE, name,
                CHARACTER_FOLDER + "/" + name.toLowerCase(java.util.Locale.ROOT), CHARACTER_FOLDER,
                new SnowSwordExample.OtherModel(registered.model(), assetRef,
                        root -> YunlingKeys.addTo(root, name, CHARACTER_FOLDER))).prefabRef().toString();
        return assetRef;
    }

    @Nullable
    private static SnowSwordExample.Registered snowSword() {
        try {
            SnowSwordExample.Registered snow = SnowSwordExample.source(SnowSwordExample.SOURCE);
            AssetLookup.invalidate();
            return snow;
        } catch (IllegalStateException notThere) {
            return null;
        }
    }

    /** The scale a file of this rig was imported at, read off where its {@code Root} came to be. */
    private static float scaleOf(Skeleton rig) {
        int root = rig.indexOf("Root");
        if (root < 0) {
            return 1;
        }
        LocalPose bind = new LocalPose(rig.jointCount());
        rig.copyBindPoseTo(bind);
        return bind.ty(root) / ROOT_HEIGHT;
    }

    /**
     * The snow sword's walk as a copy that holds its root at its first frame — {@link Clip#forceRootLock}, as the snow
     * sword's own state machine plays it. Played as imported, the body walks off and snaps back every loop, and every
     * body following it is dragged back across a block in one tick, flinging what hangs off it.
     */
    private static String heldWalk(SnowSwordExample.Registered snow, String assetName) {
        String ref = new SourceClips(snow.model().uuid()).require(SnowSwordMoves.clip("walk_f"), "walk forward");
        Clip clip = AssetLookup.findByRef(ClipResource.INSTANCE, ref);
        if (clip == null || clip.forceRootLock()) {
            return ref;
        }
        return CharacterExample.copiedFrom(ref, CharacterExample.writeAsset(ClipResource.INSTANCE, assetName,
                clip.withForceRootLock(true)));
    }

    /** A library entry for a source: its reference and the model */
    private record Registered(String ref, SourceModel model) {
    }

    /** The library's entry for {@code file} with {@code settings}, found by file name — or made — and corrected to them. */
    private static Registered register(String file, String displayName, ImportSettings settings) {
        for (var entry : AssetLookup.listRefs(SourceModelResource.INSTANCE)) {
            SourceModel found = AssetLookup.findByRef(SourceModelResource.INSTANCE, entry.getKey());
            if (found == null || !found.fileName().equalsIgnoreCase(file)) {
                continue;
            }
            if (found.settings().equals(settings)) {
                parse(found);
                return new Registered(entry.getKey(), found);
            }
            // the uuid carried across: it keys the cache, and a new one would orphan what was made from it
            SourceModel corrected = new SourceModel(found.fileName(), found.uuid(), settings);
            parse(corrected);
            return new Registered(CharacterExample.writeAsset(SourceModelResource.INSTANCE, entry.getValue(), corrected),
                    corrected);
        }
        if (!new File(SourceCache.sourcesDir(), file).isFile()) {
            throw new IllegalStateException("no " + file + " in " + SourceCache.sourcesDir()
                    + " — put it there (or import it in the Resources panel) and try again");
        }
        SourceModel model = new SourceModel(file, SourceModel.create(file).uuid(), settings);
        parse(model);
        return new Registered(CharacterExample.writeAsset(SourceModelResource.INSTANCE, displayName, model), model);
    }

    /** Parsed into its cache, or what stopped it said — not an empty rig found later. */
    private static void parse(SourceModel model) {
        List<ImportIssue> issues = SourceCache.ensureParsed(model);
        List<ImportIssue> errors = issues.stream().filter(issue -> issue.severity() == ImportIssue.Severity.ERROR).toList();
        if (!errors.isEmpty()) {
            throw new IllegalStateException("could not import " + model.fileName() + ": " + errors);
        }
    }

    /**
     * The body generated as it comes, Default; every loose part in the chain of its kind, which loads the kind's preset — one
     * chain a kind, starting at every bone where a part of it begins, what hangs off a part of another kind left out to that
     * kind's chain. The chains make the rest as for anyone: a body on every bone however small, the bodies they hang off
     * fitted again without them, the group chains share and no collision where they touch the body as modelled.
     */
    static PhysicsAsset yunling(Skeleton skeleton, List<Mesh> meshes) {
        PhysicsAsset asset = PhysicsAssetGenerator.generate(skeleton, meshes, new GeneratorSettings());
        // her body Default: following the animation in a Rigid Body node (RBAN, what Simulate shows), a ragdoll when the game
        // turns her to physics (World) — UE's way of having both in one asset
        asset.solverType = PhysicsAssetSolverType.RBAN;
        for (PhysicsBody body : asset.bodies) {
            body.physicsType = PhysicsType.DEFAULT;
        }
        Map<Kind, PhysicsChain> chains = new EnumMap<>(Kind.class);
        for (int j = 0; j < skeleton.jointCount(); j++) {
            String bone = skeleton.joint(j).name();
            int parent = skeleton.joint(j).parent();
            String above = parent < 0 ? "" : skeleton.joint(parent).name();
            if (!bone.startsWith(LOOSE) || above.startsWith(LOOSE) && Kind.of(above) == Kind.of(bone)) {
                continue;
            }
            chains.computeIfAbsent(Kind.of(bone), kind -> chain(asset, kind)).roots.add(bone);
            if (above.startsWith(LOOSE)) {
                chains.computeIfAbsent(Kind.of(above), kind -> chain(asset, kind)).excluded.add(bone);
            }
        }
        ChainGenerator.makeAll(asset, new ChainGenerator.Fits(skeleton, meshes));
        return asset;
    }

    private static PhysicsChain chain(PhysicsAsset asset, Kind kind) {
        PhysicsChain chain = new PhysicsChain().setSettings(kind.preset.settings().get());
        chain.id = ChainGenerator.newId(asset);
        chain.name = kind.chainName;
        chain.preset = kind.preset.name();
        asset.chains.add(chain);
        return chain;
    }

    // ---- the ragdoll ----

    private static String installRagdoll(String name) {
        Registered mcMan = mcMan();
        SourceModel source = mcMan.model();
        PhysicsAsset asset = PhysicsAssetGenerator.generate(skeletonOf(source), meshesOf(source), new GeneratorSettings());
        String walk = new CharacterExample.Clips(List.of(source.uuid()), ClipSet.MC_MAN)
                .or(ClipSet.MC_MAN.walk(), ClipSet.MC_MAN.idle());
        return write(name, asset, mcMan.ref(), walk);
    }

    /**
     * mc_man's library entry however it was imported, or — a library that has only the file, as a copied project folder
     * has — imported now from the sources folder as the examples import it: it already faces Minecraft's forward.
     */
    private static Registered mcMan() {
        for (var entry : AssetLookup.listRefs(SourceModelResource.INSTANCE)) {
            SourceModel found = AssetLookup.findByRef(SourceModelResource.INSTANCE, entry.getKey());
            if (found != null && found.fileName().equalsIgnoreCase(RAGDOLL_FILE)) {
                parse(found);
                return new Registered(entry.getKey(), found);
            }
        }
        Registered imported = register(RAGDOLL_FILE, "mc_man", ImportSettings.DEFAULT.facingAuthoredForward());
        AssetLookup.invalidate();
        return imported;
    }

    // ---- shared ----

    /** The asset into the library, opening on its model and playing {@code animation} (the editor's record of both). */
    private static String write(String name, PhysicsAsset asset, String sourceRef, String animation) {
        IResourceProvider<PhysicsAsset> provider = ResourceFolders.library(PhysicsAssetResource.INSTANCE);
        if (provider == null) {
            throw new IllegalStateException("no library folder for physics assets");
        }
        IResourcePath path = provider.createSubPath(name);
        if (!provider.addResource(path, asset)) {
            throw new IllegalStateException("could not write " + name + " into " + provider.getName());
        }
        EditorMeta.setPreview(path, PreviewSubject.source(sourceRef), null);
        EditorMeta.setPreviewAnimation(path, animation);
        return path.getPathWithType();
    }

    /** The rig a source was imported into — the one its cache holds. */
    private static Skeleton skeletonOf(SourceModel source) {
        String marker = "/" + source.uuid() + "/";
        for (var entry : AssetLookup.listRefs(SkeletonResource.INSTANCE)) {
            if (entry.getKey().contains(marker)) {
                Skeleton skeleton = AssetLookup.findByRef(SkeletonResource.INSTANCE, entry.getKey());
                if (skeleton != null) {
                    return skeleton;
                }
            }
        }
        throw new IllegalStateException("no rig imported from " + source.fileName() + " — import it in the Resources panel");
    }

    /** Every mesh a source was imported into — what generating fits shapes to. */
    private static List<Mesh> meshesOf(SourceModel source) {
        String marker = "/" + source.uuid() + "/";
        List<Mesh> meshes = new ArrayList<>();
        for (var entry : AssetLookup.listRefs(MeshResource.INSTANCE)) {
            if (entry.getKey().contains(marker)) {
                Mesh mesh = AssetLookup.findByRef(MeshResource.INSTANCE, entry.getKey());
                if (mesh != null) {
                    meshes.add(mesh);
                }
            }
        }
        return meshes;
    }
}
