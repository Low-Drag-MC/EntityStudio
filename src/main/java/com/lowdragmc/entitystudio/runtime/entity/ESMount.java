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
@ScriptClass(category = "es_script")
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
                    Codec.STRING
                            .listOf()
                            .optionalFieldOf("flags", List.of())
                            .xmap(ESMountFlags::fromNames, ESMountFlags::toNames)
                            .forGetter(ESMount::flags))
            .apply(instance, ESMount::new));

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
            ByteBufCodecs.STRING_UTF8,
            ESMount::id,
            ResourceLocation.STREAM_CODEC,
            ESMount::prefab,
            ByteBufCodecs.VAR_INT,
            ESMount::flags,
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

    /**
     * Puts a prefab on an entity, worn under a mount id — a player, a mob, a body with a body of its own already. What
     * {@code /es mount} does, from a script: the prefab's tree rides the entity, drawn and ticked with it. Unreal has no
     * one function for it; its nearest is spawning an actor and attaching it, and a mount is both at once.
     *
     * <p>⚠️ The server's: a mount is sent to every player who sees the entity, and one put on from a client would be
     * overwritten by the next word from the server. The same prefab under an id it is already worn as changes nothing —
     * its tree is kept, and whatever it is counting goes on; another prefab under that id replaces it.
     *
     * @param wearer         who wears it
     * @param mountId        which mount: one entity wears one prefab under each id. Destroy Prefab on the prefab takes
     *                       it off again
     * @param prefab         the prefab to wear
     * @param control        it moves and turns the body — a mover or a controller on it drives what wears it
     * @param hideHostRender the body's own model is not drawn under it — a skin rather than something worn over one
     * @param fitHost        scaled to the body's size, as a skin fitted to whoever wears it
     * @return whether it was put on — false on a client, or with no body, prefab or id
     */
    @ScriptCallable(keywords = {"attach", "wear"})
    public static boolean mountPrefab(
            @ScriptPin(defaultToSelf = true) @Nullable Entity wearer,
            String mountId,
            @ScriptPin(kind = "asset:" + ESAssetKinds.PREFAB_ID) String prefab,
            boolean control,
            boolean hideHostRender,
            boolean fitHost) {
        ResourceLocation id = prefab == null || prefab.isEmpty() ? null : ResourceLocation.tryParse(prefab);
        if (wearer == null || id == null || mountId == null || mountId.isEmpty()) {
            WarnOnce.warn(
                    "mount-prefab-missing:" + prefab + ":" + mountId,
                    "[es] Mount Prefab had no {} to mount",
                    wearer == null ? "body" : id == null ? "prefab" : "id");
            return false;
        }
        // the wearer's side, not the script's: a prefab a client put in its own level by itself is its own authority,
        // and a mount it put on a body would be undone by the next word from the server
        if (wearer.level().isClientSide()) {
            WarnOnce.warn(
                    "mount-prefab-client:" + id,
                    "[es] Mount Prefab ran on a client for {}: a mount is the "
                            + "server's to put on — gate it on Has Authority",
                    id);
            return false;
        }
        int flags = ESMountFlags.with(
                ESMountFlags.with(
                        ESMountFlags.with(ESMountFlags.NONE, ESMountFlags.CONTROL, control),
                        ESMountFlags.HIDE_HOST_RENDER,
                        hideHostRender),
                ESMountFlags.FIT_HOST,
                fitHost);
        IESEntity.of(wearer).addESMount(new ESMount(mountId, id, flags));
        return true;
    }

    @Override
    public String toString() {
        return "'" + id + "' " + prefab + " (" + ESMountFlags.describe(flags) + ")";
    }
}
