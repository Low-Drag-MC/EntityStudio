package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.physics.PhysicalAnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * Which pose source a physical animation component pulls (doc 56 §20.11): the one dragged into its Pose Source row, the
 * nearest at or above its object when none is, nothing when the one dragged in is gone — not another — and the one a
 * script names over both.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PhysicalAnimationComponentGameTest {

    private PhysicalAnimationComponentGameTest() {
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void itPullsThePoseSourceDraggedInElseTheNearest(GameTestHelper helper) {
        com.lowdragmc.entitystudio.runtime.prefab.ESCommonComponents.register();
        ESObject root = new ESObject("Root");
        AnimationComponent body = root.addComponent(new AnimationComponent());
        ESObject cape = new ESObject("Cape");
        root.addChild(cape);
        AnimationComponent capeRig = cape.addComponent(new AnimationComponent());
        PhysicalAnimationComponent pull = root.addComponent(new PhysicalAnimationComponent());

        assertTrue(helper, "none dragged in: the nearest at or above", pull.poseSource() == body);
        pull.setPoseSourceRef(new ESComponentRef(capeRig));
        assertTrue(helper, "the one dragged in, though it is below", pull.poseSource() == capeRig);

        CompoundTag saved = pull.serialize();
        PhysicalAnimationComponent reloaded = (PhysicalAnimationComponent) ESComponents.create(pull.type());
        assertTrue(helper, "registered", reloaded != null);
        reloaded.deserialize(saved);
        root.addComponent(reloaded);
        assertTrue(helper, "and saved with it", reloaded.poseSource() == capeRig);

        cape.removeComponent(capeRig);
        assertTrue(helper, "the one dragged in gone: nothing, not another", pull.poseSource() == null);
        pull.setSkeletalMeshComponent(body);
        assertTrue(helper, "a script's, over the one dragged in", pull.poseSource() == body);
        helper.succeed();
    }
}
