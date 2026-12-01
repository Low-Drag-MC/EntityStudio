package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.animgraph.ir.AnimLayerInterface;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

/**
 * NBT form of an {@link AnimLayerInterface} — the {@code data} of an {@code es_anim_layer_interface} file.
 *
 * <pre>
 *   layers: [ {name: "Idle", inputs: []}, {name: "UpperBodyPose", inputs: ["In Pose"]}, … ]
 * </pre>
 *
 * <p>A layer without a name, or named twice, is dropped on reading: either would leave a blueprint implementing the
 * interface unable to declare it.
 */
public final class AnimLayerInterfaceCodec {

    public static final String TYPE = "es_anim_layer_interface";

    private AnimLayerInterfaceCodec() {}

    public static CompoundTag write(AnimLayerInterface value) {
        ListTag layers = new ListTag();
        for (IRLayer layer : value.layers()) {
            CompoundTag each = new CompoundTag();
            each.putString("name", layer.name());
            ListTag inputs = new ListTag();
            layer.inputs().forEach(input -> inputs.add(StringTag.valueOf(input)));
            each.put("inputs", inputs);
            layers.add(each);
        }
        CompoundTag tag = new CompoundTag();
        tag.put("layers", layers);
        return tag;
    }

    public static AnimLayerInterface read(CompoundTag tag) {
        List<IRLayer> layers = new ArrayList<>();
        ListTag list = tag.getList("layers", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag each = list.getCompound(i);
            String name = each.getString("name").trim();
            if (name.isEmpty() || layers.stream().anyMatch(layer -> layer.name().equals(name))) {
                continue;
            }
            List<String> inputs = new ArrayList<>();
            for (Tag input : each.getList("inputs", Tag.TAG_STRING)) {
                String trimmed = input.getAsString().trim();
                if (!trimmed.isEmpty() && !inputs.contains(trimmed)) {
                    inputs.add(trimmed);
                }
            }
            layers.add(new IRLayer(name, inputs));
        }
        return new AnimLayerInterface(layers);
    }
}
