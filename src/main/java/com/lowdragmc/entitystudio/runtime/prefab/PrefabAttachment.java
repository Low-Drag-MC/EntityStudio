package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.io.FloatPacking;
import net.minecraft.nbt.CompoundTag;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * One structural change on top of a prefab baseline: "this entity additionally has {@code prefab}
 * mounted on {@code joint}" — giving it a sword, blowing off a limb's cover, adding a backpack
 * (design doc 17 §3'.2, §3'.3).
 *
 * <p><b>This is the only structural difference an entity may replicate</b>, and it is deliberately
 * a small, idempotent, order-free set rather than a delta stream: the baseline is the prefab
 * reference, and the overwhelming majority of entities are exactly their prefab. A set of a handful
 * of attachments re-sent whole on change costs less than the machinery needed to make a general
 * tree-diff protocol correct.
 *
 * <p>There is no separate "joint" here: bones are objects, so mounting on a hand is parenting
 * under the object named after that hand. One addressing scheme for "where does this hang", not
 * two.
 *
 * @param id     stable name for this attachment — the key gameplay removes it by
 * @param prefab the nested prefab to instantiate (Unity's nested prefab / Unreal's ChildActor)
 * @param parent name of the object it hangs under — a bone, or anything else — empty for the root
 */
public record PrefabAttachment(String id, String prefab, String parent,
                               Vector3f position, Quaternionf rotation, Vector3f scale) {

    public static PrefabAttachment of(String id, String prefab, String parent) {
        return new PrefabAttachment(id, prefab, parent,
                new Vector3f(), new Quaternionf(), new Vector3f(1, 1, 1));
    }

    public CompoundTag serialize() {
        CompoundTag tag = new CompoundTag();
        tag.putString("prefab", prefab);
        tag.putString("parent", parent);
        tag.putIntArray("t", FloatPacking.pack(new float[]{position.x, position.y, position.z}));
        tag.putIntArray("r", FloatPacking.pack(new float[]{rotation.x, rotation.y, rotation.z, rotation.w}));
        tag.putIntArray("s", FloatPacking.pack(new float[]{scale.x, scale.y, scale.z}));
        return tag;
    }

    public static PrefabAttachment deserialize(String id, CompoundTag tag) {
        float[] t = FloatPacking.unpack(tag.getIntArray("t"));
        float[] r = FloatPacking.unpack(tag.getIntArray("r"));
        float[] s = FloatPacking.unpack(tag.getIntArray("s"));
        return new PrefabAttachment(id, tag.getString("prefab"), tag.getString("parent"),
                t.length == 3 ? new Vector3f(t[0], t[1], t[2]) : new Vector3f(),
                r.length == 4 ? new Quaternionf(r[0], r[1], r[2], r[3]) : new Quaternionf(),
                s.length == 3 ? new Vector3f(s[0], s[1], s[2]) : new Vector3f(1, 1, 1));
    }
}
