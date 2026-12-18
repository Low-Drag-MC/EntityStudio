package com.lowdragmc.entitystudio.gui.editor.preview;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.player.PlayerSkinComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ItemRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabGroup;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import com.lowdragmc.entitystudio.runtime.simulation.PreMounts;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * A {@link PreviewSubject} as a tree in a viewport: the one way every animation editor builds what it previews on
 * (design doc 26 §A.3.5).
 *
 * <p>Whatever the subject, the result has the same shape: a root the viewport owns, a model under it with bones and
 * renderers, and one pose source — the import's single-clip component on a Source Model, the character's own blueprint
 * component on a Prefab. The editor then {@linkplain #takeOver takes that component's place} with the one it wants to
 * drive the rig — a live clip, a montage slot graph, the blueprint under edit — and takes its bones with it, so the
 * driver never has to work out by name what the import already wrote down.
 *
 * <p>A Prefab subject is stripped to its rig: renderers and pose sources stay, everything else goes — scripts,
 * movement, input, cameras. A preview is a body to look at, not a character to run; Unreal's preview actor likewise
 * carries the mesh component and nothing of the pawn.
 *
 * <p>A Prefab with Pre-mounts is put up with them, one tree a mount ({@link #buildWorn}): the shape above is the tree
 * the asset plays on, and the viewport runs and draws the others beside it.
 */
public final class PreviewRig {

    /** Prefab templates, parsed once per version of the file — invalidated by timestamp. */
    private static final PrefabLoader.Cache PREFABS = new PrefabLoader.Cache();

    /** Prefabs built in code (the built-in player), built once: they never change while the game runs. */
    private static final Map<ResourceLocation, ESObject> BUILT_IN = new ConcurrentHashMap<>();

    private PreviewRig() {}

    /** A prefab's template, from its file or built in code; shared, so read and never changed. */
    @Nullable
    private static ESObject template(@Nullable ResourceLocation id) {
        if (id == null) {
            return null;
        }
        if (Prefabs.has(id)) {
            return BUILT_IN.computeIfAbsent(id, Prefabs::instantiate);
        }
        return PREFABS.template(id);
    }

    /**
     * What a subject built into.
     *
     * @param tree        the viewport's own tree — destroy it when the viewport is done; a prefab worn with its
     *                    Pre-mounts brings the others in its {@link PrefabInstance#group()}, which go with it
     * @param root        the tree's root, for camera framing and the scene mirror
     * @param modelRoot   the subject's own root under it; the root itself for a tree of a worn prefab
     * @param poseSource  the component the subject came with, if any — what {@link #takeOver} replaces
     * @param skeletonRef the rig the preview poses: the override when one was given, else the subject's own
     * @param subjectSkeletonRef the subject's own rig, {@code ""} for none
     */
    public record Built(
            PrefabInstance tree,
            ESObject root,
            ESObject modelRoot,
            @Nullable PoseSourceComponent poseSource,
            String skeletonRef,
            String subjectSkeletonRef) {

        /** The object the pose source sits on — where the driver goes. */
        public ESObject driverHost() {
            return poseSource != null && poseSource.owner() != null ? poseSource.owner() : modelRoot;
        }
    }

    /**
     * Builds the subject into a fresh root owned by an editor tree.
     *
     * @param skeletonOverride the skeleton the asset is authored for, or {@code ""} for the subject's own
     * @param playing          the viewport's own play gate — a preview has its own transport
     * @return null when nothing resolves; the reason is logged once per call
     */
    @Nullable
    public static Built build(PreviewSubject subject, String skeletonOverride, BooleanSupplier playing) {
        String override = skeletonOverride == null ? "" : skeletonOverride;
        if (subject.isEmpty() && override.isEmpty()) {
            return null;
        }
        if (subject.isPrefab()) {
            Built worn = buildWorn(subject.ref(), override, playing);
            if (worn != null) {
                return worn;
            }
        }
        ESObject root = new ESObject("Preview");
        // its own owner with its own play gate: adopted BEFORE the model is built into it — a child
        // inherits the tree from its parent, so objects added to an unowned root resolve nothing
        PrefabInstance tree = PrefabInstance.forEditor(playing).adopt(root);
        ESObject modelRoot =
                switch (subject.kind()) {
                    case SOURCE_MODEL -> buildSource(root, subject.ref());
                    case PREFAB -> buildPrefab(root, subject.ref());
                    // no subject, a skeleton: a rig with nothing to draw — an animation-only import, or an
                    // author who cleared the model. Still a rig to list, pose and correct.
                    case NONE -> PrefabBuilder.instantiate(root, "", override);
                };
        if (modelRoot == null) {
            tree.destroy();
            EntityStudio.LOGGER.warn("preview: {} does not resolve to anything to show", subject);
            return null;
        }
        List<PoseSourceComponent> sources =
                modelRoot.getComponentsInChildren(PoseSourceComponent.class, new ArrayList<>());
        PoseSourceComponent poseSource = sources.isEmpty() ? null : sources.get(0);
        String own = skeletonRefOf(poseSource);
        if (own.isEmpty()) {
            // A subject with no pose source: PrefabBuilder writes an AnimationComponent only for a source that
            // imported clips, and the skeleton reference goes with it, so a model imported with Import Animations off
            // arrives with geometry and no skeleton reference. The rig is still in the import, and without it
            // everything downstream quietly does nothing: no skeleton on the driver, no compiled graph, no
            // AnimGraphInstance, no gizmo that asks the graph.
            own = skeletonRefOf(subject);
        }
        return new Built(tree, root, modelRoot, poseSource, override.isEmpty() ? own : override, own);
    }

    /**
     * A prefab with Pre-mounts, put up as a simulation puts it on a body (doc 76 §10.8, §10.27): one tree a mount, each
     * stripped to its rig, in a {@link PrefabGroup} so attachments and Follow Pose find each other as on an entity. The
     * asset plays on the tree whose rig it is made for (a weapon's swing on the body that holds it), the others go on
     * as in the game: following that pose, or running their own blueprint. The returned tree is that one; the others go
     * when it is destroyed.
     *
     * @implNote Unreal's preview scene plays the asset on the main mesh, the one of the asset's skeleton, and an
     *     additional mesh runs its own blueprint or copies the main pose ({@code AnimationEditorPreviewScene.cpp}).
     * @return null for a prefab none of whose Pre-mounts hold: it is built alone
     */
    @Nullable
    private static Built buildWorn(String prefabId, String override, BooleanSupplier playing) {
        List<Worn> worn = worn(prefabId);
        if (worn.size() < 2) {
            return null;
        }
        Worn playedOn = playedOn(worn, override);
        PrefabGroup group = new PrefabGroup();
        List<PrefabInstance> trees = new ArrayList<>(worn.size());
        PrefabInstance driven = null;
        for (Worn each : worn) {
            ESObject copy = each.template().copy();
            stripToRig(copy);
            // the copy is the tree's root, as on an entity: an Attach To path is walked from the root down
            PrefabInstance tree =
                    PrefabInstance.forEditor(playing).adopt(each.mount().prefab(), copy);
            group.join(each.mount().id(), tree, each.mount().controls());
            trees.add(tree);
            if (each == playedOn) {
                driven = tree;
            }
        }
        if (driven == null) {
            trees.forEach(PrefabInstance::destroy);
            return null;
        }
        driven.afterDestroyed(() -> trees.forEach(PrefabInstance::destroy));
        ESObject root = driven.root();
        PoseSourceComponent poseSource = firstPoseSource(root);
        String own = skeletonRefOf(poseSource);
        return new Built(driven, root, root, poseSource, override.isEmpty() ? own : override, own);
    }

    /**
     * One tree of a prefab worn with its Pre-mounts.
     *
     * @param own  the prefab itself, not one of its Pre-mounts
     * @param rank where it comes when a rig is looked for: the prefab itself, then one worn to drive the others, the
     *             body, the rest in order — {@code ESEntityRuntime.find}'s ranking after the prefab's own
     */
    private record Worn(ESMount mount, ESObject template, boolean own, int rank) {}

    /**
     * What a Prefab subject is worn with: its Pre-mounts that hold and it, under the ids a simulation puts them on
     * ({@code Simulations.placed}), in that order. Empty for a prefab with none that hold.
     */
    private static List<Worn> worn(String prefabId) {
        ResourceLocation id = ResourceLocation.tryParse(prefabId);
        ESObject template = template(id);
        if (template == null || template.preMounts().isEmpty()) {
            return List.of();
        }
        PreMounts.Plan plan =
                PreMounts.resolve(id, template.preMounts(), template.preMountedAs(), each -> template(each) != null);
        if (plan.first().isEmpty()) {
            return List.of();
        }
        List<ESMount> mounts = Simulations.placed(id, template, plan, new ArrayList<>());
        List<Worn> worn = new ArrayList<>(mounts.size());
        for (int i = 0; i < mounts.size(); i++) {
            ESMount mount = mounts.get(i);
            boolean own = mount.prefab().equals(id);
            ESObject each = own ? template : template(mount.prefab());
            if (each == null) {
                continue;
            }
            int rank = own ? -3 : mount.controls() ? -2 : ESMount.BODY.equals(mount.id()) ? -1 : i;
            worn.add(new Worn(mount, each, own, rank));
        }
        return worn;
    }

    /**
     * Which of a worn prefab's trees an asset made for {@code override} plays on: the best-ranked of that rig; with no
     * override, of the rig the prefab brings ({@link #rigOf}). None of it: the prefab itself, retargeted by name as one
     * built alone is.
     */
    @Nullable
    private static Worn playedOn(List<Worn> worn, String override) {
        String wanted = override.isEmpty() ? rigOf(worn) : override;
        Worn best = null;
        Worn own = null;
        for (Worn each : worn) {
            if (each.own()) {
                own = each;
            }
            if (!wanted.isEmpty()
                    && wanted.equals(skeletonRefOf(firstPoseSource(each.template())))
                    && (best == null || each.rank() < best.rank())) {
                best = each;
            }
        }
        return best != null ? best : own;
    }

    /** The rig a worn prefab brings: its own first pose source's, else the best-ranked Pre-mount's that has one. */
    private static String rigOf(List<Worn> worn) {
        String best = "";
        int bestRank = Integer.MAX_VALUE;
        for (Worn each : worn) {
            String ref = skeletonRefOf(firstPoseSource(each.template()));
            if (!ref.isEmpty() && each.rank() < bestRank) {
                best = ref;
                bestRank = each.rank();
            }
        }
        return best;
    }

    @Nullable
    private static PoseSourceComponent firstPoseSource(ESObject root) {
        List<PoseSourceComponent> sources = root.getComponentsInChildren(PoseSourceComponent.class, new ArrayList<>());
        return sources.isEmpty() ? null : sources.get(0);
    }

    /**
     * A body to stand in for a clip's character in a sequence, to be written as a prefab: the subject's meshes and
     * bones and nothing else, posed by one clip component with a skeleton and no clip. It stands at its rest pose, the
     * pose a sequence's bake starts every frame from, and the rigs a sequence lays over it pose it; naming no clip, it
     * has none to lose when the clip is renamed.
     *
     * @return the tree's root, with no parent; null when the subject resolves to nothing
     */
    @Nullable
    public static ESObject standIn(PreviewSubject subject, String skeletonOverride) {
        String override = skeletonOverride == null ? "" : skeletonOverride;
        if (subject.isEmpty() && override.isEmpty()) {
            return null;
        }
        ESObject holder = new ESObject("StandIn");
        ESObject modelRoot =
                switch (subject.kind()) {
                    case SOURCE_MODEL -> buildSource(holder, subject.ref());
                    case PREFAB -> buildPrefab(holder, standInPrefab(subject.ref(), override));
                    case NONE -> PrefabBuilder.instantiate(holder, "", override);
                };
        if (modelRoot == null) {
            return null;
        }
        modelRoot.setParent(null, false);
        stripToRig(modelRoot);
        List<PoseSourceComponent> sources =
                modelRoot.getComponentsInChildren(PoseSourceComponent.class, new ArrayList<>());
        PoseSourceComponent poseSource = sources.isEmpty() ? null : sources.get(0);
        // one pose source: a second one (a Control Rig component on the character) would pose the body on its own
        for (int i = 1; i < sources.size(); i++) {
            PoseSourceComponent other = sources.get(i);
            if (other.owner() != null) {
                other.owner().removeComponent(other);
            }
        }
        String own = skeletonRefOf(poseSource);
        if (own.isEmpty()) {
            own = skeletonRefOf(subject);
        }
        AnimationComponent clip = new AnimationComponent();
        ESObject host = poseSource != null && poseSource.owner() != null ? poseSource.owner() : modelRoot;
        takeOver(
                host,
                poseSource,
                modelRoot,
                override.isEmpty() ? own : override,
                own,
                clip,
                clip::setSkeletonRef,
                clip::rebindByName);
        return modelRoot;
    }

    /**
     * Of a prefab worn with its Pre-mounts, the one a stand-in is: the one the clip plays on in its preview
     * ({@link #playedOn}). A stand-in is one prefab, so what is worn beside it is left out.
     */
    private static String standInPrefab(String prefabId, String override) {
        Worn playedOn = playedOn(worn(prefabId), override);
        return playedOn == null ? prefabId : playedOn.mount().prefab().toString();
    }

    @Nullable
    private static ESObject buildSource(ESObject root, String sourceRef) {
        SourceModel source = AssetLookup.findByRef(SourceModelResource.INSTANCE, sourceRef);
        if (source == null) {
            return null;
        }
        // every mesh the import made, one object per joint, the manifest's materials
        ESObject modelRoot = PrefabBuilder.instantiate(root, source);
        if (modelRoot != null) {
            return modelRoot;
        }
        // an animation-only import: no geometry, and still a rig worth listing, posing and
        // correcting — the Skeleton Tree and the gizmo need it even though nothing draws
        String skeletonRef = PrefabBuilder.skeletonRefOf(source);
        return skeletonRef == null || skeletonRef.isEmpty() ? null : PrefabBuilder.instantiate(root, "", skeletonRef);
    }

    @Nullable
    private static ESObject buildPrefab(ESObject root, String prefabId) {
        ResourceLocation id = ResourceLocation.tryParse(prefabId);
        ESObject template = template(id);
        if (template == null) {
            return null;
        }
        ESObject modelRoot = template.copy();
        stripToRig(modelRoot);
        root.addChild(modelRoot);
        return modelRoot;
    }

    /**
     * Keeps what a viewport can show and pose: the body's meshes, the blocks and items it carries, its pose sources.
     * Drops what makes a character act, and what draws something other than the body: an effect that plays when it is
     * switched on, a world UI.
     */
    static void stripToRig(ESObject modelRoot) {
        modelRoot.forEachInSubtree(object -> {
            for (ESComponent component : new ArrayList<>(object.components())) {
                if (!keptInPreview(component)) {
                    object.removeComponent(component);
                }
            }
        });
    }

    private static boolean keptInPreview(ESComponent component) {
        return component instanceof MeshRendererBase
                || component instanceof BlockRendererComponent
                || component instanceof ItemRendererBase
                || component instanceof PoseSourceComponent
                || component instanceof PlayerSkinComponent;
    }

    // ---- taking the pose source's place

    /**
     * Puts a clip component in the subject's pose source's place, with its bones.
     *
     * <p>The bones array is copied positionally and, when the preview's skeleton is not the subject's own, re-derived
     * by name: an override that names another rig — another joint order, another character — would otherwise drive
     * every bone from the wrong index and silently scramble the preview.
     */
    public static AnimationComponent takeOver(Built built, AnimationComponent driver) {
        return takeOver(built, driver, driver::setSkeletonRef, driver::rebindByName);
    }

    /** {@link #takeOver(Built, AnimationComponent)} for a blueprint component. */
    public static AnimationBlueprintComponent takeOver(Built built, AnimationBlueprintComponent driver) {
        return takeOver(built, driver, driver::setSkeletonRef, driver::rebindByName);
    }

    private static <T extends PoseSourceComponent> T takeOver(
            Built built, T driver, Consumer<String> setSkeleton, Consumer<Skeleton> rebind) {
        return takeOver(
                built.driverHost(),
                built.poseSource(),
                built.modelRoot(),
                built.skeletonRef(),
                built.subjectSkeletonRef(),
                driver,
                setSkeleton,
                rebind);
    }

    private static <T extends PoseSourceComponent> T takeOver(
            ESObject host,
            @Nullable PoseSourceComponent original,
            ESObject modelRoot,
            String skeletonRef,
            String subjectSkeletonRef,
            T driver,
            Consumer<String> setSkeleton,
            Consumer<Skeleton> rebind) {
        setSkeleton.accept(skeletonRef);
        if (original != null) {
            driver.copyRigFrom(original);
            host.removeComponent(original);
        }
        host.addComponent(driver);
        if (original == null) {
            // nothing to take the rig over from (see build()); after addComponent, because binding a bone needs the
            // component to know its owner
            bindByName(driver, modelRoot, skeletonRef);
        }
        if (original != null && !skeletonRef.isEmpty() && !skeletonRef.equals(subjectSkeletonRef)) {
            rebind.accept(AssetLookup.findByRef(SkeletonResource.INSTANCE, skeletonRef));
        }
        return driver;
    }

    /** A prefab's template, as a preview builds it, to be read and not changed; null when the id names none. */
    @Nullable
    public static ESObject prefabTemplate(String prefabId) {
        return template(ResourceLocation.tryParse(prefabId));
    }

    /** The first pose source in a Prefab subject's template, to be read and not changed; null for anything else. */
    @Nullable
    public static PoseSourceComponent poseSourceOf(PreviewSubject subject) {
        ResourceLocation id = subject.isPrefab() ? ResourceLocation.tryParse(subject.ref()) : null;
        ESObject template = template(id);
        if (template == null) {
            return null;
        }
        List<PoseSourceComponent> sources =
                template.getComponentsInChildren(PoseSourceComponent.class, new ArrayList<>());
        return sources.isEmpty() ? null : sources.get(0);
    }

    /**
     * The rig a subject brings, without building it: the Source Model's imported skeleton, or the
     * first pose source in the Prefab's template. {@code ""} for nothing, or a subject that does not
     * resolve. A source's answer is a directory listing: cache the result, as {@code AbpRig} does.
     */
    public static String skeletonRefOf(PreviewSubject subject) {
        switch (subject.kind()) {
            case SOURCE_MODEL -> {
                SourceModel source = AssetLookup.findByRef(SourceModelResource.INSTANCE, subject.ref());
                String ref = source == null ? null : PrefabBuilder.skeletonRefOf(source);
                return ref == null ? "" : ref;
            }
            case PREFAB -> {
                ResourceLocation id = ResourceLocation.tryParse(subject.ref());
                ESObject template = template(id);
                if (template == null) {
                    return "";
                }
                String own = skeletonRefOf(firstPoseSource(template));
                // a weapon with no rig of its own is shown in the hand it is worn in: that hand's rig is its
                return own.isEmpty() ? rigOf(worn(subject.ref())) : own;
            }
            default -> {
                return "";
            }
        }
    }

    /**
     * Points a driver at a rig it has nothing to inherit from: the root joint's object, then one
     * object per joint by name — {@code PrefabBuilder.bindRenderer}'s rule, from the other end.
     */
    private static void bindByName(PoseSourceComponent driver, ESObject modelRoot, String skeletonRef) {
        Skeleton skeleton = AssetLookup.findByRef(SkeletonResource.INSTANCE, skeletonRef);
        if (skeleton == null || skeleton.jointCount() == 0) {
            return;
        }
        Map<String, ESObject> byName = new HashMap<>();
        ESObject.collectByName(modelRoot, byName);
        driver.setRootBone(byName.get(skeleton.joint(0).name()));
        ESObject[] bones = new ESObject[skeleton.jointCount()];
        for (int i = 0; i < bones.length; i++) {
            bones[i] = byName.get(skeleton.joint(i).name());
        }
        driver.setBones(bones);
    }

    private static String skeletonRefOf(@Nullable PoseSourceComponent source) {
        return source == null ? "" : source.skeletonRef();
    }
}
