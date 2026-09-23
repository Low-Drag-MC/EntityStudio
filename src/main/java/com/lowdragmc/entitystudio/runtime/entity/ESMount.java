package com.lowdragmc.entitystudio.runtime.entity;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * One EntityStudio prefab carried by one entity — the unit {@link IESEntity} is a set of.
 *
 * <p>A prefab nested <i>inside</i> another prefab is a different thing and is authored, not mounted:
 * the prefab that contains it saves it as a record and places it when read (doc 42), so a sword on a
 * hand is part of the character's own tree. This is a level up — a Minecraft entity, any entity,
 * additionally wearing some EntityStudio content.
 *
 * <p><b>Only a name travels.</b> The prefab is a {@link ResourceLocation} each side resolves
 * against its own library; a server that has no assets installed still replicates the mount
 * perfectly (design doc 16 §4.1), and a client missing the asset draws nothing rather than failing.
 *
 * <p>A {@code ResourceLocation} and not a string, and the difference is not cosmetic: what used to
 * travel here was {@code file(./ldlib2/assets/entitystudio/prefabs/Character.esprefab)} — an
 * <b>absolute filesystem path</b>, produced by the editor's resource browser, in a packet. It
 * worked because single-player is one game directory. See {@code PrefabLoader}.
 *
 * @param id       stable name, and the key {@link IESEntity#removeESMount} takes. Two mounts with
 *                 one id are the same mount, so re-adding is an update rather than a duplicate.
 * @param prefab   which prefab to instantiate — see {@code PrefabLoader} for where it lives
 * @param flags    what this prefab may do to the host — see {@link ESMountFlags}
 */
public record ESMount(String id, ResourceLocation prefab, int flags) {

    /**
     * The mount id for a prefab that <b>is</b> the entity rather than something hung on it.
     *
     * <p>{@code StudioEntity} had a {@code prefabRef} field of its own for this, replicated
     * separately and turned into a tree by a separate table that only existed on the client. So an
     * entity's "own" prefab and a prefab "attached to" it were two mechanisms with two lifetimes,
     * and the server had the second one only. There is one now, and this is what the first is called.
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

    /**
     * <b>Persisted by name, one bit per entry.</b>
     *
     * <p>{@code ["control", "hide_host_render"]} rather than {@code 3}: a save file and a hand-edited
     * NBT are read by people, and a number there is a number nobody can check. Absent means
     * {@link ESMountFlags#NONE}, which is the quiet case — see {@link ESMountFlags}.
     *
     * <p>Individual bits and never a preset name, so that adding a preset cannot change what an
     * existing file means. {@code ESMountFlags.toNames} enforces that end.
     */
    public static final Codec<ESMount> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("id").forGetter(ESMount::id),
            ResourceLocation.CODEC.fieldOf("prefab").forGetter(ESMount::prefab),
            Codec.STRING.listOf().optionalFieldOf("flags", List.of())
                    .xmap(ESMountFlags::fromNames, ESMountFlags::toNames).forGetter(ESMount::flags)
    ).apply(instance, ESMount::new));

    /**
     * <b>Sent as one byte.</b>
     *
     * <p>The opposite trade from {@link #CODEC} and for the opposite reason: this crosses the wire
     * once per mount per tracking player, nobody reads it, and the names would cost around twenty
     * bytes to say what a byte says. Both forms go through {@link ESMountFlags} so the meaning is
     * defined in exactly one place.
     *
     * <p><b>A varint rather than a byte</b>, and the difference is free: everything below
     * {@code 128} costs one byte either way, which is every flag this mod defines. What it buys is
     * that {@link ESMountFlags#CUSTOM_0} is not a lie — a byte would have offered third parties an
     * extension point and then <b>silently truncated</b> anything they put in it, which is a worse
     * outcome than not offering one. The unit test pins the arithmetic.
     */
    public static final StreamCodec<ByteBuf, ESMount> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, ESMount::id,
            ResourceLocation.STREAM_CODEC, ESMount::prefab,
            ByteBufCodecs.VAR_INT, ESMount::flags,
            ESMount::new);

    public ESMount {
        if (id == null || id.isEmpty()) {
            throw new IllegalArgumentException("an ESMount needs an id — it is how it is removed again");
        }
        if (prefab == null) {
            // there is no empty ResourceLocation, and a mount naming no prefab is not a degraded
            // mount — it is one that could never do anything. It used to be allowed as "" and the
            // symptom was a tree that never built, which reads as a missing asset
            throw new IllegalArgumentException("an ESMount needs a prefab to instantiate");
        }
    }

    /** Drawn on top of the host, touching nothing — {@link ESMountFlags#ADDITIVE}. */
    public static ESMount of(String id, ResourceLocation prefab) {
        return new ESMount(id, prefab, ESMountFlags.ADDITIVE);
    }

    @Override
    public String toString() {
        return "'" + id + "' " + prefab + " (" + ESMountFlags.describe(flags) + ")";
    }
}
