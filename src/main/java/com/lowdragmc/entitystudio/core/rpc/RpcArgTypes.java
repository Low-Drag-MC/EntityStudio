package com.lowdragmc.entitystudio.core.rpc;

import com.mojang.logging.LogUtils;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2d;
import org.joml.Vector2dc;
import org.joml.Vector2f;
import org.joml.Vector2fc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4d;
import org.joml.Vector4dc;
import org.joml.Vector4f;
import org.joml.Vector4fc;
import org.slf4j.Logger;

/**
 * The open set of types a remote call may carry. The built-ins are the state channel's ({@code ESStateField}) plus a
 * compound and a few shapes a script asks for often; an add-on adds its own with {@link #register}.
 *
 * <p>Register on both sides, from initialisation, not from class loading. The decoder runs before anything on that
 * side has had a reason to touch the class that would have registered the type, and a type present on one side only
 * is not a missing value: it changes the digest, which makes the receiver drop every remote call on that entity with
 * one warning. The same shape once had a client decode a server's corrections as zeroes ({@code LayeredMoves}), and is
 * why {@code LayeredMoves}, {@code MoveStateBlocks} and {@code RuntimeNotifyTypes} have a {@code bootstrap()} called
 * from common setup rather than a static block.
 */
public final class RpcArgTypes {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** Insertion-ordered so a type picker reads in the order they were declared. */
    private static final Map<String, RpcArgType> REGISTRY = new LinkedHashMap<>();

    /** The most a single compound argument may decode to; beyond it is not a legitimate call. */
    public static final long MAX_NBT = 64 * 1024;

    public static final RpcArgType BOOL = register(
            "bool",
            Boolean.class,
            Boolean.FALSE,
            null,
            null,
            (out, value) -> out.bool((Boolean) value),
            ESStateBytesIn::bool);
    public static final RpcArgType INT = register(
            "int",
            Integer.class,
            0,
            null,
            value -> value instanceof Number n ? n.intValue() : null,
            (out, value) -> out.varInt((Integer) value),
            ESStateBytesIn::varInt);
    public static final RpcArgType LONG = register(
            "long",
            Long.class,
            0L,
            null,
            value -> value instanceof Number n ? n.longValue() : null,
            (out, value) -> out.varLong((Long) value),
            ESStateBytesIn::varLong);
    public static final RpcArgType FLOAT = register(
            "float",
            Float.class,
            0f,
            null,
            value -> value instanceof Number n ? n.floatValue() : null,
            (out, value) -> out.f32((Float) value),
            ESStateBytesIn::f32);
    public static final RpcArgType DOUBLE = register(
            "double",
            Double.class,
            0d,
            null,
            value -> value instanceof Number n ? n.doubleValue() : null,
            (out, value) -> out.f64((Double) value),
            ESStateBytesIn::f64);
    public static final RpcArgType STRING = register(
            "string", String.class, "", null, null, (out, value) -> out.utf((String) value), ESStateBytesIn::utf);
    public static final RpcArgType VEC2 = register(
            "vec2",
            Vector2f.class,
            new Vector2f(),
            value -> new Vector2f((Vector2f) value),
            value -> value instanceof Vector2dc v ? new Vector2f((float) v.x(), (float) v.y()) : null,
            (out, value) -> {
                Vector2f v = (Vector2f) value;
                out.f32(v.x);
                out.f32(v.y);
            },
            in -> new Vector2f(in.f32(), in.f32()));
    public static final RpcArgType VEC3 = register(
            "vec3",
            Vector3f.class,
            new Vector3f(),
            value -> new Vector3f((Vector3f) value),
            value -> value instanceof Vector3dc v ? new Vector3f((float) v.x(), (float) v.y(), (float) v.z()) : null,
            (out, value) -> {
                Vector3f v = (Vector3f) value;
                out.f32(v.x);
                out.f32(v.y);
                out.f32(v.z);
            },
            in -> new Vector3f(in.f32(), in.f32(), in.f32()));
    public static final RpcArgType VEC4 = register(
            "vec4",
            Vector4f.class,
            new Vector4f(),
            value -> new Vector4f((Vector4f) value),
            value -> value instanceof Vector4dc v
                    ? new Vector4f((float) v.x(), (float) v.y(), (float) v.z(), (float) v.w())
                    : null,
            (out, value) -> {
                Vector4f v = (Vector4f) value;
                out.f32(v.x);
                out.f32(v.y);
                out.f32(v.z);
                out.f32(v.w);
            },
            in -> new Vector4f(in.f32(), in.f32(), in.f32(), in.f32()));
    // a place in the level: as a float it is a block or more out past sixteen million
    public static final RpcArgType VEC2D = register(
            "vec2d",
            Vector2d.class,
            new Vector2d(),
            value -> new Vector2d((Vector2d) value),
            value -> value instanceof Vector2fc v ? new Vector2d(v) : null,
            (out, value) -> {
                Vector2d v = (Vector2d) value;
                out.f64(v.x);
                out.f64(v.y);
            },
            in -> new Vector2d(in.f64(), in.f64()));
    public static final RpcArgType VEC3D = register(
            "vec3d",
            Vector3d.class,
            new Vector3d(),
            value -> new Vector3d((Vector3d) value),
            value -> value instanceof Vector3fc v ? new Vector3d(v) : null,
            (out, value) -> {
                Vector3d v = (Vector3d) value;
                out.f64(v.x);
                out.f64(v.y);
                out.f64(v.z);
            },
            in -> new Vector3d(in.f64(), in.f64(), in.f64()));
    public static final RpcArgType VEC4D = register(
            "vec4d",
            Vector4d.class,
            new Vector4d(),
            value -> new Vector4d((Vector4d) value),
            value -> value instanceof Vector4fc v ? new Vector4d(v) : null,
            (out, value) -> {
                Vector4d v = (Vector4d) value;
                out.f64(v.x);
                out.f64(v.y);
                out.f64(v.z);
                out.f64(v.w);
            },
            in -> new Vector4d(in.f64(), in.f64(), in.f64(), in.f64()));
    /**
     * Anything named — a registry id, an asset reference, a tag — sent as its string. One that does not parse arrives
     * as {@code minecraft:empty} rather than throwing on the network thread, the rule the compound below follows.
     */
    public static final RpcArgType RESOURCE_LOCATION = register(
            "resource_location",
            ResourceLocation.class,
            ResourceLocation.withDefaultNamespace("empty"),
            null,
            value -> value instanceof String s ? ResourceLocation.tryParse(s) : null,
            (out, value) -> out.utf(value.toString()),
            in -> {
                String raw = in.utf();
                ResourceLocation parsed = ResourceLocation.tryParse(raw);
                if (parsed == null) {
                    LOGGER.warn("[es] an rpc resource location argument did not parse: '{}'", raw);
                    return ResourceLocation.withDefaultNamespace("empty");
                }
                return parsed;
            });
    /**
     * Whatever the author built: the escape hatch for a shape that has no type of its own.
     *
     * <p>A compound that does not decode (a truncated frame, one past {@link #MAX_NBT}) reads as an empty one rather
     * than throwing: this runs inside the packet handler, where every other refusal on the path is a log line and a
     * dropped call, not an exception on the network thread.
     */
    public static final RpcArgType NBT = register(
            "nbt",
            CompoundTag.class,
            new CompoundTag(),
            value -> ((CompoundTag) value).copy(),
            null,
            (out, value) -> {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                try {
                    NbtIo.write((CompoundTag) value, new DataOutputStream(bytes));
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                byte[] raw = bytes.toByteArray();
                out.bytes(raw, 0, raw.length);
            },
            in -> {
                byte[] raw = in.bytes();
                try {
                    return NbtIo.read(new DataInputStream(new ByteArrayInputStream(raw)), NbtAccounter.create(MAX_NBT));
                } catch (IOException | RuntimeException e) {
                    LOGGER.warn(
                            "[es] an rpc compound argument did not decode ({} bytes) and was read as empty: {}",
                            raw.length,
                            e.toString());
                    return new CompoundTag();
                }
            });

    private RpcArgTypes() {}

    /**
     * Adds a type. The {@code id} is its identity — namespace anything not built in
     * ({@code mymod:polar}); the built-ins are unprefixed, as {@code VarType}'s are.
     *
     * @param fallback what a missing or mistyped value is sent as
     * @param copy     how to copy the fallback for a mutable value, so two callers cannot share and
     *                 then edit one; null for an immutable one
     * @param coerce   a second chance for a value of a near type (a {@code Number} of the wrong
     *                 width, a {@code String} that names one); null for none
     * @throws IllegalArgumentException if the id is taken, or if {@code boxed} is — see below
     */
    public static synchronized RpcArgType register(
            String id,
            Class<?> boxed,
            Object fallback,
            @Nullable UnaryOperator<Object> copy,
            @Nullable UnaryOperator<Object> coerce,
            RpcArgType.Writer writer,
            RpcArgType.Reader reader) {
        // One type per Java class, refused here rather than where it would hurt. A declaration is stored as its pin's
        // type, and the pin is derived from this class (RpcArgHandles), so two types sharing a class would make the
        // declaration's wire type depend on which mods registered first: the two ends then compute different digests
        // and every remote call on that entity is dropped. The id is a type's identity so registration order cannot
        // decide anything.
        for (RpcArgType other : REGISTRY.values()) {
            if (other.boxed() == boxed) {
                throw new IllegalArgumentException("rpc argument type '" + id + "' carries "
                        + boxed.getName() + ", which '" + other.id() + "' already carries — one type "
                        + "per Java class, or a declaration cannot say which of them it means");
            }
        }
        RpcArgType type = new RpcArgType(id, boxed, fallback, copy, coerce, writer, reader);
        RpcArgType existing = REGISTRY.putIfAbsent(id, type);
        if (existing != null) {
            throw new IllegalArgumentException("rpc argument type already registered: " + id);
        }
        return type;
    }

    /** The type an id names, or null — a call declared against one this side lacks cannot be decoded. */
    @Nullable
    public static synchronized RpcArgType byId(String id) {
        return REGISTRY.get(id);
    }

    /** Every registered type, in registration order. */
    public static synchronized Collection<RpcArgType> all() {
        return List.copyOf(REGISTRY.values());
    }

    /** Forces this class to load, so the built-ins are registered before anything decodes. */
    public static void bootstrap() {}

    /** How many are registered — what a bootstrap test counts. */
    public static synchronized int count() {
        return REGISTRY.size();
    }

    /** {@link ESStateBytes} read methods as a {@link RpcArgType.Reader}, without a lambda each. */
    private interface ESStateBytesIn {
        static Object bool(com.lowdragmc.entitystudio.core.state.ESStateBytes in) {
            return in.bool();
        }

        static Object varInt(com.lowdragmc.entitystudio.core.state.ESStateBytes in) {
            return in.varInt();
        }

        static Object varLong(com.lowdragmc.entitystudio.core.state.ESStateBytes in) {
            return in.varLong();
        }

        static Object f32(com.lowdragmc.entitystudio.core.state.ESStateBytes in) {
            return in.f32();
        }

        static Object f64(com.lowdragmc.entitystudio.core.state.ESStateBytes in) {
            return in.f64();
        }

        static Object utf(com.lowdragmc.entitystudio.core.state.ESStateBytes in) {
            return in.utf();
        }
    }
}
