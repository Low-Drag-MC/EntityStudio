package com.lowdragmc.entitystudio.runtime.body;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/** One row of {@link BodyShapeComponent}'s list: the box a body wears while its mover's simulation holds the tag. */
public final class TaggedShape {

    @Configurable(name = "es.body.shape_tag", tips = "es.body.shape_tag.tips")
    public GameplayTag tag = GameplayTag.NONE;

    @Configurable(subConfigurable = true, subFlattenConfigurable = true)
    public final StanceShape shape;

    public TaggedShape() {
        this(GameplayTag.NONE, new StanceShape());
    }

    public TaggedShape(GameplayTag tag, StanceShape shape) {
        this.tag = tag == null ? GameplayTag.NONE : tag;
        this.shape = shape;
    }

    public TaggedShape(GameplayTag tag, float width, float height, float eyeHeight) {
        this(tag, new StanceShape(width, height, eyeHeight));
    }

    public TaggedShape copy() {
        return new TaggedShape(tag, shape.width, shape.height, shape.eyeHeight);
    }

    public static final Codec<TaggedShape> CODEC = RecordCodecBuilder.create(row -> row.group(
                    GameplayTag.CODEC.fieldOf("tag").forGetter(s -> s.tag),
                    Codec.FLOAT.fieldOf("width").forGetter(s -> s.shape.width),
                    Codec.FLOAT.fieldOf("height").forGetter(s -> s.shape.height),
                    Codec.FLOAT.fieldOf("eye_height").forGetter(s -> s.shape.eyeHeight))
            .apply(row, TaggedShape::new));

    public static final StreamCodec<ByteBuf, TaggedShape> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8,
            s -> s.tag.name(),
            ByteBufCodecs.FLOAT,
            s -> s.shape.width,
            ByteBufCodecs.FLOAT,
            s -> s.shape.height,
            ByteBufCodecs.FLOAT,
            s -> s.shape.eyeHeight,
            (tag, width, height, eyeHeight) -> new TaggedShape(GameplayTag.of(tag), width, height, eyeHeight));
}
