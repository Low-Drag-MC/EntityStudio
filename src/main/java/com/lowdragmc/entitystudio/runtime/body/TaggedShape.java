package com.lowdragmc.entitystudio.runtime.body;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * <b>A box a body wears while its mover holds a tag</b> — one row of {@link BodyShapeComponent}'s list: the first row
 * whose tag the mover's simulation gives the body is the box it wears, the standing one when none is. What a crouch, a
 * swim, a mode a mod adds is shaped by, without a stance of its own anywhere in the code (doc 28 §4).
 */
public final class TaggedShape {

    /** The tag the body has to hold — a mode's, the legs' stance, a running modifier's or layered move's. */
    @Configurable(name = "es.body.shape_tag", tips = "es.body.shape_tag.tips")
    public GameplayTag tag = GameplayTag.NONE;

    /** Its three numbers in the row itself, under the tag: flattened, so no title of its own. */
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
            Codec.FLOAT.fieldOf("eye_height").forGetter(s -> s.shape.eyeHeight)
    ).apply(row, TaggedShape::new));

    public static final StreamCodec<ByteBuf, TaggedShape> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, s -> s.tag.name(),
            ByteBufCodecs.FLOAT, s -> s.shape.width,
            ByteBufCodecs.FLOAT, s -> s.shape.height,
            ByteBufCodecs.FLOAT, s -> s.shape.eyeHeight,
            (tag, width, height, eyeHeight) -> new TaggedShape(GameplayTag.of(tag), width, height, eyeHeight));
}
