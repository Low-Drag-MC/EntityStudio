package com.lowdragmc.entitystudio.gui.editor;

import com.lowdragmc.entitystudio.gui.editor.prefab.NestedPrefabEditing;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilityResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilitySetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetPickers;
import com.lowdragmc.entitystudio.gui.editor.resource.AttributeSetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendSpaceResource;
import com.lowdragmc.entitystudio.gui.editor.resource.CalculationResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ChainPresetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.CollisionSettingsResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ComboGraphResource;
import com.lowdragmc.entitystudio.gui.editor.resource.CurveResource;
import com.lowdragmc.entitystudio.gui.editor.resource.EditorAssetBridge;
import com.lowdragmc.entitystudio.gui.editor.resource.ESResourceGroups;
import com.lowdragmc.entitystudio.gui.editor.resource.EffectResource;
import com.lowdragmc.entitystudio.gui.editor.resource.TagTableResource;
import com.lowdragmc.entitystudio.gui.editor.resource.TargetingPresetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.GameplayCueResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MoveGraphResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputActionResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputContextResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.PhysicalMaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.PhysicsAssetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SenseResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeGraphNodeResource;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeResource;
import com.lowdragmc.entitystudio.gui.editor.resource.TeamSettingsResource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.project.IProject;
import com.lowdragmc.lowdraglib2.editor.project.ProjectType;
import com.lowdragmc.lowdraglib2.editor.resource.ColorsResource;
import com.lowdragmc.lowdraglib2.editor.resource.Resources;
import com.lowdragmc.lowdraglib2.editor.resource.UIResource;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import lombok.Getter;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;

/**
 * <b>The editor's document is a prefab.</b> Opening one, editing it and saving it is the whole of
 * what this project type is.
 *
 * <p>There used to be two concepts and one of them was a ghost. {@code ESProject} was an
 * {@code .esproj} file whose entire content was a <i>copy</i> of an object tree, and beside it lived
 * the {@code .esprefab} files that the game actually reads. Saving wrote the copy; the game read the
 * original; nothing connected them. The reason was historical rather than considered — before doc 17
 * settled that a prefab is a document living in the asset library, the project <i>was</i> the tree,
 * and when prefabs moved out the project kept its own.
 *
 * <p>So there is one now, and it is the file the game loads. New, Open, Save and Save As in the File
 * menu are new/open/save a <b>prefab</b>, which is also why none of them had to be built: LDLib2's
 * project machinery already is that, once the project is the right thing.
 *
 * <h2>The file format is {@link PrefabFile}'s, not a project envelope</h2>
 *
 * <p>{@link IProject} would otherwise wrap the payload in {@code {meta, data}}, which would make
 * {@code .esprefab} mean two different things depending on who wrote it — and the runtime reader,
 * which has no editor and no project, would have to know about both. So {@link #serializeNBT} and
 * {@link #deserializeNBT} are overridden to be exactly what {@code PrefabFile} writes and reads.
 * The consequence worth stating: <b>an existing prefab opens unchanged, and one saved here is
 * loadable by a client that has never seen the editor.</b>
 *
 * <h2>Assets are not project data</h2>
 *
 * <p>Meshes, materials, clips and source models live in the global library and are referenced by
 * name. A project that owned them could not exist here: the client resolves those references at
 * runtime, with no project open and often no editor installed at all.
 */
public class ESPrefabProject implements IProject {

    public static final ProjectType TYPE = new PrefabProjectType();

    @Nullable
    private Resources resources;

    /** The tree this document is. Never null — an empty prefab is a root with nothing on it. */
    @Getter
    private ESObject prefabRoot = new ESObject("Root");

    @Override
    public Resources getResources() {
        if (resources == null) {
            resources = createResources();
        }
        return resources;
    }

    /**
     * The asset types the Resources panel lists and how it groups them, in the order a fresh strip shows them — a group's
     * tab stands where its first type is. Asked on first use rather than in the constructor, so an override can read its
     * own fields.
     */
    protected Resources createResources() {
        Resources.Builder shown = Resources.builder()
                .add(SourceModelResource.INSTANCE,
                        SkeletonResource.INSTANCE,
                        MeshResource.INSTANCE,
                        MaterialResource.INSTANCE)
                .group(ESResourceGroups.ANIMATION,
                        ClipResource.INSTANCE,
                        BlendSpaceResource.INSTANCE,
                        MontageResource.INSTANCE,
                        AnimationBlueprintResource.INSTANCE)
                .group(ESResourceGroups.PHYSICS,
                        PhysicsAssetResource.INSTANCE,
                        ChainPresetResource.INSTANCE,
                        PhysicalMaterialResource.INSTANCE,
                        CollisionSettingsResource.INSTANCE)
                .group(ESResourceGroups.INPUT,
                        InputActionResource.INSTANCE,
                        InputContextResource.INSTANCE)
                .group(ESResourceGroups.GAS,
                        AbilityResource.INSTANCE,
                        AbilitySetResource.INSTANCE,
                        EffectResource.INSTANCE,
                        AttributeSetResource.INSTANCE,
                        CalculationResource.INSTANCE,
                        GameplayCueResource.INSTANCE,
                        ComboGraphResource.INSTANCE)
                .group(ESResourceGroups.AI,
                        StateTreeResource.INSTANCE,
                        StateTreeGraphNodeResource.INSTANCE,
                        SenseResource.INSTANCE,
                        TeamSettingsResource.INSTANCE,
                        TargetingPresetResource.INSTANCE)
                .group(ESResourceGroups.SCRIPT,
                        ScriptResource.INSTANCE,
                        MoveGraphResource.INSTANCE)
                .add(TagTableResource.INSTANCE,
                        CurveResource.INSTANCE,
                        // ⚠️ LDLib2's own, like ColorsResource — not an EntityStudio asset type. A UITemplate is
                        // already browsable, serialisable and network-coded, and LDLib2 ships the designer that
                        // authors one. Doc 40 §2.
                        UIResource.INSTANCE);
        // an add-on's kinds, after ours
        AssetPickers.resources().stream().filter(resource -> !shown.contains(resource)).forEach(shown::add);
        if (!shown.contains(ColorsResource.INSTANCE)) {
            shown.add(ColorsResource.INSTANCE);
        }
        return shown.build();
    }

    /** Points the document at a tree — used when something other than a file load supplies one. */
    public void setPrefabRoot(ESObject root) {
        this.prefabRoot = root == null ? new ESObject("Root") : root;
    }

    @Override
    public String getVersion() {
        return PrefabFile.VERSION + ".0";
    }

    @Override
    public ProjectType getProjectType() {
        return TYPE;
    }

    /**
     * <b>{@link PrefabFile}'s shape, verbatim.</b>
     *
     * <p>Not {@code IProject}'s {@code {meta, data}} envelope — see the class comment. Writing one
     * format from the editor and reading another at runtime is the fault this whole type exists to
     * remove, and it would not have shown up as an exception: a prefab saved from the editor would
     * simply have drawn nothing.
     */
    @Override
    public CompoundTag serializeNBT(@NotNull HolderLookup.Provider provider) {
        return PrefabFile.toTag(prefabRoot);
    }

    /** Reads the document with every nested prefab placed from the client's library (doc 42 §6). */
    @Override
    public void deserializeNBT(@NotNull HolderLookup.Provider provider, @NotNull CompoundTag nbt) {
        ESAssets library = ESAssets.client();
        if (openIn != null) {
            // the History restoring LDLib2's "Open" snapshot. Once our entries are all undone the document
            // already is it; reading it again would swap every object for a copy no later entry knows
            if (PrefabFile.toTag(prefabRoot).equals(nbt)) {
                return;
            }
            ESObject root = PrefabFile.fromTag(nbt, id -> library.get(ESAssetKinds.PREFAB, id.toString()));
            openIn.swapDocumentRoot(root == null ? new ESObject("Root") : root);
            // later entries act on objects the document no longer holds
            openIn.historyView.clearRedo();
            return;
        }
        ESObject root = PrefabFile.fromTag(nbt, id -> library.get(ESAssetKinds.PREFAB, id.toString()));
        prefabRoot = root == null ? new ESObject("Root") : root;
    }

    /** The editor this document is open in, for a History restore to reach. */
    @Nullable
    private ESEditor openIn;

    @Override
    public void onLoad(Editor editor) {
        openIn = editor instanceof ESEditor es ? es : null;
    }

    @Override
    public void onClosed(Editor editor) {
        if (openIn == editor) {
            openIn = null;
        }
    }

    @Override
    public CompoundTag serializeProject(@NotNull HolderLookup.Provider provider) {
        return serializeNBT(provider);
    }

    @Override
    public void deserializeProject(@NotNull HolderLookup.Provider provider, @NotNull CompoundTag nbt) {
        deserializeNBT(provider, nbt);
    }

    /**
     * Where prefabs live, and what a legal name is.
     *
     * <p>A type of its own rather than {@link ProjectType#of}, for two reasons that both belong to
     * the file dialog: it should open in the prefab folder rather than at the root of the asset
     * library, and it must refuse a name that cannot become a {@link ResourceLocation}. The second
     * is the one that matters — a prefab is <b>named</b> now, and a name that is legal for a
     * filesystem and illegal for a {@code ResourceLocation} produces a file nothing can ever load,
     * discovered long after a library has been built on it.
     */
    private static final class PrefabProjectType extends ProjectType {

        private PrefabProjectType() {
            super(IGuiTexture.EMPTY, "es_prefab", PrefabFile.EXTENSION, ESPrefabProject::new);
        }

        /** {@code <assets>/entitystudio/prefabs} — where the loader looks, so where saving starts. */
        @Override
        public File getRootSavePath(IProject project, File projectRoot) {
            File folder = PrefabLoader.folderFor(PrefabLoader.DEFAULT_NAMESPACE);
            return folder.isDirectory() || folder.mkdirs() ? folder : projectRoot;
        }

        /** A prefab already open is shown, not opened twice. */
        @Override
        public void openProject(Editor editor, File file) throws Exception {
            if (ESEditor.showIfOpen(editor.getWindow(), file)) {
                return;
            }
            super.openProject(editor, file);
        }

        /** Unity's Create &gt; Prefab Variant, on any prefab. */
        @Override
        public void appendFileMenu(Editor editor, File file, TreeBuilder.Menu menu) {
            ResourceLocation id = PrefabLoader.idFor(file);
            if (id == null) {
                return;
            }
            menu.leaf("entitystudio.prefab.create_variant", () -> {
                ResourceLocation variant = NestedPrefabEditing.createVariant(id);
                if (variant != null) {
                    editor.resourceView.getAssetBrowser().selectEntry(PrefabLoader.fileFor(variant));
                }
            });
        }

        /**
         * Writes the prefab, refusing a name no {@link ResourceLocation} could hold.
         *
         * <p>Throwing rather than sanitising: the editor turns this into a message naming the rule,
         * and the author picks a name they will recognise. Quietly rewriting it would put a file on
         * disk under a name they did not choose and cannot search for.
         */
        @Override
        public void saveProjectToFile(IProject project, File file) throws Exception {
            ResourceLocation id = PrefabLoader.idFor(file);
            if (id == null) {
                throw new IllegalArgumentException(PrefabLoader.NAMING_RULE);
            }
            // through the library, which drops the templates built from this file as it writes (doc 42 §6.5)
            if (project instanceof ESPrefabProject prefab) {
                CompoundTag tag = prefab.serializeNBT(Platform.getFrozenRegistry());
                if (!EditorAssetBridge.prefabs().write(id, tag)) {
                    throw new IOException("could not write " + file);
                }
                if (prefab.openIn != null) {
                    prefab.openIn.saved(file, tag);
                }
                return;
            }
            super.saveProjectToFile(project, file);
        }
    }

    /** The id the open document would be loaded by, or null when it has never been saved. */
    @Nullable
    public static ResourceLocation idOf(@Nullable File projectFile) {
        return projectFile == null ? null : PrefabLoader.idFor(projectFile);
    }
}
