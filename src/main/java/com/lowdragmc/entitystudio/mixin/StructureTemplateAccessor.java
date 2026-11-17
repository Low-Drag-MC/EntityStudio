package com.lowdragmc.entitystudio.mixin;

import java.util.List;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(StructureTemplate.class)
public interface StructureTemplateAccessor {

    @Accessor("palettes")
    List<StructureTemplate.Palette> entitystudio$palettes();

    @Accessor("entityInfoList")
    List<StructureTemplate.StructureEntityInfo> entitystudio$entities();

    @Accessor("size")
    void entitystudio$setSize(Vec3i size);
}
