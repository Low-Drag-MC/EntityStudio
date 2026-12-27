package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.TagWire;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.combat.KeptHit;
import com.lowdragmc.entitystudio.runtime.rpc.NetObjects;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * A gameplay event as it crosses the wire — what Unreal's
 * {@code ServerTryActivateAbilityWithEventData} and {@code ClientActivateAbilitySucceedWithEventData}
 * carry ({@code FGameplayEventData}'s replicated properties): the tag, the two bodies, the magnitude,
 * both tag sets, the context and the target data.
 *
 * <p>Bodies travel as ids and are looked up again on arrival. The two optional objects and the context's
 * source object travel as whatever {@link NetObjects} can find again on the other side — Unreal sends a
 * {@code UObject} only when it has a network address — and anything else arrives as nothing.
 */
public final class GameplayEventWire {

    private GameplayEventWire() {}

    public static CompoundTag write(GameplayEventData event, @Nullable Level level) {
        CompoundTag out = new CompoundTag();
        out.putString("tag", event.tag().name());
        putEntity(out, "instigator", event.instigator());
        putEntity(out, "target", event.target());
        out.putFloat("magnitude", event.magnitude());
        out.put("instigatorTags", names(event.instigatorTags()));
        out.put("targetTags", names(event.targetTags()));
        out.put("context", writeContext(event.context(), level));
        if (!event.targetData().isEmpty()) {
            out.put("targetData", TargetDataTypes.write(event.targetData()));
        }
        putObject(out, "optional", event.optionalObject());
        putObject(out, "optional2", event.optionalObject2());
        return out;
    }

    /**
     * An event that may not be there — what an activation request carries, Unreal's two RPCs
     * ({@code ServerTryActivateAbility} and {@code …WithEventData}) folded into one: an empty compound
     * is "no event".
     */
    public static CompoundTag writeOptional(@Nullable GameplayEventData event, @Nullable Level level) {
        return event == null ? new CompoundTag() : write(event, level);
    }

    /** The other half of {@link #writeOptional}: null for the empty compound. */
    @Nullable
    public static GameplayEventData readOptional(CompoundTag in, Level level) {
        return in.isEmpty() ? null : read(in, level);
    }

    public static GameplayEventData read(CompoundTag in, Level level) {
        return new GameplayEventData(
                tag(in.getString("tag")),
                entity(in, "instigator", level),
                entity(in, "target", level),
                in.getFloat("magnitude"),
                tags(in.getList("instigatorTags", Tag.TAG_STRING)),
                tags(in.getList("targetTags", Tag.TAG_STRING)),
                readContext(in.getCompound("context"), level),
                in.contains("targetData", Tag.TAG_COMPOUND)
                        ? TargetDataTypes.read(in.getCompound("targetData"), level)
                        : TargetDataHandle.EMPTY,
                object(in, "optional", level),
                object(in, "optional2", level));
    }

    /**
     * Unreal's {@code FGameplayEffectContext::NetSerialize} — the source object too when it can cross
     * ({@code bReplicateSourceObject}; here {@link NetObjects}).
     */
    public static CompoundTag writeContext(EffectContext context, @Nullable Level level) {
        CompoundTag out = new CompoundTag();
        out.putInt("instigator", context.instigatorId());
        out.putInt("causer", context.causerId());
        out.putString("ability", context.abilityId());
        out.putInt("level", context.abilityLevel());
        if (context.hit() != null) {
            CompoundTag hit = new CompoundTag();
            TargetDataTypes.writeHit(context.hit().result(level), hit);
            out.put("hit", hit);
        }
        if (context.origin() != null) {
            out.putDouble("originX", context.origin().x);
            out.putDouble("originY", context.origin().y);
            out.putDouble("originZ", context.origin().z);
        }
        out.putIntArray(
                "actors",
                context.actorIds().stream().mapToInt(Integer::intValue).toArray());
        CompoundTag source = NetObjects.write(context.sourceObject());
        if (source != null) {
            out.put("source", source);
        }
        return out;
    }

    public static EffectContext readContext(CompoundTag in, Level level) {
        KeptHit hit = in.contains("hit", Tag.TAG_COMPOUND)
                ? KeptHit.of(TargetDataTypes.readHit(in.getCompound("hit"), level))
                : null;
        Vec3 origin = in.contains("originX", Tag.TAG_DOUBLE)
                ? new Vec3(in.getDouble("originX"), in.getDouble("originY"), in.getDouble("originZ"))
                : null;
        List<Integer> actors = new ArrayList<>();
        for (int id : in.getIntArray("actors")) {
            actors.add(id);
        }
        Object source =
                in.contains("source", Tag.TAG_COMPOUND) ? NetObjects.read(in.getCompound("source"), level) : null;
        return new EffectContext(
                in.getInt("instigator"),
                in.getInt("causer"),
                in.getString("ability"),
                Math.max(1, in.getInt("level")),
                hit,
                origin,
                actors,
                source == null ? null : new java.lang.ref.WeakReference<>(source));
    }

    private static void putEntity(CompoundTag out, String key, @Nullable Entity entity) {
        if (entity != null) {
            out.putInt(key, entity.getId());
        }
    }

    @Nullable
    private static Entity entity(CompoundTag in, String key, Level level) {
        return in.contains(key, Tag.TAG_INT) ? Body.byId(level, in.getInt(key)) : null;
    }

    private static void putObject(CompoundTag out, String key, @Nullable Object object) {
        CompoundTag written = NetObjects.write(object);
        if (written != null) {
            out.put(key, written);
        }
    }

    @Nullable
    private static Object object(CompoundTag in, String key, Level level) {
        return in.contains(key, Tag.TAG_COMPOUND) ? NetObjects.read(in.getCompound(key), level) : null;
    }

    /**
     * A tag set from the authority to its clients, each tag as {@link TagWire} sends one — by its place in the network
     * table, by name only when it has none. What a cue carries with every hit: the applier's tags alone run to a dozen
     * or two, which by name is half a kilobyte. Nothing is put for an empty set.
     */
    public static void putTags(CompoundTag out, String key, GameplayTagContainer tags) {
        if (tags.isEmpty()) {
            return;
        }
        ESStateBytes bytes = new ESStateBytes(tags.size() * 2 + 1);
        TagWire.write(bytes, tags);
        out.putByteArray(key, bytes.toByteArray());
    }

    /** The other half of {@link #putTags}: a set of its own, or the shared empty one when none was put. */
    public static GameplayTagContainer getTags(CompoundTag in, String key) {
        if (!in.contains(key, Tag.TAG_BYTE_ARRAY)) {
            return GameplayTagContainer.EMPTY;
        }
        GameplayTagContainer tags = new GameplayTagContainer();
        TagWire.read(ESStateBytes.reading(in.getByteArray(key)), tags);
        return tags;
    }

    private static ListTag names(GameplayTagContainer tags) {
        ListTag out = new ListTag();
        for (GameplayTag tag : tags.explicit()) {
            out.add(StringTag.valueOf(tag.name()));
        }
        return out;
    }

    /** A client may have written it: a name that is not a tag is no tag, not a thrown handler. */
    private static GameplayTag tag(String name) {
        GameplayTag tag = GameplayTag.tryOf(name);
        return tag == null ? GameplayTag.NONE : tag;
    }

    private static GameplayTagContainer tags(ListTag names) {
        List<GameplayTag> out = new ArrayList<>(names.size());
        for (int i = 0; i < names.size(); i++) {
            out.add(tag(names.getString(i)));
        }
        return out.isEmpty() ? GameplayTagContainer.EMPTY : GameplayTagContainer.of(out);
    }
}
