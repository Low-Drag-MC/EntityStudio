package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.rpc.NetObjects;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * How target data crosses the wire — Unreal's table of every {@code FGameplayAbilityTargetData}
 * struct and each one's {@code NetSerialize} ({@code AbilitySystemGlobals.cpp:369–393};
 * {@code GameplayAbilityTargetTypes.cpp:195–340}): what a client aimed at, sent to the server.
 *
 * <p>A handle is a list of entries, each naming its type by id and carrying that type's own fields.
 * The three Unreal ships are registered here; a project adds its own with {@link #register} on both
 * sides, as Unreal's table is built from every struct either side has.
 *
 * <p>Bodies travel as entity ids and are looked up again on arrival: a body the receiver cannot find is left out, as
 * Unreal's weak pointers resolve to nothing. A volume and a place on a tree travel as
 * {@link com.lowdragmc.entitystudio.runtime.rpc.NetObjects} names them (both sides build the tree from the same
 * prefab). What Unreal never sends is not sent here either: the ability a location came from, and the attack a hit
 * came out of.
 *
 * <p>⚠️ No limit on a list of bodies. Unreal's {@code ActorArray} silently drops everything past the
 * 31st ({@code NetSerialization.h:618–653}) — a limit of its array serialiser, not a rule.
 */
public final class TargetDataTypes {

    /** How one kind of datum is written and read back. */
    public interface Codec<T extends TargetData> {
        void write(T data, CompoundTag out);

        /** Null when what it named cannot be found on this side — it is then left out of the handle. */
        @Nullable
        T read(CompoundTag in, Level level);
    }

    /** One registered kind. */
    public record Type<T extends TargetData>(String id, Class<T> dataClass, Codec<T> codec) {}

    private static final Map<String, Type<?>> BY_ID = new ConcurrentHashMap<>();
    private static final Map<Class<?>, Type<?>> BY_CLASS = new ConcurrentHashMap<>();

    public static final Type<TargetData.SingleTargetHit> SINGLE_TARGET_HIT =
            register("es:single_target_hit", TargetData.SingleTargetHit.class, new Codec<>() {
                @Override
                public void write(TargetData.SingleTargetHit data, CompoundTag out) {
                    writeHit(data.result(), out);
                }

                @Override
                public TargetData.SingleTargetHit read(CompoundTag in, Level level) {
                    return new TargetData.SingleTargetHit(readHit(in, level));
                }
            });

    public static final Type<TargetData.ActorArray> ACTOR_ARRAY =
            register("es:actor_array", TargetData.ActorArray.class, new Codec<>() {
                @Override
                public void write(TargetData.ActorArray data, CompoundTag out) {
                    if (data.source() != null) {
                        CompoundTag source = new CompoundTag();
                        writeLocation(data.source(), source);
                        out.put("source", source);
                    }
                    int[] ids = new int[data.bodies().size()];
                    for (int i = 0; i < ids.length; i++) {
                        ids[i] = data.bodies().get(i).getId();
                    }
                    out.putIntArray("bodies", ids);
                }

                @Override
                public TargetData.ActorArray read(CompoundTag in, Level level) {
                    TargetingLocation source = in.contains("source", Tag.TAG_COMPOUND)
                            ? readLocation(in.getCompound("source"), level)
                            : null;
                    List<Entity> bodies = new ArrayList<>();
                    for (int id : in.getIntArray("bodies")) {
                        Entity body = level.getEntity(id);
                        if (body != null) {
                            bodies.add(body);
                        }
                    }
                    return new TargetData.ActorArray(source, bodies);
                }
            });

    public static final Type<TargetData.LocationInfo> LOCATION_INFO =
            register("es:location_info", TargetData.LocationInfo.class, new Codec<>() {
                @Override
                public void write(TargetData.LocationInfo data, CompoundTag out) {
                    CompoundTag source = new CompoundTag();
                    writeLocation(data.source(), source);
                    out.put("source", source);
                    CompoundTag target = new CompoundTag();
                    writeLocation(data.target(), target);
                    out.put("target", target);
                }

                @Override
                public TargetData.LocationInfo read(CompoundTag in, Level level) {
                    return new TargetData.LocationInfo(
                            readLocation(in.getCompound("source"), level),
                            readLocation(in.getCompound("target"), level));
                }
            });

    private TargetDataTypes() {}

    /**
     * Adds a kind of target datum that can travel. Both sides must register it, and before the first
     * one is sent — at mod setup, as every other registry here.
     */
    public static synchronized <T extends TargetData> Type<T> register(String id, Class<T> dataClass, Codec<T> codec) {
        if (BY_ID.containsKey(id)) {
            throw new IllegalStateException("target data type '" + id + "' is registered twice");
        }
        Type<T> type = new Type<>(id, dataClass, codec);
        BY_ID.put(id, type);
        BY_CLASS.put(dataClass, type);
        return type;
    }

    /** A handle as what travels. An entry whose kind was never registered is left out, and said so. */
    public static CompoundTag write(TargetDataHandle handle) {
        CompoundTag out = new CompoundTag();
        ListTag entries = new ListTag();
        for (TargetData data : handle.entries()) {
            Type<?> type = BY_CLASS.get(data.getClass());
            if (type == null) {
                WarnOnce.warn(
                        "target-data-type-" + data.getClass().getName(),
                        "target data of kind {} has no registered wire form, so it cannot travel — "
                                + "register it with TargetDataTypes.register",
                        data.getClass().getName());
                continue;
            }
            CompoundTag entry = new CompoundTag();
            entry.putString("type", type.id());
            writeAs(type, data, entry);
            entries.add(entry);
        }
        out.put("entries", entries);
        return out;
    }

    /** The handle {@link #write} made, with its bodies looked up on this side. */
    public static TargetDataHandle read(CompoundTag in, Level level) {
        ListTag entries = in.getList("entries", Tag.TAG_COMPOUND);
        List<TargetData> out = new ArrayList<>(entries.size());
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag entry = entries.getCompound(i);
            Type<?> type = BY_ID.get(entry.getString("type"));
            if (type == null) {
                WarnOnce.warn(
                        "target-data-id-" + entry.getString("type"),
                        "target data of kind '{}' arrived, and this side has not registered it",
                        entry.getString("type"));
                continue;
            }
            TargetData data = type.codec().read(entry, level);
            if (data != null) {
                out.add(data);
            }
        }
        return TargetDataHandle.of(out);
    }

    @SuppressWarnings("unchecked")
    private static <T extends TargetData> void writeAs(Type<T> type, TargetData data, CompoundTag out) {
        type.codec().write((T) data, out);
    }

    // ---- the pieces every kind is made of ----

    /**
     * A hit as Unreal's {@code FHitResult::NetSerialize} sends one: the body and the volume it met — that very
     * component, as {@link NetObjects} names it — the block, and every number.
     */
    public static void writeHit(HitResult hit, CompoundTag out) {
        if (hit.entity() != null) {
            out.putInt("entity", hit.entity().getId());
            CompoundTag volume = NetObjects.write(hit.volume());
            if (volume != null) {
                out.put("volume", volume);
            }
        }
        if (hit.blockPos() != null) {
            out.putLong("block", hit.blockPos().asLong());
        }
        // a crate by its number on the network, as Unreal sends a physics actor by its own; one nobody else has is
        // sent as only where it was met
        if (hit.physicsBody() != null && hit.physicsBody().networkId() >= 0) {
            out.putInt("physicsBody", hit.physicsBody().networkId());
        }
        if (hit.face() != null) {
            out.putByte("face", (byte) hit.face().get3DDataValue());
        }
        out.putString("objectType", hit.objectType());
        writeVec(out, "location", hit.location());
        writeVec(out, "impactPoint", hit.impactPoint());
        writeVecf(out, "normal", hit.normal());
        writeVecf(out, "impactNormal", hit.impactNormal());
        out.putFloat("time", hit.time());
        out.putDouble("distance", hit.distance());
        writeVec(out, "traceStart", hit.traceStart());
        writeVec(out, "traceEnd", hit.traceEnd());
        out.putBoolean("blocking", hit.blocking());
        out.putBoolean("startPenetrating", hit.startPenetrating());
    }

    public static HitResult readHit(CompoundTag in, Level level) {
        Entity entity = in.contains("entity", Tag.TAG_INT) ? level.getEntity(in.getInt("entity")) : null;
        ColliderComponent volume = entity != null
                        && in.contains("volume", Tag.TAG_COMPOUND)
                        && NetObjects.read(in.getCompound("volume"), level) instanceof ColliderComponent found
                ? found
                : null;
        return new HitResult(
                entity,
                volume,
                in.contains("block", Tag.TAG_LONG) ? BlockPos.of(in.getLong("block")) : null,
                in.contains("face", Tag.TAG_BYTE) ? Direction.from3DDataValue(in.getByte("face")) : null,
                in.getString("objectType"),
                readVec(in, "location"),
                readVec(in, "impactPoint"),
                readVecf(in, "normal"),
                readVecf(in, "impactNormal"),
                in.getFloat("time"),
                in.getDouble("distance"),
                readVec(in, "traceStart"),
                readVec(in, "traceEnd"),
                in.getBoolean("blocking"),
                in.getBoolean("startPenetrating"),
                null,
                in.contains("physicsBody", Tag.TAG_INT)
                        ? com.lowdragmc.entitystudio.runtime.physics.PhysicsBody.byNetworkId(
                                level, in.getInt("physicsBody"))
                        : null);
    }

    /**
     * A place, as Unreal's {@code FGameplayAbilityTargetingLocationInfo::NetSerialize} sends one —
     * only what its kind reads, and so evaluated again on the receiver against its own copy of the body.
     */
    public static void writeLocation(TargetingLocation location, CompoundTag out) {
        if (location.kind() == TargetingLocation.Kind.OBJECT
                && location.object() != null
                && location.object().tree() != null
                && location.object().tree().host() == null) {
            // an object of a tree with no entity under it has nothing the receiver could find it by: the place it
            // is now, as a literal one
            location = TargetingLocation.literal(location.location(), location.rotation());
        }
        out.putByte("kind", (byte) location.kind().ordinal());
        switch (location.kind()) {
            case LITERAL -> {
                writeVec(out, "position", location.literalPosition());
                Quaternionf rotation = location.literalRotation();
                out.put("rotation", new IntArrayTag(new int[] {
                    Float.floatToIntBits(rotation.x),
                    Float.floatToIntBits(rotation.y),
                    Float.floatToIntBits(rotation.z),
                    Float.floatToIntBits(rotation.w)
                }));
            }
            case ACTOR ->
                out.putInt(
                        "entity",
                        location.actor() == null ? 0 : location.actor().getId());
            case OBJECT -> {
                // the mount as well as the id: one prefab mounted twice has the same ids in both
                CompoundTag object = NetObjects.write(location.object());
                if (object != null) {
                    out.put("object", object);
                }
            }
        }
    }

    public static TargetingLocation readLocation(CompoundTag in, Level level) {
        TargetingLocation.Kind[] kinds = TargetingLocation.Kind.values();
        int ordinal = in.getByte("kind");
        TargetingLocation.Kind kind =
                ordinal >= 0 && ordinal < kinds.length ? kinds[ordinal] : TargetingLocation.Kind.LITERAL;
        return switch (kind) {
            case LITERAL -> {
                int[] bits = in.getIntArray("rotation");
                Quaternionf rotation = bits.length == 4
                        ? new Quaternionf(
                                Float.intBitsToFloat(bits[0]),
                                Float.intBitsToFloat(bits[1]),
                                Float.intBitsToFloat(bits[2]),
                                Float.intBitsToFloat(bits[3]))
                        : new Quaternionf();
                yield TargetingLocation.literal(readVec(in, "position"), rotation);
            }
            case ACTOR -> {
                Entity actor = level.getEntity(in.getInt("entity"));
                yield actor == null ? TargetingLocation.literal(Vec3.ZERO) : TargetingLocation.of(actor);
            }
            case OBJECT -> {
                ESObject object = in.contains("object", Tag.TAG_COMPOUND)
                                && NetObjects.read(in.getCompound("object"), level) instanceof ESObject found
                        ? found
                        : null;
                yield object == null ? TargetingLocation.literal(Vec3.ZERO) : TargetingLocation.of(object);
            }
        };
    }

    private static void writeVec(CompoundTag out, String key, Vec3 value) {
        out.putDouble(key + "X", value.x);
        out.putDouble(key + "Y", value.y);
        out.putDouble(key + "Z", value.z);
    }

    private static Vec3 readVec(CompoundTag in, String key) {
        return new Vec3(in.getDouble(key + "X"), in.getDouble(key + "Y"), in.getDouble(key + "Z"));
    }

    private static void writeVecf(CompoundTag out, String key, Vector3f value) {
        out.putFloat(key + "X", value.x);
        out.putFloat(key + "Y", value.y);
        out.putFloat(key + "Z", value.z);
    }

    private static Vector3f readVecf(CompoundTag in, String key) {
        return new Vector3f(in.getFloat(key + "X"), in.getFloat(key + "Y"), in.getFloat(key + "Z"));
    }
}
