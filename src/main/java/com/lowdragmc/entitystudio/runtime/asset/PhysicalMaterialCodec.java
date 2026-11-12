package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.physics.PhysicalMaterial;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/** <b>A physical material on disk</b> — {@code <name>.es_physical_material.nbt}. */
public final class PhysicalMaterialCodec {

    public static final String TYPE = "es_physical_material";

    private PhysicalMaterialCodec() {}

    public static CompoundTag write(@Nullable PhysicalMaterial material) {
        CompoundTag tag = new CompoundTag();
        if (material == null) {
            return tag;
        }
        tag.putFloat("friction", material.friction);
        tag.putString("frictionCombine", material.frictionCombine.name());
        tag.putFloat("restitution", material.restitution);
        tag.putString("restitutionCombine", material.restitutionCombine.name());
        tag.putFloat("density", material.density);
        tag.putFloat("raiseMassToPower", material.raiseMassToPower);
        tag.putFloat("sleepLinearVelocity", material.sleepLinearVelocity);
        return tag;
    }

    public static PhysicalMaterial read(@Nullable CompoundTag tag) {
        PhysicalMaterial material = new PhysicalMaterial();
        if (tag == null) {
            return material;
        }
        material.friction = PhysicsAssetCodec.number(tag, "friction", material.friction);
        material.frictionCombine = PhysicsAssetCodec.enumOf(
                PhysicalMaterial.CombineMode.class, tag.getString("frictionCombine"), material.frictionCombine);
        material.restitution = PhysicsAssetCodec.number(tag, "restitution", material.restitution);
        material.restitutionCombine = PhysicsAssetCodec.enumOf(
                PhysicalMaterial.CombineMode.class, tag.getString("restitutionCombine"), material.restitutionCombine);
        material.density = PhysicsAssetCodec.number(tag, "density", material.density);
        material.raiseMassToPower = PhysicsAssetCodec.number(tag, "raiseMassToPower", material.raiseMassToPower);
        material.sleepLinearVelocity =
                PhysicsAssetCodec.number(tag, "sleepLinearVelocity", material.sleepLinearVelocity);
        return material;
    }
}
