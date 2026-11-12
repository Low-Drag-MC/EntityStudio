package com.lowdragmc.entitystudio.runtime.ai.perception;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESRegistries;
import com.lowdragmc.lowdraglib2.utils.PersistedParser;
import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * <b>A sense config on disk</b>: its sense's id and its own {@code @Configurable} fields, as {@code InputCodecs} keeps a
 * trigger. Registered for the base type ({@code ESAccessors}), so an {@code ai_perception}'s
 * {@code List<AISenseConfig>} keeps whichever kinds it holds.
 *
 * <p>A config of a sense nothing declares any more is kept as it was ({@link Unknown}) and written back unchanged: a
 * prefab outliving the mod that added a sense should go quiet about it, not lose it the first time it is saved.
 */
public final class AISenseConfigs {

    private static final String SENSE = "sense";

    public static final Codec<AISenseConfig> CODEC =
            CompoundTag.CODEC.xmap(AISenseConfigs::read, AISenseConfigs::write);
    public static final StreamCodec<ByteBuf, AISenseConfig> STREAM_CODEC =
            ByteBufCodecs.COMPOUND_TAG.map(AISenseConfigs::read, AISenseConfigs::write);

    private AISenseConfigs() {}

    public static CompoundTag write(AISenseConfig config) {
        if (config instanceof Unknown unknown) {
            return unknown.tag.copy();
        }
        CompoundTag tag = PersistedParser.serializeNBT(config, ESRegistries.lookup());
        tag.putString(SENSE, config.configType());
        return tag;
    }

    public static AISenseConfig read(CompoundTag tag) {
        String id = tag.getString(SENSE);
        AISenseConfig config = AISenses.createConfig(id);
        if (config == null) {
            EntityStudio.LOGGER.warn(
                    "[es] a perception config names a sense nothing declares: {} — kept, not used", id);
            return new Unknown(id, tag.copy());
        }
        PersistedParser.deserializeNBT(tag, config, ESRegistries.lookup());
        return config;
    }

    /** A config of a sense nothing declares: kept, written back as it was, never sensed with. */
    public static final class Unknown extends AISenseConfig {
        private final String id;
        private final CompoundTag tag;

        Unknown(String id, CompoundTag tag) {
            this.id = id;
            this.tag = tag;
        }

        @Override
        public String senseId() {
            return id;
        }

        @Override
        public AISenseConfig copy() {
            return new Unknown(id, tag.copy());
        }
    }
}
