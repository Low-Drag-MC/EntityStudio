package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.retarget.IKRig;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * NBT codec for {@link IKRig} — the {@code data} of an {@code es_ik_rig} asset.
 */
public final class IKRigCodec {
    private IKRigCodec() {}

    public static CompoundTag write(IKRig rig) {
        CompoundTag tag = new CompoundTag();
        if (!rig.skeletonRef().isEmpty()) {
            tag.putString("skeleton", rig.skeletonRef());
        }
        if (!rig.retargetRoot().isEmpty()) {
            tag.putString("retargetRoot", rig.retargetRoot());
        }
        ListTag chains = new ListTag();
        for (IKRig.Chain chain : rig.chains()) {
            CompoundTag c = new CompoundTag();
            c.putString("name", chain.name());
            c.putString("start", chain.startBone());
            c.putString("end", chain.endBone());
            if (!chain.ikGoal().isEmpty()) {
                c.putString("ikGoal", chain.ikGoal());
            }
            chains.add(c);
        }
        tag.put("chains", chains);
        return tag;
    }

    public static IKRig read(CompoundTag tag) {
        String skeleton = tag.getString("skeleton");
        String root = tag.getString("retargetRoot");
        ListTag chainsTag = tag.getList("chains", Tag.TAG_COMPOUND);
        List<IKRig.Chain> chains = new ArrayList<>(chainsTag.size());
        for (int i = 0; i < chainsTag.size(); i++) {
            CompoundTag c = chainsTag.getCompound(i);
            chains.add(new IKRig.Chain(
                    c.getString("name"), c.getString("start"), c.getString("end"), c.getString("ikGoal")));
        }
        return new IKRig(skeleton, root, chains);
    }
}
