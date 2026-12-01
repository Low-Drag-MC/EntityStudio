package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.tags.GameplayTagTable;
import com.lowdragmc.entitystudio.core.tags.GameplayTags;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetContainer;
import com.lowdragmc.entitystudio.gui.editor.tags.TagTableDocument;
import com.lowdragmc.entitystudio.runtime.asset.TagTableCodec;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * The gameplay tag table asset ({@code .es_tags.nbt} files): the project's tag vocabulary as something an author
 * edits in a tab and a pack ships.
 *
 * <p>Opening one edits a copy ({@link InputAssetContainer}'s shape, for its reasons); saving writes it back and the
 * library re-reads it, and re-reading declares its tags, so a tag typed into a table is pickable the moment the table
 * is saved, without a restart, on this side. The server reads every table off disk when it starts
 * ({@code TagTables}), which is the other side.
 */
public class TagTableResource extends Resource<TagTableDocument> {

    public static final TagTableResource INSTANCE = new TagTableResource();

    protected TagTableResource() {}

    @Override
    public IGuiTexture getIcon() {
        return ESIcons.TAG_TABLE;
    }

    @Override
    public String getName() {
        return TagTableCodec.TYPE;
    }

    @Override
    public ResourceProviderContainer<TagTableDocument> createResourceProviderContainer(
            IResourceProvider<TagTableDocument> provider) {
        return new InputAssetContainer<>(
                provider, getIcon(), ESIcons.TAG_TABLE_BG, TagTableDocument::new, TagTableDocument::copy);
    }

    /**
     * Written = declared. Every way a table enters the library goes through here (the Add button, a Save, a
     * fixture's {@code addResource}), and the provider keeps the object it was handed rather than re-reading the file,
     * so the read side alone would leave a table saved in this session undeclared until the next start.
     */
    @Override
    public Tag serializeResource(TagTableDocument value, HolderLookup.Provider provider) {
        GameplayTagTable table = value.toTable();
        table.applyTo(GameplayTags.LIBRARY_SOURCE);
        // After the table, not before: a row renamed since the last write turns into a redirect inside toTable(),
        // and this is the moment its new name becomes the one the next rename is measured against. Stamping first
        // would mean no rename is ever seen.
        //
        // This covers a document written straight into the library (an example, a fixture). The editor's Save hands
        // the provider a copy, so the tab's own document is stamped where it is reachable: InputAssetContainer, once
        // the write has landed.
        value.markSaved();
        return TagTableCodec.write(table);
    }

    /** Read = declared: the library lists a table by reading it, which is how a start sees the vocabulary. */
    @Override
    public TagTableDocument deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        if (!(nbt instanceof CompoundTag tag)) {
            return new TagTableDocument();
        }
        GameplayTagTable table = TagTableCodec.read(tag);
        table.applyTo(GameplayTags.LIBRARY_SOURCE);
        return TagTableDocument.of(table);
    }
}
