package com.lowdragmc.entitystudio.runtime.rpc;

import com.lowdragmc.entitystudio.core.rpc.RpcArgType;
import com.lowdragmc.entitystudio.core.rpc.RpcArgTypes;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.member.PinTypes;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.math.HDRColor;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

/**
 * The argument types that know about <b>this</b> game's object model, registered from
 * {@code runtime} because {@code core} does not know it — the same split
 * {@code EsVarTypes} makes for the animation graph's reference type.
 *
 * <h2>⚠️ A reference resolves against the RECEIVER's own tree</h2>
 *
 * <p>{@link ESObjectRef} / {@link ESComponentRef} ids are the same in every copy of a prefab, so they
 * mean "this place in <b>your</b> copy". To name an object of another entity, send its {@link #ENTITY} too.
 *
 * <p>{@link #ENTITY} itself is an id, resolved on arrival in the receiver's level. An entity that
 * has since died, or one the receiving client cannot see, arrives as null — which a handler has to
 * expect, the way every other reference in this codebase does.
 */
public final class EsRpcArgTypes {

    /** An entity, by network id — resolved in the receiver's own level, null when it is not there. */
    public static final RpcArgType ENTITY = RpcArgTypes.register(
            "entity",
            EntityRef.class,
            EntityRef.NONE,
            null,
            value -> value instanceof net.minecraft.world.entity.Entity entity ? new EntityRef(entity.getId()) : null,
            (out, value) -> out.varInt(((EntityRef) value).id()),
            in -> new EntityRef(in.varInt()));

    /**
     * An object of a prefab tree, by the uuid it has in <b>the receiver's</b> copy. Travels in the
     * form it is saved in — these are mutable objects with one authored representation each, and a
     * second one on the wire would be a second thing to keep in step for no gain.
     */
    public static final RpcArgType OBJECT_REF = RpcArgTypes.register(
            "object_ref",
            ESObjectRef.class,
            new ESObjectRef(),
            value -> new ESObjectRef(),
            EsRpcArgTypes::asObjectRef,
            (out, value) -> out.utf(((ESObjectRef) value).serialize().getAsString()),
            in -> ESObjectRef.deserialize(in.utf()));

    /** One component of one object, by the same rule: the object's uuid and the component's own id. */
    public static final RpcArgType COMPONENT_REF = RpcArgTypes.register(
            "component_ref",
            ESComponentRef.class,
            new ESComponentRef(),
            value -> new ESComponentRef(),
            EsRpcArgTypes::asComponentRef,
            (out, value) -> {
                ESComponentRef ref = (ESComponentRef) value;
                out.utf(ref.object() == null ? "" : ref.object().toString());
                out.utf(ref.component() == null ? "" : ref.component().toString());
            },
            in -> {
                String object = in.utf();
                String component = in.utf();
                if (object.isEmpty() || component.isEmpty()) {
                    return new ESComponentRef();
                }
                // lenient: this runs in the packet handler, where a malformed id must not throw
                CompoundTag tag = new CompoundTag();
                try {
                    // the same keys its own serialize() writes, so one reader serves both
                    tag.putUUID("object", UUID.fromString(object));
                    tag.putUUID("component", UUID.fromString(component));
                } catch (IllegalArgumentException malformed) {
                    return new ESComponentRef();
                }
                return ESComponentRef.deserialize(tag);
            });

    /**
     * A colour — the script's colour pin (doc 49), sent as the {@code HDRColor} it is: four channels and an intensity.
     * Four floats or an ARGB int handed in are taken as one.
     */
    public static final RpcArgType COLOR = RpcArgTypes.register(
            "color",
            HDRColor.class,
            new HDRColor(0f, 0f, 0f, 0f, 1f),
            value -> new HDRColor((HDRColor) value),
            PinTypes::colorOf,
            (out, value) -> {
                HDRColor color = (HDRColor) value;
                out.f32(color.getR());
                out.f32(color.getG());
                out.f32(color.getB());
                out.f32(color.getA());
                out.f32(color.getIntensity());
            },
            in -> new HDRColor(in.f32(), in.f32(), in.f32(), in.f32(), in.f32()));

    /** A block position — three varints, which is what every other block address in the game is. */
    public static final RpcArgType BLOCK_POS = RpcArgTypes.register(
            "block_pos",
            BlockPos.class,
            BlockPos.ZERO,
            null,
            null,
            (out, value) -> {
                BlockPos pos = (BlockPos) value;
                out.varInt(pos.getX());
                out.varInt(pos.getY());
                out.varInt(pos.getZ());
            },
            in -> new BlockPos(in.varInt(), in.varInt(), in.varInt()));

    /**
     * ⚠️ <b>The three whose pin is not what they travel as, declared beside the registration.</b>
     *
     * <p>An author wires an {@code Entity}, an {@link ESObject} and an {@link ESComponent}; the wire
     * carries an id, a uuid and a slot. The outbound half of that pair is each type's own
     * {@code coerce} above; this is the other two halves — what pin the parameter row offers, and
     * what the address becomes when it lands. See {@link RpcArgPins} for why all three belong in one
     * place.
     */
    static {
        RpcArgPins.declare(
                ENTITY, KGTypeHandles.ENTITY, (carrier, side) -> ((EntityRef) carrier).resolve(side.level()));
        RpcArgPins.declare(OBJECT_REF, EsScriptTypeHandles.OBJECT, (carrier, side) -> ((ESObjectRef) carrier)
                .resolve(side.receiverRoot()));
        RpcArgPins.declare(COMPONENT_REF, EsScriptTypeHandles.COMPONENT, (carrier, side) -> ((ESComponentRef) carrier)
                .resolve(side.receiverRoot()));
    }

    private EsRpcArgTypes() {}

    /** Registers them. Called from common setup — see {@link RpcArgTypes} for why not from a class load. */
    public static void bootstrap() {}

    /**
     * <b>What an author has in hand becomes what travels.</b> A blueprint pin of this type is an
     * {@link ESObject} — the thing Get Owner and Get Object hand out — and the reference is how it
     * crosses; a script never sees an {@code ESObjectRef} at either end (see
     * {@link RpcArgPins} for the arrival side, declared in this class's static block).
     *
     * <p>⚠️ Done as the type's own {@code coerce} rather than in the call node, so that <b>every</b>
     * way of making the call converts the same way: the three call nodes, a Java {@code callRpc},
     * and whatever calls one next. A conversion that lives in one caller is a conversion the next
     * caller does not do.
     *
     * <p>The string arm is the saved form — an {@code ESObjectRef} that arrived as text, which is
     * how a constant on the pin is stored.
     */
    @org.jetbrains.annotations.Nullable
    private static Object asObjectRef(Object value) {
        if (value instanceof ESObject object) {
            return new ESObjectRef(object);
        }
        return value instanceof String s ? ESObjectRef.deserialize(s) : null;
    }

    /** The same for a component pin; see {@link #asObjectRef}. */
    @org.jetbrains.annotations.Nullable
    private static Object asComponentRef(Object value) {
        return value instanceof ESComponent component ? new ESComponentRef(component) : null;
    }

    /**
     * An entity as it travels: its network id, resolved by the handler against the level it arrived
     * in. Not the entity itself — an {@code Entity} is one side's live object, and a handler that
     * was handed one would be holding the sender's.
     */
    public record EntityRef(int id) {

        public static final EntityRef NONE = new EntityRef(-1);

        /** The entity this names in {@code level}, or null: it may be gone, or never have been sent. */
        @org.jetbrains.annotations.Nullable
        public net.minecraft.world.entity.Entity resolve(
                @org.jetbrains.annotations.Nullable net.minecraft.world.level.Level level) {
            return level == null || id < 0 ? null : level.getEntity(id);
        }
    }
}
