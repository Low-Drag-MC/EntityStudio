package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/** One row of {@link HitReactionComponent}'s list: the montage a body plays while it holds the tag. */
public final class HitReaction {

    @Configurable(name = "es.hit_reaction.tag", tips = "es.hit_reaction.tag.tips")
    private GameplayTag tag = GameplayTag.NONE;

    @Configurable(name = "es.hit_reaction.montage", tips = "es.hit_reaction.montage.tips")
    @ESAssetRef(ESAssetKinds.MONTAGE_ID)
    private AssetRef montage = AssetRef.EMPTY;

    @Configurable(name = "es.hit_reaction.ends_after_tag", tips = "es.hit_reaction.ends_after_tag.tips")
    private boolean endsAfterTag;

    public static final Codec<HitReaction> CODEC = RecordCodecBuilder.create(row -> row.group(
                    GameplayTag.CODEC.fieldOf("tag").forGetter(HitReaction::tag),
                    AssetRef.CODEC.fieldOf("montage").forGetter(HitReaction::montage),
                    Codec.BOOL.fieldOf("ends_after_tag").forGetter(HitReaction::endsAfterTag))
            .apply(row, HitReaction::new));

    public static final StreamCodec<ByteBuf, HitReaction> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8,
            row -> row.tag.name(),
            ByteBufCodecs.STRING_UTF8,
            row -> row.montage.ref(),
            ByteBufCodecs.BOOL,
            HitReaction::endsAfterTag,
            (tag, montage, endsAfterTag) -> new HitReaction(GameplayTag.of(tag), AssetRef.of(montage), endsAfterTag));

    public HitReaction() {}

    public HitReaction(GameplayTag tag, AssetRef montage, boolean endsAfterTag) {
        this.tag = tag == null ? GameplayTag.NONE : tag;
        this.montage = montage == null ? AssetRef.EMPTY : montage;
        this.endsAfterTag = endsAfterTag;
    }

    public HitReaction copy() {
        return new HitReaction(tag, montage, endsAfterTag);
    }

    public GameplayTag tag() {
        return tag;
    }

    public AssetRef montage() {
        return montage;
    }

    /**
     * Whether the montage's ending starts when the tag goes, for a body that has to land before it gets up. Otherwise
     * it plays in the tag's last moments, over as the body is free to act.
     */
    public boolean endsAfterTag() {
        return endsAfterTag;
    }
}
