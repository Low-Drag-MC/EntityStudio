package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.collision.CollisionSettings;
import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.collision.CollisionSettingsDocument;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetContainer;
import com.lowdragmc.entitystudio.runtime.asset.CollisionSettingsCodec;
import com.lowdragmc.entitystudio.runtime.collision.CollisionSettingsTables;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * The collision settings asset ({@code .es_collision_settings.nbt} files): a project's own channels, profiles and
 * redirects (doc 41 §3.6), as something an author edits in a tab and a pack ships.
 *
 * <p>Written = declared, read = declared, as a tag table is ({@code TagTableResource} says why): every way a table
 * enters the library comes through here, so a profile saved in this session is in every collider's preset dropdown
 * without a restart. A Save then reads the whole library again, so what the registries hold is exactly what is on
 * disk.
 *
 * <p>What Java defined is offered as a built-in table, read-only, the collision half of "Java is the first channel":
 * a mod's {@code CollisionProfiles.register} shows up here beside the tables authors wrote, as a Java-registered
 * effect shows up among the effect assets.
 */
public class CollisionSettingsResource extends Resource<CollisionSettingsDocument> {

    public static final CollisionSettingsResource INSTANCE = new CollisionSettingsResource();

    /** The name the built-in table is listed under. */
    public static final String JAVA_TABLE = "java";

    protected CollisionSettingsResource() {}

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.COLLISION_SETTINGS;
    }

    @Override
    public String getName() {
        return CollisionSettingsCodec.TYPE;
    }

    /**
     * The Java table, re-read whenever what Java declared changes: its one id never does, so the provider is told to
     * compare the table itself ({@link CollisionSettings} is a value).
     */
    @Override
    public void buildBuiltin(ResourceInstance<CollisionSettingsDocument> instance) {
        super.buildBuiltin(instance);
        instance.addBuiltinProvider(new RegistryBuiltinProvider<>(
                RegistryRefs.PROVIDER_NAME,
                instance,
                () -> List.of(JAVA_TABLE),
                id -> CollisionSettingsDocument.of(CollisionSettings.javaDefined()),
                CollisionSettings::javaDefined));
    }

    @Override
    public ResourceProviderContainer<CollisionSettingsDocument> createResourceProviderContainer(
            IResourceProvider<CollisionSettingsDocument> provider) {
        return new InputAssetContainer<>(
                provider,
                getIcon(),
                ESIcons.COLLISION_SETTINGS_BG,
                CollisionSettingsDocument::new,
                CollisionSettingsDocument::copy);
    }

    /**
     * Written = declared, under {@link CollisionSettingsTables#EDITOR}.
     *
     * <p>One source for every table the editor handles (this class is handed a table's contents, not its path), so it
     * only ever adds ({@link CollisionSettings#addTo}): replacing would take one table's profiles away whenever
     * another was written. What that leaves behind (a row deleted from the table) is squared by the read of the whole
     * library a Save ends with ({@code CollisionSettingsDocument.markSaved}), which takes this source back.
     */
    @Override
    public Tag serializeResource(CollisionSettingsDocument value, HolderLookup.Provider provider) {
        CollisionSettings settings = value.toSettings();
        settings.addTo(CollisionSettingsTables.EDITOR);
        return CollisionSettingsCodec.write(settings);
    }

    /** Read = declared, the same way: a table put in the folder while the game runs is picked up when listed. */
    @Override
    public CollisionSettingsDocument deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        if (!(nbt instanceof CompoundTag tag)) {
            return new CollisionSettingsDocument();
        }
        CollisionSettings settings = CollisionSettingsCodec.read(tag);
        settings.addTo(CollisionSettingsTables.EDITOR);
        return CollisionSettingsDocument.of(settings);
    }
}
