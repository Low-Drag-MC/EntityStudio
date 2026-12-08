package com.lowdragmc.entitystudio.gui.editor.scene;

import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.scene.SceneEditing;
import com.lowdragmc.entitystudio.runtime.scene.SceneFile;
import com.lowdragmc.entitystudio.runtime.scene.SceneLoader;
import com.lowdragmc.entitystudio.runtime.scene.SceneSettings;
import com.lowdragmc.lowdraglib2.editor.project.IProject;
import com.lowdragmc.lowdraglib2.editor.project.ProjectType;
import com.lowdragmc.lowdraglib2.editor.resource.Resources;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import java.io.File;
import java.io.IOException;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A scene as the editor's document (doc 65): its settings held here, its blocks and objects in its edit level while
 * open there and in its file otherwise. Saving takes them from the edit level.
 *
 * <p>LDLib2 serializes only the settings, for the History's "Open" snapshot: the blocks' and objects' history is the
 * edit level's, one step a change, and a snapshot of them would mean capturing the level.
 */
public class ESSceneProject implements IProject {

    public static final ProjectType TYPE = new SceneProjectType();

    private static final String SETTINGS_KEY = "settings";

    @Nullable
    private Resources resources;

    private SceneSettings settings = SceneSettings.DEFAULT;
    /** The blocks and objects as its file has them: what is saved while no edit level is open. */
    private CompoundTag terrain = new CompoundTag();

    private ListTag objects = new ListTag();
    /** The document as it was last saved or read, to tell it was changed. */
    private CompoundTag savedDocument = documentTag();

    @Nullable
    private SceneSession session;

    /** What its unsaved blocks are kept under while it has never been saved. */
    final UUID document = UUID.randomUUID();

    /** Started from the world the player stands in; set until its edit level, a copy of that world, is reached. */
    boolean startFromWorld;

    /** File → New → Scene → From the Current World. */
    public static ESSceneProject fromWorld() {
        ESSceneProject project = new ESSceneProject();
        project.startFromWorld = true;
        return project;
    }

    @Override
    public Resources getResources() {
        if (resources == null) {
            resources = ESPrefabProject.standardResources();
        }
        return resources;
    }

    public SceneSettings settings() {
        return settings;
    }

    /** No history: {@link SceneSession#changeBounds} and the like record the change. */
    void setSettings(SceneSettings settings) {
        this.settings = settings;
        settingsChanged();
    }

    /** The edit level told: the bounds its unsaved blocks would be kept by. */
    private void settingsChanged() {
        if (session != null) {
            session.tellSettings();
        }
    }

    @Nullable
    public SceneSession session() {
        return session;
    }

    /** The id the scene loads by; empty when it has never been saved. */
    public static Optional<ResourceLocation> idOf(@Nullable File file) {
        return file == null ? Optional.empty() : Optional.ofNullable(SceneLoader.idFor(file));
    }

    private CompoundTag documentTag() {
        CompoundTag tag = new CompoundTag();
        tag.put(SETTINGS_KEY, settings.write());
        return tag;
    }

    /** Changed since read or saved: its settings, or its edit level's blocks or objects. */
    public boolean isDirty() {
        return !documentTag().equals(savedDocument) || (session != null && session.terrainChanged());
    }

    @Override
    public String getVersion() {
        return SceneFile.VERSION + ".0";
    }

    @Override
    public ProjectType getProjectType() {
        return TYPE;
    }

    @Override
    public CompoundTag serializeNBT(@NotNull HolderLookup.Provider provider) {
        return documentTag();
    }

    /** The History restoring the "Open" snapshot: the settings back. */
    @Override
    public void deserializeNBT(@NotNull HolderLookup.Provider provider, @NotNull CompoundTag nbt) {
        settings = SceneSettings.read(nbt.getCompound(SETTINGS_KEY));
        settingsChanged();
    }

    @Override
    public CompoundTag serializeProject(@NotNull HolderLookup.Provider provider) {
        return serializeNBT(provider);
    }

    @Override
    public void deserializeProject(@NotNull HolderLookup.Provider provider, @NotNull CompoundTag nbt) {
        deserializeNBT(provider, nbt);
    }

    @Override
    public void onLoad(Editor editor) {
        if (editor instanceof ESEditor es) {
            session = new SceneSession(es, this);
            session.open();
        }
    }

    @Override
    public void onClosed(Editor editor) {
        if (session != null && session.editor == editor) {
            session.close();
            session = null;
        }
    }

    /**
     * What a save writes: the edit level's blocks and objects while it is open — taken from it now, with the revision
     * they are as of — or the file's.
     */
    private SceneEditing.Captured toSave() throws IOException {
        if (session != null && session.inLevel()) {
            SceneEditing.Captured captured = session.captureTerrain(settings.bounds());
            if (captured == null) {
                throw new IOException("the server did not hand over the scene's terrain in time");
            }
            return captured;
        }
        return new SceneEditing.Captured(terrain, objects, -1);
    }

    private void read(CompoundTag file) {
        settings = SceneFile.settings(file);
        objects = SceneFile.objects(file).copy();
        terrain = SceneFile.terrain(file);
        savedDocument = documentTag();
    }

    /**
     * @param fromLevel the terrain was its edit level's: blocks kept from a world left are in the file now
     * @param file      where it was saved: the document's file only once this returns, for Save As
     */
    private void saved(SceneEditing.Captured written, boolean fromLevel, File file) {
        this.terrain = written.terrain();
        this.objects = written.objects();
        savedDocument = documentTag();
        if (session != null) {
            session.terrainSaved(fromLevel, file, written.revision());
        }
    }

    /**
     * Where scenes live, and what a legal name is: a scene is loaded by id, and a name a filesystem allows but an id
     * does not would make a file nothing can load.
     */
    private static final class SceneProjectType extends ProjectType {

        private SceneProjectType() {
            super(IGuiTexture.EMPTY, "es_scene", SceneFile.EXTENSION, ESSceneProject::new);
        }

        /** {@code <assets>/es/scenes}: where the loader looks, so where saving starts. */
        @Override
        public File getRootSavePath(IProject project, File projectRoot) {
            File folder = SceneLoader.folderFor(SceneLoader.DEFAULT_NAMESPACE);
            return folder.isDirectory() || folder.mkdirs() ? folder : projectRoot;
        }

        @Override
        public void openProject(Editor editor, File file) throws Exception {
            if (ESEditor.showIfOpen(editor.getWindow(), file)) {
                return;
            }
            super.openProject(editor, file);
        }

        @Override
        public IProject loadProjectFromFile(File file) throws Exception {
            CompoundTag tag = SceneFile.read(file);
            if (tag == null) {
                throw new IOException("cannot read the scene " + file);
            }
            ESSceneProject project = new ESSceneProject();
            project.read(tag);
            return project;
        }

        /** Refuses a name no id could hold — the editor turns this into a message naming the rule. */
        @Override
        public void saveProjectToFile(IProject project, File file) throws Exception {
            ResourceLocation id = SceneLoader.idFor(file);
            if (id == null) {
                throw new IllegalArgumentException(SceneLoader.NAMING_RULE);
            }
            if (SceneLoader.isReadOnly(id)) {
                throw new IllegalArgumentException(PrefabLoader.READ_ONLY_RULE);
            }
            if (!(project instanceof ESSceneProject scene)) {
                super.saveProjectToFile(project, file);
                return;
            }
            boolean fromLevel = scene.session != null && scene.session.inLevel();
            SceneEditing.Captured written = scene.toSave();
            if (!SceneFile.write(file, SceneFile.compose(scene.settings, written.terrain(), written.objects()))) {
                throw new IOException("could not write " + file);
            }
            scene.saved(written, fromLevel, file);
        }

        /** Without reading the file or the level: what the document knows of its own changes. */
        @Override
        public boolean isProjectDirty(IProject project, File file) {
            return !(project instanceof ESSceneProject scene) || scene.isDirty();
        }
    }
}
