package com.lowdragmc.entitystudio.core.collision;

import com.mojang.serialization.Codec;

/**
 * <b>The name of a collision channel</b>, as a field type — so that a field declared as one is drawn
 * as a <i>choice among the registered channels</i> rather than as a text box.
 *
 * <p>⚠️ The report that made this a type: <i>"为什么 montage 里是下拉框选择,collider 里又变成了自己随便
 * 填?"</i> — and it was right. An attack window picked its channel from a dropdown built by hand,
 * while {@code ColliderComponent.channel} was a plain {@code String} and therefore a free text box:
 * two fields naming the same registry, edited two different ways, one of which lets an author type a
 * channel that does not exist — a volume nothing can ever find, indistinguishable from a broken one.
 *
 * <p>LDLib2 picks inspector widgets by field <b>type</b>, so the fix that cannot drift is a type: the
 * same move {@code BoneName}, {@code AssetRef} and {@code ESObjectRef} already make here. Every field
 * that names a channel — the two on an attack window, the one on a collider, whatever names one next
 * — gets the dropdown from the accessor, and no call site builds a row.
 *
 * <p><b>Dynamic, not fixed.</b> Channels are a registry ({@link CollisionChannels}): this mod ships
 * four and a third party adds {@code "mymod:shield"} from a static initialiser. So the dropdown is
 * built from {@link CollisionChannels#ids()} at the moment a row is drawn, and a name nothing
 * registered is <b>kept and shown</b> rather than silently rewritten — an asset that outlives the mod
 * whose channel it names should go quiet, not be edited by the editor that opened it.
 *
 * <p>Persists as the bare string, so <b>the change of type alone</b> costs no migration: a file written
 * when {@code ColliderComponent.channel} was a {@code String} reads back unchanged, same key, same
 * {@code StringTag}.
 *
 * <p>⚠️ Which is not a promise about the fields themselves. An attack window's two channels <i>moved</i>
 * in the same round that introduced this type — into {@code volume/colliders/channel} and
 * {@code rules/targetChannel} — and a key that moved is a setting lost whatever its type is. Attack
 * windows authored before that round come back on their defaults and have to be set again.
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
