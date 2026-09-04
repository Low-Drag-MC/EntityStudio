package com.lowdragmc.entitystudio.core.rpc;

import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.joml.Vector3f;
import org.slf4j.Logger;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * The types a remote call's arguments may have — the state channel's set
 * ({@code ESStateField}) plus a compound, which is how a blueprint hands over "whatever it built"
 * (doc 24 §6.2).
 *
 * <p>Each writes and reads itself on {@link ESStateBytes}, so an argument list is a fixed sequence
 * of these and nothing on the wire says what type comes next: both ends hold the same declaration,
 * which is what the schema digest in the message guarantees.
 */
public enum RpcArgType {

    BOOL(Boolean.class, false) {
        @Override
        public void write(ESStateBytes out, Object value) {
            out.bool((Boolean) value);
        }

        @Override
        public Object read(ESStateBytes in) {
            return in.bool();
        }
    },
    INT(Integer.class, 0) {
        @Override
        public void write(ESStateBytes out, Object value) {
            out.varInt((Integer) value);
        }

        @Override
        public Object read(ESStateBytes in) {
            return in.varInt();
        }
    },
    LONG(Long.class, 0L) {
        @Override
        public void write(ESStateBytes out, Object value) {
            out.varLong((Long) value);
        }

        @Override
        public Object read(ESStateBytes in) {
            return in.varLong();
        }
    },
    FLOAT(Float.class, 0f) {
        @Override
        public void write(ESStateBytes out, Object value) {
            out.f32((Float) value);
        }

        @Override
        public Object read(ESStateBytes in) {
            return in.f32();
        }
    },
    DOUBLE(Double.class, 0d) {
        @Override
        public void write(ESStateBytes out, Object value) {
            out.f64((Double) value);
        }

        @Override
        public Object read(ESStateBytes in) {
            return in.f64();
        }
    },
    STRING(String.class, "") {
        @Override
        public void write(ESStateBytes out, Object value) {
            out.utf((String) value);
        }

        @Override
        public Object read(ESStateBytes in) {
            return in.utf();
        }
    },
    VEC3(Vector3f.class, new Vector3f()) {
        @Override
        public void write(ESStateBytes out, Object value) {
            Vector3f v = (Vector3f) value;
            out.f32(v.x);
            out.f32(v.y);
            out.f32(v.z);
        }

        @Override
        public Object read(ESStateBytes in) {
            return new Vector3f(in.f32(), in.f32(), in.f32());
        }
    },
    NBT(CompoundTag.class, new CompoundTag()) {
        @Override
        public void write(ESStateBytes out, Object value) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try {
                NbtIo.write((CompoundTag) value, new DataOutputStream(bytes));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            byte[] raw = bytes.toByteArray();
            out.bytes(raw, 0, raw.length);
        }

        /**
         * ⚠️ A compound that does not decode — a truncated frame, one past {@link #MAX_NBT} — reads
         * as an empty one rather than throwing: this runs inside the packet handler, where every
         * other refusal on the path is a log line and a dropped call, not an exception on the
         * network thread.
         */
        @Override
        public Object read(ESStateBytes in) {
            byte[] raw = in.bytes();
            try {
                return NbtIo.read(new DataInputStream(new ByteArrayInputStream(raw)),
                        NbtAccounter.create(MAX_NBT));
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("[es] an rpc compound argument did not decode ({} bytes) and was read as empty: {}",
                        raw.length, e.toString());
                return new CompoundTag();
            }
        }
    };

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The most a single compound argument may decode to; beyond it is not a legitimate call. */
    public static final long MAX_NBT = 64 * 1024;

    private final Class<?> boxed;
    private final Object fallback;

    RpcArgType(Class<?> boxed, Object fallback) {
        this.boxed = boxed;
        this.fallback = fallback;
    }

    /** The Java type a value of this argument has, boxed. */
    public Class<?> boxed() {
        return boxed;
    }

    /** What a missing or mistyped value is written as, so a caller's slip is a default, not a throw. */
    public Object fallback() {
        return fallback instanceof Vector3f v ? new Vector3f(v)
                : fallback instanceof CompoundTag t ? t.copy() : fallback;
    }

    /** {@code value} if it is of this type, else the {@link #fallback()}. */
    public Object coerce(Object value) {
        if (boxed.isInstance(value)) {
            return value;
        }
        // a number of the wrong width is the commonest slip and has one obvious meaning
        if (value instanceof Number n) {
            switch (this) {
                case INT: return n.intValue();
                case LONG: return n.longValue();
                case FLOAT: return n.floatValue();
                case DOUBLE: return n.doubleValue();
                default: break;
            }
        }
        return fallback();
    }

    public abstract void write(ESStateBytes out, Object value);

    public abstract Object read(ESStateBytes in);
}
