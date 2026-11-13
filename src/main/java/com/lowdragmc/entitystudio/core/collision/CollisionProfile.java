package com.lowdragmc.entitystudio.core.collision;

/**
 * A collision profile: a named bundle of the three things a volume's collision is made of — whether it takes part,
 * what it is, and what it does about everything else (doc 41 §3.3). Unreal's {@code FCollisionResponseTemplate}, which
 * its Details panel, and ours, calls Collision Presets.
 *
 * <p>Not an identity: that is {@link #objectType()}, and two profiles can share one — {@code HurtBox} and
 * {@code Shield} are both {@code es:hurt} and differ only in what they do about an attack. A volume picks a profile
 * and its three fields follow it; editing any of them makes the volume {@code Custom}.
 *
 * @param id          {@code namespace:path}, e.g. {@code es:hurt_box}
 * @param enabled     what a volume on this profile starts as
 * @param objectType  the object channel a volume on this profile is
 * @param responses   what it does about every channel
 * @param description one line an author sees next to the dropdown; a lang key or plain text
 */
public record CollisionProfile(
        String id, CollisionEnabled enabled, String objectType, ResponseTable responses, String description) {

    public CollisionProfile {
        id = id == null ? "" : id;
        enabled = enabled == null ? CollisionEnabled.QUERY_ONLY : enabled;
        objectType = objectType == null ? "" : objectType;
        responses = responses == null ? ResponseTable.DEFAULTS : responses;
        description = description == null ? "" : description;
    }
}
