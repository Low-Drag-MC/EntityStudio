package com.lowdragmc.entitystudio.runtime.entity;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * One EntityStudio prefab carried by one entity — the unit {@link IESEntity} is a set of.
 *
 * <p>Distinct from {@code PrefabAttachment}, which mounts a prefab <i>inside</i> another prefab's
 * object tree. This one is a level up: it says a Minecraft entity, any entity, is additionally
 * wearing some EntityStudio content. Both exist because they answer different questions — a sword
 * on a hand is part of a character's own tree, a pair of wings on a pig is not part of anything the
 * pig has.
 *
 * <p><b>Only strings travel.</b> The prefab is a reference the client resolves against its own
 * library; a server that has no assets installed still replicates the mount perfectly (design doc
 * 16 §4.1), and a client missing the asset draws nothing rather than failing.
 *
 * @param id       stable name, and the key {@link IESEntity#removeESMount} takes. Two mounts with
 *                 one id are the same mount, so re-adding is an update rather than a duplicate.
 * @param prefab   reference to the prefab to instantiate
 * @param policy   how much of the host this takes over
 * @param attachTo name of the object in the <i>host's own</i> prefab to hang under, empty for the
 *                 entity origin. Only meaningful when the host already carries a prefab with that
 *                 object in it — a vanilla pig has no named bones for us to find.
 */
public record ESMount(String id, String prefab, ESMountPolicy policy, String attachTo) {

    public static final Codec<ESMount> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("id").forGetter(ESMount::id),
            Codec.STRING.fieldOf("prefab").forGetter(ESMount::prefab),
            // by name, so adding a policy or reordering the enum cannot silently repoint saved data
            Codec.STRING.optionalFieldOf("policy", ESMountPolicy.ADDITIVE.name())
                    .xmap(ESMount::policyOf, ESMountPolicy::name).forGetter(ESMount::policy),
            Codec.STRING.optionalFieldOf("attachTo", "").forGetter(ESMount::attachTo)
    ).apply(instance, ESMount::new));

    public static final StreamCodec<ByteBuf, ESMount> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, ESMount::id,
            ByteBufCodecs.STRING_UTF8, ESMount::prefab,
            ByteBufCodecs.STRING_UTF8.map(ESMount::policyOf, ESMountPolicy::name), ESMount::policy,
            ByteBufCodecs.STRING_UTF8, ESMount::attachTo,
            ESMount::new);

    public ESMount {
        if (id == null || id.isEmpty()) {
            throw new IllegalArgumentException("an ESMount needs an id — it is how it is removed again");
        }
        prefab = prefab == null ? "" : prefab;
        policy = policy == null ? ESMountPolicy.ADDITIVE : policy;
        attachTo = attachTo == null ? "" : attachTo;
    }

    public static ESMount of(String id, String prefab) {
        return new ESMount(id, prefab, ESMountPolicy.ADDITIVE, "");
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
