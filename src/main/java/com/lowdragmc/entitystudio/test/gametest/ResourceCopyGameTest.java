package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilityResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.CalculationResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SenseResource;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeGraphNodeResource;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeResource;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A duplicated asset is the resource read back from what it writes (LDLib2's {@code detachedCopy}). For the kinds whose
 * value is the file's own payload tag, a round trip handing back the same instance made the copy and the original one
 * value under two paths, and an identity lookup ({@code ResourceInstance.findResourcePath}, what the asset picker
 * records) answered the original's path for the copy.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ResourceCopyGameTest {

    private ResourceCopyGameTest() {}

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPayloadReadBackIsItsOwnInstance(GameTestHelper helper) {
        var registries = Platform.getFrozenRegistry();
        List<Resource<CompoundTag>> kinds = List.of(
                AbilityResource.INSTANCE,
                CalculationResource.INSTANCE,
                SenseResource.INSTANCE,
                StateTreeResource.INSTANCE,
                StateTreeGraphNodeResource.INSTANCE,
                AnimationBlueprintResource.INSTANCE);
        for (Resource<CompoundTag> kind : kinds) {
            CompoundTag original = new CompoundTag();
            original.putString("probe", kind.getName());
            CompoundTag copy = kind.deserializeResource(kind.serializeResource(original, registries), registries);
            helper.assertTrue(copy != original, kind.getName() + ": the copy should be a new instance");
            helper.assertTrue(original.equals(copy), kind.getName() + ": with the same contents, got " + copy);
        }
        helper.succeed();
    }
}
