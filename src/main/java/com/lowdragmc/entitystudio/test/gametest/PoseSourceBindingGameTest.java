package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.asset.Skeletons;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A pose source added by hand to an imported model in a prefab being edited, as an author swaps the import's Animation
 * for an Animation Blueprint: naming its skeleton and its root bone finds its bones by name, in either order. The
 * edited tree poses nothing, so the skeleton it finds them by is the one it names, not one being posed; before, it
 * found none, kept no bones, and the prefab stood in its rest pose in the game.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PoseSourceBindingGameTest {

    private static final String SKELETON = "estest:pose_source_binding/rig";

    private PoseSourceBindingGameTest() {}

    /** An imported model's objects, edited: root, spine and arm under the model's own object. */
    private record Rig(ESObject model, ESObject root, ESObject spine, ESObject arm) {
        static Rig edited() {
            Skeletons.unregister(SKELETON);
            Skeletons.register(
                    SKELETON,
                    new Skeleton(
                            new Joint[] {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1)},
                            new LocalPose(3)));
            ESObject model = new ESObject("model");
            ESObject root = new ESObject("root");
            ESObject spine = new ESObject("spine");
            ESObject arm = new ESObject("arm");
            model.addChild(root);
            root.addChild(spine);
            spine.addChild(arm);
            PrefabInstance.in(ESAssets.installed(false)).beingEdited(true).adopt(model);
            return new Rig(model, root, spine, arm);
        }

        boolean bound(PoseSourceComponent source) {
            var bones = source.bones();
            return bones.length == 3
                    && bones[0].resolve(model) == root
                    && bones[1].resolve(model) == spine
                    && bones[2].resolve(model) == arm;
        }
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBlueprintAddedByHandFindsItsBonesFromItsSkeleton(GameTestHelper helper) {
        Rig rig = Rig.edited();
        AnimationBlueprintComponent blueprint = rig.model().addComponent(new AnimationBlueprintComponent());
        assertTrue(helper, "added by hand, it has no bones", blueprint.bones().length == 0);
        blueprint.setSkeletonRef(SKELETON);
        blueprint.setRootBoneRef(new ESObjectRef(rig.root()));
        assertTrue(helper, "named skeleton, then root bone: every joint has its object", rig.bound(blueprint));
        Skeletons.unregister(SKELETON);
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theRootBoneBeforeTheSkeletonFindsThemToo(GameTestHelper helper) {
        Rig rig = Rig.edited();
        AnimationBlueprintComponent blueprint = rig.model().addComponent(new AnimationBlueprintComponent());
        blueprint.setRootBoneRef(new ESObjectRef(rig.root()));
        assertTrue(helper, "no skeleton named yet: nothing to match", blueprint.bones().length == 0);
        blueprint.setSkeletonRef(SKELETON);
        assertTrue(helper, "naming the skeleton afterwards finds them", rig.bound(blueprint));

        // a model of its own: an object has one pose source
        Rig other = Rig.edited();
        AnimationComponent clip = other.model().addComponent(new AnimationComponent());
        clip.setRootBoneRef(new ESObjectRef(other.root()));
        clip.setSkeletonRef(SKELETON);
        assertTrue(helper, "and so does the single-clip Animation", other.bound(clip));
        Skeletons.unregister(SKELETON);
        helper.succeed();
    }

    /** A rig with bones keeps them when its skeleton is named again: only one with none is matched by name. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRigWithBonesKeepsThemWhenTheSkeletonChanges(GameTestHelper helper) {
        Rig rig = Rig.edited();
        AnimationBlueprintComponent blueprint = rig.model().addComponent(new AnimationBlueprintComponent());
        blueprint.setBones(new ESObject[] {rig.arm()});
        blueprint.setSkeletonRef(SKELETON);
        assertTrue(
                helper,
                "the one bone it was given, not three found by name",
                blueprint.bones().length == 1 && blueprint.bones()[0].resolve(rig.model()) == rig.arm());
        Skeletons.unregister(SKELETON);
        helper.succeed();
    }
}
