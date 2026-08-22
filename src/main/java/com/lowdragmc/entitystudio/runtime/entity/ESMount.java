package com.lowdragmc.entitystudio.runtime.entity;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * One EntityStudio prefab carried by one entity — the unit {@link IESEntity} is a set of.
 *
 * <p>A prefab nested <i>inside</i> another prefab is a different thing and is authored, not mounted:
 * it is an object carrying a {@code prefab_instance} component, so a sword on a hand is part of the
 * character's own tree. This is a level up — a Minecraft entity, any entity, additionally wearing
 * some EntityStudio content.
 *
 * <p><b>Only strings travel.</b> The prefab is a reference the client resolves against its own
 * library; a server that has no assets installed still replicates the mount perfectly (design doc
 * 16 §4.1), and a client missing the asset draws nothing rather than failing.
 *
 * @param id       stable name, and the key {@link IESEntity#removeESMount} takes. Two mounts with
 *                 one id are the same mount, so re-adding is an update rather than a duplicate.
 * @param prefab   reference to the prefab to instantiate
 * @param policy   how much of the host this takes over
 */
public record ESMount(String id, String prefab, ESMountPolicy policy) {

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
    public static ESMount body(String prefab) {
        return new ESMount(BODY, prefab, ESMountPolicy.MODIFY);
    }

    public static final Codec<ESMount> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("id").forGetter(ESMount::id),
            Codec.STRING.fieldOf("prefab").forGetter(ESMount::prefab),
            // by name, so adding a policy or reordering the enum cannot silently repoint saved data
            Codec.STRING.optionalFieldOf("policy", ESMountPolicy.ADDITIVE.name())
                    .xmap(ESMount::policyOf, ESMountPolicy::name).forGetter(ESMount::policy)
    ).apply(instance, ESMount::new));

    public static final StreamCodec<ByteBuf, ESMount> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, ESMount::id,
            ByteBufCodecs.STRING_UTF8, ESMount::prefab,
            ByteBufCodecs.STRING_UTF8.map(ESMount::policyOf, ESMountPolicy::name), ESMount::policy,
            ESMount::new);

    public ESMount {
        if (id == null || id.isEmpty()) {
            throw new IllegalArgumentException("an ESMount needs an id — it is how it is removed again");
        }
        prefab = prefab == null ? "" : prefab;
        policy = policy == null ? ESMountPolicy.ADDITIVE : policy;
    }

    public static ESMount of(String id, String prefab) {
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
