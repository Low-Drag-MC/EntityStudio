package com.lowdragmc.entitystudio.core.collision;

import com.mojang.serialization.Codec;

/**
 * The name of a collision channel, as a field type, so a field holding one is drawn as a choice among the registered
 * channels rather than a text box.
 *
 * <p>A type because a collider's channel used to be a plain {@code String}, a free text box, while an attack window's
 * was a hand-built dropdown: an author could type a channel that does not exist, giving a volume nothing can ever find,
 * indistinguishable from a broken one. LDLib2 picks inspector widgets by field type, so a type cannot drift — the same
 * move {@code BoneName}, {@code AssetRef} and {@code ESObjectRef} make. Every field naming a channel gets the dropdown
 * from the accessor, and no call site builds a row.
 *
 * <p>Channels are a registry ({@link CollisionChannels}): this mod ships eight and a third party adds
 * {@code "mymod:shield"} from a static initialiser. So the dropdown is built from {@link CollisionChannels#ids()} when
 * a row is drawn, and a name nothing registered is kept and shown rather than rewritten: an asset that outlives the mod
 * whose channel it names should go quiet, not be edited by the editor that opened it.
 *
 * <p>Persists as the bare string.
 *
 * @param id the registered channel id, {@code namespace:path}; empty means "nothing in particular"
 */
public record ChannelName(String id) {

    public static final ChannelName EMPTY = new ChannelName("");

    public static final Codec<ChannelName> CODEC = Codec.STRING.xmap(ChannelName::of, ChannelName::id);

    public ChannelName {
        id = id == null ? "" : id;
    }

    public static ChannelName of(String id) {
        return id == null || id.isEmpty() ? EMPTY : new ChannelName(id);
    }

    /** The bit this name claimed, or 0 for one nothing registered — see {@link CollisionChannels#bit}. */
    public long bit() {
        return CollisionChannels.bit(id);
    }

    @Override
    public String toString() {
        return id;
    }
}
