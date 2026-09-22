package com.lowdragmc.entitystudio.runtime.animation;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.runtime.prefab.ESRegistries;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.constant.Constant;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.constant.TypeConstant;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;

/**
 * <b>A non-numeric variable value, as bytes</b> — what lets an author tick "replicate" on something
 * that is not a bundle of floats (design doc 39 §7).
 *
 * <p>Numbers never come here: they travel as {@code AnimContext}'s own scalar tags, a name and four
 * bytes, because that is what movement and gameplay write every tick. This is for the other kind —
 * an asset reference above all, whose value is a library path and whose whole point is that
 * swapping it swaps the animation.
 *
 * <p><b>LDLib2's encoder, not one of ours.</b> {@link TypeConstant} already knows how to write a
 * value of any type LDLib2 has an accessor for, and it is the same call the blueprint's own
 * defaults and the component's overrides go through ({@code ScriptVariableKinds}). A second
 * encoder here would be a second set of types that happen to work.
 */
public final class EsVariableCodec {

    private static final byte[] NOTHING = new byte[0];

    private EsVariableCodec() {
    }

    /**
     * Whether a value of this type has any form to send.
     *
     * <p>The same question {@link EsVarTypes#canReplicate} asks for the editor's tick, minus the
     * numeric arm — so a type the editor would refuse the tick for is refused here too, and a graph
     * assembled in Java gets the same answer as one an author clicked together.
     */
    public static boolean canEncode(VarType type) {
        TypeHandle handle = EsVarTypes.handleOf(type);
        return handle != null && EsVarTypes.canReplicate(handle);
    }

    /**
     * ⚠️ Empty for a value nothing can encode, rather than a throw: the caller has already written
     * the tag and the type id, so the block has to stay parseable. {@link #decode} answers null for
     * it and the value is dropped, which is the honest outcome of "this side cannot say it".
     */
    public static byte[] encode(VarType type, @Nullable Object value) {
        TypeHandle handle = EsVarTypes.handleOf(type);
        if (handle == null || value == null) {
            return NOTHING;
        }
        try {
            TypeConstant constant = new TypeConstant();
            constant.init(handle);
            constant.setValue(value);
            return toBytes(TypeConstant.serializeConstant(constant, ESRegistries.lookup()));
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("variable of type {} could not be encoded; it was not sent",
                    type.id(), e);
            return NOTHING;
        }
    }

    /** @return null when the bytes are empty, undecodable, or name a type this side does not have */
    @Nullable
    public static Object decode(VarType type, byte[] bytes) {
        if (bytes.length == 0) {
            return null;
        }
        try {
            CompoundTag tag = fromBytes(bytes);
            Constant constant = tag == null ? null
                    : TypeConstant.deserializeConstant(tag, ESRegistries.lookup());
            return constant == null ? null : constant.getValue();
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("variable of type {} arrived in a form this side cannot read",
                    type.id(), e);
            return null;
        }
    }

    private static byte[] toBytes(CompoundTag tag) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NbtIo.write(tag, new DataOutputStream(out));
        return out.toByteArray();
    }

    @Nullable
    private static CompoundTag fromBytes(byte[] bytes) throws java.io.IOException {
        return NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes)));
    }
}
