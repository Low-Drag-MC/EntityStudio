package com.lowdragmc.entitystudio.runtime.rpc;

import com.lowdragmc.entitystudio.core.rpc.RpcArgType;
import com.lowdragmc.entitystudio.core.rpc.RpcArgTypes;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import java.util.UUID;

/**
 * The argument types that know about <b>this</b> game's object model, registered from
 * {@code runtime} because {@code core} does not know it — the same split
 * {@code EsVarTypes} makes for the animation graph's reference type.
 *
 * <h2>⚠️ A reference resolves against the RECEIVER's own tree</h2>
 *
 * <p>An {@link ESObjectRef} is a uuid within one prefab instance and an {@link ESComponentRef} adds
 * a component id within one object. Neither is a global address: every copy of a prefab — the
 * server's and the client's of one entity, and every other entity built from it — calls the same
 * object by the same id ({@code ESObject.copy}), so the same uuid on two entities is two different
 * objects. What crosses is therefore "the object at this place in <b>your</b> copy", which is exactly
 * right for the case these exist for — one prefab's script telling another copy of the same prefab
 * which of its own bones or components to act on — and wrong for "that object over there". For
 * that, send the {@link #ENTITY} as well and resolve the reference against its tree.
 *
 * <p>⚠️ That sentence was not true until copies kept their ids: each side used to re-mint every
 * uuid on its own copy, so a reference sent by one side named nothing the other side had.
 *
 * <p>{@link #ENTITY} itself is an id, resolved on arrival in the receiver's level. An entity that
 * has since died, or one the receiving client cannot see, arrives as null — which a handler has to
 * expect, the way every other reference in this codebase does.
 */
public final class EsRpcArgTypes {

    /** An entity, by network id — resolved in the receiver's own level, null when it is not there. */
    public static final RpcArgType ENTITY = RpcArgTypes.register("entity", EntityRef.class,
            EntityRef.NONE, null,
            value -> value instanceof net.minecraft.world.entity.Entity entity ? new EntityRef(entity.getId()) : null,
            (out, value) -> out.varInt(((EntityRef) value).id()),
            in -> new EntityRef(in.varInt()));

    /**
     * An object of a prefab tree, by the uuid it has in <b>the receiver's</b> copy. Travels in the
     * form it is saved in — these are mutable objects with one authored representation each, and a
     * second one on the wire would be a second thing to keep in step for no gain.
     */
    public static final RpcArgType OBJECT_REF = RpcArgTypes.register("object_ref", ESObjectRef.class,
            new ESObjectRef(), value -> new ESObjectRef(),
            EsRpcArgTypes::asObjectRef,
            (out, value) -> out.utf(((ESObjectRef) value).serialize().getAsString()),
            in -> ESObjectRef.deserialize(in.utf()));

    /** One component of one object, by the same rule: the object's uuid and the component's own id. */
    public static final RpcArgType COMPONENT_REF = RpcArgTypes.register("component_ref", ESComponentRef.class,
            new ESComponentRef(), value -> new ESComponentRef(), EsRpcArgTypes::asComponentRef,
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
                // ⚠️ Parsed leniently, like every other reader on this path. This runs inside the
                // packet handler, where the rule is a log line and a dropped call rather than an
                // exception ({@code RpcArgType.read}); letting UUID.fromString throw here let
                // thirty-six bytes from a client take the connection down, on any script that
                // happens to declare a component reference.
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

    /** A block position — three varints, which is what every other block address in the game is. */
    public static final RpcArgType BLOCK_POS = RpcArgTypes.register("block_pos", BlockPos.class,
            BlockPos.ZERO, null, null,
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
        RpcArgPins.declare(ENTITY, KGTypeHandles.ENTITY,
                (carrier, side) -> ((EntityRef) carrier).resolve(side.level()));
        RpcArgPins.declare(OBJECT_REF, EsScriptTypeHandles.OBJECT,
                (carrier, side) -> ((ESObjectRef) carrier).resolve(side.receiverRoot()));
        RpcArgPins.declare(COMPONENT_REF, EsScriptTypeHandles.COMPONENT,
                (carrier, side) -> ((ESComponentRef) carrier).resolve(side.receiverRoot()));
    }

    private EsRpcArgTypes() {
    }

    /** Registers them. Called from common setup — see {@link RpcArgTypes} for why not from a class load. */
    public static void bootstrap() {
    }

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
        public net.minecraft.world.entity.Entity resolve(@org.jetbrains.annotations.Nullable
                                                         net.minecraft.world.level.Level level) {
            return level == null || id < 0 ? null : level.getEntity(id);
        }
    }
}
