package com.lowdragmc.entitystudio.runtime.entity;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

/**
 * One EntityStudio prefab carried by one entity — the unit {@link IESEntity} is a set of.
 *
 * <p>A prefab nested <i>inside</i> another prefab is a different thing and is authored, not mounted:
 * it is an object carrying a {@code prefab_instance} component, so a sword on a hand is part of the
 * character's own tree. This is a level up — a Minecraft entity, any entity, additionally wearing
 * some EntityStudio content.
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
 * @param policy   how much of the host this takes over
 */
public record ESMount(String id, ResourceLocation prefab, ESMountPolicy policy) {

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
        return new ESMount(BODY, prefab, ESMountPolicy.MODIFY);
    }

    public static final Codec<ESMount> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("id").forGetter(ESMount::id),
            ResourceLocation.CODEC.fieldOf("prefab").forGetter(ESMount::prefab),
            // by name, so adding a policy or reordering the enum cannot silently repoint saved data
            Codec.STRING.optionalFieldOf("policy", ESMountPolicy.ADDITIVE.name())
                    .xmap(ESMount::policyOf, ESMountPolicy::name).forGetter(ESMount::policy)
    ).apply(instance, ESMount::new));

    public static final StreamCodec<ByteBuf, ESMount> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, ESMount::id,
            ResourceLocation.STREAM_CODEC, ESMount::prefab,
            ByteBufCodecs.STRING_UTF8.map(ESMount::policyOf, ESMountPolicy::name), ESMount::policy,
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
        policy = policy == null ? ESMountPolicy.ADDITIVE : policy;
    }

    public static ESMount of(String id, ResourceLocation prefab) {
        return new ESMount(id, prefab, ESMountPolicy.ADDITIVE);
    }

    /** An unknown policy name reads as {@link ESMountPolicy#ADDITIVE} — the harmless one. */
    private static ESMountPolicy policyOf(String name) {
        for (ESMountPolicy policy : ESMountPolicy.values()) {
            if (policy.name().equals(name)) {
                return policy;
            }
        }
        return ESMountPolicy.ADDITIVE;
    }
}
