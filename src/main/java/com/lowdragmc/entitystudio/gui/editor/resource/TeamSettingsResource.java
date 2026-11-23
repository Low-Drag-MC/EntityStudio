package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetContainer;
import com.lowdragmc.entitystudio.gui.editor.team.TeamSettingsDocument;
import com.lowdragmc.entitystudio.runtime.ai.perception.TeamSettings;
import com.lowdragmc.entitystudio.runtime.ai.perception.Teams;
import com.lowdragmc.entitystudio.runtime.asset.TeamSettingsCodec;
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
 * The team settings asset ({@code .es_team_settings.nbt} files): a project's teams, their friendly fire, and how they
 * take each other (doc 52 §4.19.21), as something an author edits in a tab and a pack ships.
 *
 * <p>Written = declared, read = declared, as a collision settings table is ({@code CollisionSettingsResource} says
 * why): a team saved in this session is in force without a restart. A Save then reads the whole library again
 * ({@code TeamSettingsDocument.markSaved}).
 *
 * <p>What Java declared ({@link Teams#register}) is offered as a built-in table, read-only, beside the tables authors
 * wrote: "Java is the first channel".
 */
public class TeamSettingsResource extends Resource<TeamSettingsDocument> {

    public static final TeamSettingsResource INSTANCE = new TeamSettingsResource();

    protected TeamSettingsResource() {}

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.TEAM_SETTINGS;
    }

    @Override
    public String getName() {
        return TeamSettingsCodec.TYPE;
    }

    /** The Java table, re-read whenever what Java declared changes ({@link TeamSettings} is a value). */
    @Override
    public void buildBuiltin(ResourceInstance<TeamSettingsDocument> instance) {
        super.buildBuiltin(instance);
        instance.addBuiltinProvider(new RegistryBuiltinProvider<>(
                RegistryRefs.PROVIDER_NAME,
                instance,
                () -> List.of(Teams.JAVA),
                id -> TeamSettingsDocument.of(Teams.javaDefined()),
                Teams::javaDefined));
    }

    @Override
    public ResourceProviderContainer<TeamSettingsDocument> createResourceProviderContainer(
            IResourceProvider<TeamSettingsDocument> provider) {
        return new InputAssetContainer<>(
                provider, getIcon(), ESIcons.TEAM_SETTINGS_BG, TeamSettingsDocument::new, TeamSettingsDocument::copy);
    }

    /**
     * Written = declared, under {@link Teams#EDITOR}: added to, never replaced ({@link Teams#add}). This class is
     * handed a table's contents, not its path, and replacing would take one table's rows away whenever another was
     * written.
     */
    @Override
    public Tag serializeResource(TeamSettingsDocument value, HolderLookup.Provider provider) {
        TeamSettings settings = value.toSettings();
        Teams.add(Teams.EDITOR, settings);
        return TeamSettingsCodec.write(settings);
    }

    /** Read = declared, the same way: a table put in the folder while the game runs is picked up when listed. */
    @Override
    public TeamSettingsDocument deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        if (!(nbt instanceof CompoundTag tag)) {
            return new TeamSettingsDocument();
        }
        TeamSettings settings = TeamSettingsCodec.read(tag);
        Teams.add(Teams.EDITOR, settings);
        return TeamSettingsDocument.of(settings);
    }
}
