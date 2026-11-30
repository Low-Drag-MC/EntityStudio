package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.io.FloatPacking;
import com.lowdragmc.entitystudio.core.retarget.IKRetargeter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.joml.Quaternionf;

/**
 * NBT codec for {@link IKRetargeter} — the {@code data} of an {@code es_ik_retargeter} asset.
 */
public final class IKRetargeterCodec {
    private IKRetargeterCodec() {}

    public static CompoundTag write(IKRetargeter retargeter) {
        CompoundTag tag = new CompoundTag();
        if (!retargeter.sourceIkRigRef().isEmpty()) {
            tag.putString("sourceIkRig", retargeter.sourceIkRigRef());
        }
        if (!retargeter.targetIkRigRef().isEmpty()) {
            tag.putString("targetIkRig", retargeter.targetIkRigRef());
        }
        if (retargeter.rootHeightScaleOverride() > 0f) {
            tag.putFloat("rootHeightScaleOverride", retargeter.rootHeightScaleOverride());
        }
        if (Math.abs(retargeter.strideScale() - 1f) > 1e-5f) {
            tag.putFloat("strideScale", retargeter.strideScale());
        }

        ListTag mappings = new ListTag();
        for (IKRetargeter.ChainMapping m : retargeter.chainMappings()) {
            CompoundTag mt = new CompoundTag();
            mt.putString("source", m.sourceChain());
            mt.putString("target", m.targetChain());
            mt.putBoolean("fk", m.enableFk());
            mt.putBoolean("ik", m.enableIk());
            mt.putFloat("blendToSource", m.blendToSource());
            mappings.add(mt);
        }
        tag.put("chains", mappings);

        if (!retargeter.targetRetargetPoseOffsets().isEmpty()) {
            ListTag offsets = new ListTag();
            for (var entry : retargeter.targetRetargetPoseOffsets().entrySet()) {
                CompoundTag ot = new CompoundTag();
                ot.putString("bone", entry.getKey());
                Quaternionf q = entry.getValue();
                ot.putIntArray("r", FloatPacking.pack(new float[] {q.x, q.y, q.z, q.w}));
                offsets.add(ot);
            }
            tag.put("retargetPoseOffsets", offsets);
        }
        return tag;
    }

    public static IKRetargeter read(CompoundTag tag) {
        String source = tag.getString("sourceIkRig");
        String target = tag.getString("targetIkRig");
        float rootScale = tag.contains("rootHeightScaleOverride") ? tag.getFloat("rootHeightScaleOverride") : 0f;
        float stride = tag.contains("strideScale") ? tag.getFloat("strideScale") : 1f;

        ListTag mappingsTag = tag.getList("chains", Tag.TAG_COMPOUND);
        List<IKRetargeter.ChainMapping> mappings = new ArrayList<>(mappingsTag.size());
        for (int i = 0; i < mappingsTag.size(); i++) {
            CompoundTag mt = mappingsTag.getCompound(i);
            boolean fk = !mt.contains("fk") || mt.getBoolean("fk");
            boolean ik = mt.getBoolean("ik");
            float blend = mt.contains("blendToSource") ? mt.getFloat("blendToSource") : 1f;
            mappings.add(new IKRetargeter.ChainMapping(mt.getString("source"), mt.getString("target"), fk, ik, blend));
        }

        Map<String, Quaternionf> offsets = new LinkedHashMap<>();
        if (tag.contains("retargetPoseOffsets", Tag.TAG_LIST)) {
            ListTag offsetsTag = tag.getList("retargetPoseOffsets", Tag.TAG_COMPOUND);
            for (int i = 0; i < offsetsTag.size(); i++) {
                CompoundTag ot = offsetsTag.getCompound(i);
                String bone = ot.getString("bone");
                float[] r = FloatPacking.unpack(ot.getIntArray("r"));
                if (!bone.isEmpty() && r.length >= 4) {
                    offsets.put(bone, new Quaternionf(r[0], r[1], r[2], r[3]).normalize());
                }
            }
        }
        return new IKRetargeter(source, target, mappings, offsets, rootScale, stride);
    }
}
