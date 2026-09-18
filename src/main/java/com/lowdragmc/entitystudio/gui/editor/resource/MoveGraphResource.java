package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * The library's shelf for authored movement graphs — a layered move somebody drew.
 *
 * <p>Shaped exactly like {@code AnimationBlueprintResource}, including the reason it is a plain
 * {@link Resource} over {@code CompoundTag} rather than a {@code GraphResource}: the document is a
 * container whose graph is local to it, and the runtime wants only the {@code ir} segment inside —
 * see {@code MoveGraphCodec}.
 */
public class MoveGraphResource extends Resource<CompoundTag> {

    public static final MoveGraphResource INSTANCE = new MoveGraphResource();

    private MoveGraphResource() {
    }

    @Override
    public IGuiTexture getIcon() {
        return Icons.RIGHT;
    }

    @Override
    public String getName() {
        return "move_graph";
    }

    @Override
    public Tag serializeResource(CompoundTag value, HolderLookup.Provider provider) {
        return value;
    }

    /**
     * Copies, for the reason {@code AnimationBlueprintResource} gives at length: with both halves
     * of the duplicate path as identity, a copy and its original would be registered under two
     * paths as the <b>same tag instance</b>, and a reference to the copy would resolve to the
     * original's path.
     */
    @Override
    public CompoundTag deserializeResource(Tag nbt, HolderLookup.Provider provider) {
        return nbt instanceof CompoundTag tag ? tag.copy() : new CompoundTag();
    }
}
