package com.lowdragmc.entitystudio.core.material;

import net.minecraft.nbt.CompoundTag;

/**
 * Where a texture parameter's pixels come from when they are not a texture file: an instance of a
 * <b>registered kind</b> ({@link TextureSourceType}) with the author's settings for it — the
 * wearer's skin, a resource-pack texture by location, a sprite in an atlas, or anything a mod
 * registers (design doc 48 §5.1).
 *
 * <p>Unreal's counterpart is a {@code UTexture} subclass — a plugin adds one and every texture
 * parameter accepts it ({@code UBinkMediaTexture}). ⚠️ One difference, on purpose: a source is
 * resolved per draw <i>with</i> the draw's context (who is wearing the mesh, which object it is on),
 * where Unreal's texture knows nothing about who draws it and a per-actor texture is pushed in by
 * gameplay code through a dynamic material instance. Ours can say "the wearer's skin" in the asset,
 * which is what lets a built-in material be dragged onto a slot.
 *
 * <p><b>A source inside a {@link TextureBinding} is a value</b>: the binding keeps its saved form and
 * compares by it, and the instance it hands out is shared — read it, never change it. The editor
 * edits a {@link #copy()}.
 *
 * <p>{@code core} cannot name LDLib2's persistence, so saving is two abstract methods here;
 * {@code runtime/material/ConfiguredTextureSource} implements them from {@code @Configurable}
 * fields, which is also what draws the editor's rows.
 */
public abstract class TextureSource {

    public abstract TextureSourceType<?> type();

    /** The settings; callers that keep the tag copy it, so a source may hand out one it holds. */
    public abstract CompoundTag save();

    public abstract void load(CompoundTag tag);

    /** An independent instance with the same settings. */
    public TextureSource copy() {
        TextureSource made = type().create();
        made.load(save().copy());
        return made;
    }

    @Override
    public String toString() {
        CompoundTag saved = save();
        return saved.isEmpty() ? type().id() : type().id() + saved;
    }
}
