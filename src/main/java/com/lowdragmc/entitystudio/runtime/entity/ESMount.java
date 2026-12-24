package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * One EntityStudio prefab carried by one entity — the unit {@link IESEntity} is a set of.
 *
 * <p>A prefab nested inside another is authored, not mounted: the containing prefab saves it as a record and places it
 * when read (doc 42), so a sword on a hand is part of the character's own tree. This is a level up: any Minecraft
 * entity additionally wearing EntityStudio content.
 *
 * <p>Only a name travels: a {@link ResourceLocation} each side resolves against its own library, so a server with no
 * assets still replicates the mount (design doc 16 §4.1), and a client missing the asset draws nothing rather than
 * failing. Not a string path: the editor's resource browser once put an absolute file path in this packet, which
 * worked only because single-player is one game directory. See {@code PrefabLoader}.
 *
 * @param id        stable name, and the key {@link IESEntity#removeESMount} takes. Two mounts with
 *                  one id are the same mount, so re-adding is an update rather than a duplicate.
 * @param prefab    which prefab to instantiate — see {@code PrefabLoader} for where it lives
 * @param flags     what this prefab may do to the host — see {@link ESMountFlags}
 * @param overrides what this one changes of its prefab's values — a prefab given settings of its own in a scene
 */
@ScriptClass(category = "es_script")
public record ESMount(String id, ResourceLocation prefab, int flags, MountOverrides overrides) {

    /**
     * The mount id for a prefab that is the entity rather than something hung on it. An entity's own prefab is an
     * ordinary mount under this id, not a separate mechanism (see {@code StudioEntity.prefabRef}).
     */
    public static final String BODY = "body";

    /** The entity's own prefab: it draws the entity and it moves it. */
    public static ESMount body(ResourceLocation prefab) {
        return new ESMount(BODY, prefab, ESMountFlags.REPLACE);
    }

    /** Whether this prefab may write to the host — see {@link ESMountFlags#CONTROL}. */
    public boolean controls() {
        return ESMountFlags.has(flags, ESMountFlags.CONTROL);
    }

    /** Whether this prefab asks for the host's own model to be suppressed. */
    public boolean hidesHostRender() {
        return ESMountFlags.has(flags, ESMountFlags.HIDE_HOST_RENDER);
    }

    /** Whether this prefab's own tree is to be left undrawn. */
    public boolean hidesSelfRender() {
        return ESMountFlags.has(flags, ESMountFlags.HIDE_SELF_RENDER);
    }

    /** Whether this prefab asks to be scaled to the host's height — see {@link ESMountFlags#FIT_HOST}. */
    public boolean fitsHost() {
        return ESMountFlags.has(flags, ESMountFlags.FIT_HOST);
    }

    /** Whether this prefab asks for the host mob's own vanilla AI to be suppressed — see {@link ESMountFlags#SUPPRESS_HOST_AI}. */
    public boolean suppressesHostAi() {
        return ESMountFlags.has(flags, ESMountFlags.SUPPRESS_HOST_AI);
    }

    /** Whether it is worn to make way for others — see {@link ESMountFlags#FALLBACK}. */
    public boolean givesWay() {
        return ESMountFlags.has(flags, ESMountFlags.FALLBACK);
    }

    /** Whether it is worn as the entity itself, rather than hung on it: it may write to it, or is drawn for it. */
    public boolean standsForHost() {
        return controls() || hidesHostRender();
    }

    /**
     * Persisted by name, one bit per entry: {@code ["control", "hide_host_render"]} rather than {@code 3}, because saves
     * and hand-edited NBT are read by people. Absent means {@link ESMountFlags#NONE}. Bits, never preset names
     * ({@code ESMountFlags.toNames}), so adding a preset cannot change what an existing file means.
     */
    public static final Codec<ESMount> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Codec.STRING.fieldOf("id").forGetter(ESMount::id),
                    ResourceLocation.CODEC.fieldOf("prefab").forGetter(ESMount::prefab),
                    Codec.STRING
                            .listOf()
                            .optionalFieldOf("flags", List.of())
                            .xmap(ESMountFlags::fromNames, ESMountFlags::toNames)
                            .forGetter(ESMount::flags),
                    MountOverrides.CODEC
                            .optionalFieldOf("overrides", MountOverrides.NONE)
                            .forGetter(ESMount::overrides))
            .apply(instance, ESMount::new));

    /**
     * Flags sent as a number, the opposite trade from {@link #CODEC}: this crosses the wire once per mount per tracking
     * player, nobody reads it, and the names would cost about twenty bytes to say what one byte says.
     *
     * <p>A varint, not a byte: below {@code 128} (every flag this mod defines) it is one byte either way, and a byte
     * would silently truncate {@link ESMountFlags#CUSTOM_0} and up, an extension point offered and then broken.
     */
    public static final StreamCodec<ByteBuf, ESMount> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8,
            ESMount::id,
            ResourceLocation.STREAM_CODEC,
            ESMount::prefab,
            ByteBufCodecs.VAR_INT,
            ESMount::flags,
            MountOverrides.STREAM_CODEC,
            ESMount::overrides,
            ESMount::new);

    public ESMount {
        if (id == null || id.isEmpty()) {
            throw new IllegalArgumentException("an ESMount needs an id — it is how it is removed again");
        }
        if (prefab == null) {
            // a mount naming no prefab could never do anything; allowed, it looked like a missing asset
            throw new IllegalArgumentException("an ESMount needs a prefab to instantiate");
        }
        if (overrides == null) {
            overrides = MountOverrides.NONE;
        }
    }

    /** The prefab as it is, changing none of its values. */
    public ESMount(String id, ResourceLocation prefab, int flags) {
        this(id, prefab, flags, MountOverrides.NONE);
    }

    public ESMount withOverrides(MountOverrides overrides) {
        return new ESMount(id, prefab, flags, overrides);
    }

    /** Whether a tree built for {@code other} is one for this: the same prefab, changed the same way. */
    public boolean buildsLike(@Nullable ESMount other) {
        return other != null && prefab.equals(other.prefab) && overrides.equals(other.overrides);
    }

    /** Drawn on top of the host, touching nothing — {@link ESMountFlags#ADDITIVE}. */
    public static ESMount of(String id, ResourceLocation prefab) {
        return new ESMount(id, prefab, ESMountFlags.ADDITIVE);
    }

    /**
     * Puts a prefab on an entity, worn under a mount id — a player, a mob, a body with a body of its own already. What
     * {@code /es mount} does, from a script: the prefab's tree rides the entity, drawn and ticked with it.
     *
     * <p>Server only: a mount is sent to every player who sees the entity, so on a client this puts nothing on. The same
     * prefab under an id it is already worn as keeps its tree, and whatever it is counting goes on, only taking the new
     * Control, Hide Host Render and Fit Host; another prefab under that id replaces it.
     *
     * @param wearer         who wears it
     * @param mountId        which mount: one entity wears one prefab under each id. Destroy Prefab on the prefab takes
     *                       it off again
     * @param prefab         the prefab to wear
     * @param control        it moves and turns the body — a mover or a controller on it drives what wears it
     * @param hideHostRender the body's own model is not drawn under it — a skin rather than something worn over one
     * @param fitHost        scaled to the body's size, as a skin fitted to whoever wears it
     * @param suppressHostAi the host mob's own vanilla AI is suppressed while this mount is worn
     * @return whether it was put on — false on a client, or with no body, prefab or id
     * @implNote Unreal has no one function for it; its nearest is spawning an actor and attaching it, and a mount is
     *           both at once.
     */
    @ScriptCallable(keywords = {"attach", "wear"})
    public static boolean mountPrefab(
            @ScriptPin(defaultToSelf = true) @Nullable Entity wearer,
            String mountId,
            @ScriptPin(kind = "asset:" + ESAssetKinds.PREFAB_ID) String prefab,
            boolean control,
            boolean hideHostRender,
            boolean fitHost,
            boolean suppressHostAi) {
        ResourceLocation id = prefab == null || prefab.isEmpty() ? null : ResourceLocation.tryParse(prefab);
        if (wearer == null || id == null || mountId == null || mountId.isEmpty()) {
            WarnOnce.warn(
                    "mount-prefab-missing:" + prefab + ":" + mountId,
                    "Mount Prefab had no {} to mount",
                    wearer == null ? "body" : id == null ? "prefab" : "id");
            return false;
        }
        // the wearer's side, not the script's: a prefab a client placed in its own level is its own authority, but a
        // mount it put on a body would be undone by the next word from the server
        if (wearer.level().isClientSide()) {
            WarnOnce.warn(
                    "mount-prefab-client:" + id,
                    "Mount Prefab ran on a client for {}: a mount is the "
                            + "server's to put on — gate it on Has Authority",
                    id);
            return false;
        }
        int flags = ESMountFlags.with(
                ESMountFlags.with(
                        ESMountFlags.with(
                                ESMountFlags.with(ESMountFlags.NONE, ESMountFlags.CONTROL, control),
                                ESMountFlags.HIDE_HOST_RENDER,
                                hideHostRender),
                        ESMountFlags.FIT_HOST,
                        fitHost),
                ESMountFlags.SUPPRESS_HOST_AI,
                suppressHostAi);
        IESEntity.of(wearer).addESMount(new ESMount(mountId, id, flags));
        return true;
    }

    @Override
    public String toString() {
        return "'" + id + "' " + prefab + " (" + ESMountFlags.describe(flags) + ")";
    }
}
