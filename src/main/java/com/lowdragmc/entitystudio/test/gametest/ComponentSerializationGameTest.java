package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstanceComponent;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * Component serialization, now that it is annotation-driven.
 *
 * <p>GameTests rather than JUnit because a component's fields are written by LDLib2's reflective
 * serializer, which needs the accessor registry — and that comes from the ModList annotation scan,
 * which does not exist under a plain JUnit run. Same reason {@code EventGraphGameTest} gives for
 * the node registry.
 *
 * <p>What is worth testing here is narrow: that the annotations actually carry each component's
 * state across a round trip. The hand-written {@code serialize}/{@code deserialize} pairs they
 * replaced are gone, so a field that fails to persist would silently come back at its constructor
 * default — an empty mesh reference is an invisible model, and an empty rig is a character standing
 * in bind pose.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ComponentSerializationGameTest {

    private ComponentSerializationGameTest() {
    }

    /**
     * The renderer and animation types are registered from {@code FMLClientSetupEvent}, so on the
     * dedicated server a GameTest runs on, {@code ESComponents} does not have them — a prefab loaded
     * there drops every one of them with a warning.
     *
     * <p>That is current production behaviour, not something to paper over from a test, so these
     * register what they need explicitly. (Whether the server ought to know these types is a
     * separate question, and the answer arrives with the movement component, which has to exist on
     * both sides.)
     */
    private static void registerTypes() {
        // the shipped declarations, not a second set of bare ones: re-registering an id keeps the
        // FIRST type, so declaring these again without their categories and tick policies would be
        // ignored — loudly now, but ignored — and this file would look like it was installing
        // something it was not
        com.lowdragmc.entitystudio.runtime.prefab.ESCommonComponents.register();
    }

    private static ESObject rigWithBone() {
        ESObject root = new ESObject("Root");
        root.addChild(new ESObject("Hips"));
        return root;
    }

    /** Serialize → deserialize through the registry, exactly as {@code deepCopy} does. */
    private static ESComponent roundTrip(GameTestHelper helper, ESComponent component) {
        CompoundTag tag = component.serialize();
        ESComponent reloaded = ESComponents.create(component.type());
        assertTrue(helper, component.type() + " is registered", reloaded != null);
        reloaded.deserialize(tag);
        assertEq(helper, component.type() + " round trip", tag, reloaded.serialize());
        return reloaded;
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void meshRendererCarriesItsMeshAndMaterials(GameTestHelper helper) {
        registerTypes();
        MeshRendererComponent renderer = new MeshRendererComponent();
        renderer.setMeshName("file(sword.es_mesh)");
        renderer.setMaterials(new String[]{"file(steel)", ""});

        MeshRendererComponent reloaded = (MeshRendererComponent) roundTrip(helper, renderer);
        assertEq(helper, "mesh", "file(sword.es_mesh)", reloaded.meshName());
        assertEq(helper, "material slots", 2, reloaded.materials().length);
        assertEq(helper, "slot 0", "file(steel)", reloaded.materials()[0]);
        // an unassigned slot has to survive as an empty slot, not vanish: index is positional
        assertEq(helper, "slot 1 stays unassigned", "", reloaded.materials()[1]);
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void skinnedRendererCarriesItsRig(GameTestHelper helper) {
        registerTypes();
        ESObject root = rigWithBone();
        ESObject bone = root.childObjects().getFirst();
        SkinnedMeshRendererComponent renderer = root.addComponent(new SkinnedMeshRendererComponent());
        renderer.setMeshName("file(body.es_mesh)");
        renderer.setBones(new ESObject[]{bone, null});

        CompoundTag tag = renderer.serialize();
        assertEq(helper, "bones is a list", (int) Tag.TAG_LIST, (int) tag.getTagType("bones"));
        assertEq(helper, "bone count", 2, tag.getList("bones", Tag.TAG_STRING).size());
        assertEq(helper, "bound joint", bone.uuid().toString(),
                tag.getList("bones", Tag.TAG_STRING).getString(0));
        // the array accessor writes a null element as the literal string "null", which would come
        // back as a reference to an object by that name — the setter normalises it away
        assertEq(helper, "unbound joint", "", tag.getList("bones", Tag.TAG_STRING).getString(1));

        SkinnedMeshRendererComponent reloaded = (SkinnedMeshRendererComponent) roundTrip(helper, renderer);
        assertEq(helper, "mesh", "file(body.es_mesh)", reloaded.meshName());
        assertEq(helper, "bones survived", 2, reloaded.bones().length);
        assertEq(helper, "bone uuid survived", bone.uuid(), reloaded.bones()[0].target());
        helper.succeed();
    }

    /**
     * The deformation setting survives a round trip, <b>and is written by name</b>.
     *
     * <p>⚠️ Both halves matter and the second is the one that bites. LDLib2 persists an enum through
     * {@code getSerializedName()}, so what lands in the prefab is the word, not the ordinal — which
     * is what makes reordering the constants safe and renaming one of them silently reset every
     * saved character to {@code AUTO}. A default-valued round trip proves nothing about either, so
     * this one sets the value that is not the default.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void skinnedRendererCarriesItsDeformationSetting(GameTestHelper helper) {
        registerTypes();
        ESObject root = rigWithBone();
        SkinnedMeshRendererComponent renderer = root.addComponent(new SkinnedMeshRendererComponent());
        assertEq(helper, "the default is automatic",
                com.lowdragmc.entitystudio.runtime.prefab.DeformUsage.AUTO, renderer.deformUsage());

        renderer.setDeformUsage(com.lowdragmc.entitystudio.runtime.prefab.DeformUsage.NEVER);
        CompoundTag tag = renderer.serialize();
        assertEq(helper, "written as its name, not its ordinal", "never",
                tag.getString("deformUsage"));

        SkinnedMeshRendererComponent reloaded = (SkinnedMeshRendererComponent) roundTrip(helper, renderer);
        assertEq(helper, "and comes back the same",
                com.lowdragmc.entitystudio.runtime.prefab.DeformUsage.NEVER, reloaded.deformUsage());

        renderer.setDeformUsage(com.lowdragmc.entitystudio.runtime.prefab.DeformUsage.ALWAYS);
        assertEq(helper, "and so does the other one",
                com.lowdragmc.entitystudio.runtime.prefab.DeformUsage.ALWAYS,
                ((SkinnedMeshRendererComponent) roundTrip(helper, renderer)).deformUsage());
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void animationCarriesClipSkeletonAndSpeed(GameTestHelper helper) {
        registerTypes();
        ESObject root = rigWithBone();
        ESObject bone = root.childObjects().getFirst();
        AnimationComponent animation = root.addComponent(new AnimationComponent());
        animation.setClipName("file(Walk.es_animation)");
        animation.setSkeletonRef("file(Rig.es_skeleton)");
        animation.setBones(new ESObject[]{bone});

        AnimationComponent reloaded = (AnimationComponent) roundTrip(helper, animation);
        assertEq(helper, "clip", "file(Walk.es_animation)", reloaded.clipName());
        assertEq(helper, "skeleton", "file(Rig.es_skeleton)", reloaded.skeletonRef());
        assertEq(helper, "speed", 1f, reloaded.serialize().getFloat("speed"), 1e-6f);
        assertEq(helper, "rig survived", 1, reloaded.bones().length);
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void blueprintCarriesRefsAndLayers(GameTestHelper helper) {
        registerTypes();
        ESObject root = rigWithBone();
        ESObject bone = root.childObjects().getFirst();
        AnimationBlueprintComponent blueprint = root.addComponent(new AnimationBlueprintComponent());
        blueprint.setBlueprintRef("file(Locomotion.es_abp)");
        blueprint.setSkeletonRef("file(Rig.es_skeleton)");
        blueprint.setLayerRefs(List.of("file(Sword.es_abp)"));
        blueprint.setBones(new ESObject[]{bone});

        AnimationBlueprintComponent reloaded = (AnimationBlueprintComponent) roundTrip(helper, blueprint);
        assertEq(helper, "blueprint", "file(Locomotion.es_abp)", reloaded.blueprintRef());
        assertEq(helper, "skeleton", "file(Rig.es_skeleton)", reloaded.skeletonRef());
        assertEq(helper, "layers", List.of("file(Sword.es_abp)"), reloaded.layerRefs());
        assertEq(helper, "rig survived", 1, reloaded.bones().length);
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void prefabInstanceCarriesItsReference(GameTestHelper helper) {
        registerTypes();
        PrefabInstanceComponent nested = new PrefabInstanceComponent();
        nested.setPrefabId(ResourceLocation.parse("estest:sword"));

        PrefabInstanceComponent reloaded = (PrefabInstanceComponent) roundTrip(helper, nested);
        assertEq(helper, "prefab", "estest:sword", reloaded.prefabRef());
        helper.succeed();
    }

    /**
     * A whole tree, through the envelope {@code ESObject} writes.
     *
     * <p>Instantiating a prefab clones every component through its own NBT, so this is the path
     * every entity in the world takes — and the one where a field that fails to persist turns every
     * instance into a partially blank one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWholeTreeSurvivesTheEnvelope(GameTestHelper helper) {
        registerTypes();
        ESObject root = new ESObject("Character");
        ESObject bone = new ESObject("Hips");
        root.addChild(bone);
        SkinnedMeshRendererComponent renderer = root.addComponent(new SkinnedMeshRendererComponent());
        renderer.setMeshName("file(body)");
        renderer.setBones(new ESObject[]{bone});
        ESObject hand = new ESObject("Hand");
        bone.addChild(hand);
        hand.addComponent(new PrefabInstanceComponent())
                .setPrefabId(ResourceLocation.parse("estest:sword"));

        ESObject reloaded = ESObject.deserialize(root.serialize());
        assertEq(helper, "tree shape", 1, reloaded.childObjects().size());

        SkinnedMeshRendererComponent reloadedRenderer =
                reloaded.getComponent(SkinnedMeshRendererComponent.class);
        assertTrue(helper, "renderer survived", reloadedRenderer != null);
        assertEq(helper, "mesh", "file(body)", reloadedRenderer.meshName());
        assertEq(helper, "rig", 1, reloadedRenderer.bones().length);

        ESObject reloadedHand = reloaded.findByName("Hand");
        assertTrue(helper, "hand survived", reloadedHand != null);
        assertEq(helper, "nested prefab", "estest:sword",
                reloadedHand.getComponent(PrefabInstanceComponent.class).prefabRef());
        helper.succeed();
    }

    /**
     * Every component type exists on the server — <b>this is what stops the drop being reachable</b>.
     *
     * <p>Four of the six used to be registered only from {@code FMLClientSetupEvent}, so on a
     * dedicated server the registry held two and everything else was an unknown type. That is the
     * condition the placeholder above exists to survive, and this is the condition that stops it
     * from being the normal case.
     *
     * <p>The list is written out rather than derived from the registry: deriving it would assert
     * that the registry equals itself. These strings are the persistence contract, and a rename that
     * silently empties every saved prefab is exactly what this is here to catch.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyComponentTypeExistsOnTheServer(GameTestHelper helper) {
        com.lowdragmc.entitystudio.runtime.prefab.ESCommonComponents.register();
        for (String type : new String[]{"prefab_instance", "mesh_renderer", "skinned_mesh_renderer",
                "animation", "animation_blueprint", "character_movement"}) {
            assertTrue(helper, "the server can build a '" + type + "'",
                    com.lowdragmc.entitystudio.runtime.prefab.ESComponents.create(type) != null);
        }
        helper.succeed();
    }

    /**
     * A component type this installation does not have survives a round trip untouched.
     *
     * <p>It used to be dropped, <b>with its payload</b>, which was survivable only while nothing
     * ever wrote a tree back. It stopped being survivable when the server got trees: a server
     * missing some add-on's type would load a prefab, keep what it understood, and save a file with
     * that component deleted — data loss with no error, on a path nobody would think to test.
     *
     * <p>So the assertion is deliberately about the <i>written</i> tag and not just the loaded one.
     * A placeholder that held the data in memory and dropped it on save would pass a check that only
     * counted components.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void unknownComponentTypesKeepTheirData(GameTestHelper helper) {
        registerTypes();
        ESObject object = new ESObject("o");
        object.addComponent(new PrefabInstanceComponent())
                .setPrefabId(ResourceLocation.parse("estest:known"));
        CompoundTag tag = object.serialize();
        CompoundTag unknown = new CompoundTag();
        unknown.putString("type", "from_a_mod_we_do_not_have");
        CompoundTag payload = new CompoundTag();
        payload.putString("secret", "do not lose me");
        payload.putInt("count", 7);
        unknown.put("data", payload);
        ((net.minecraft.nbt.ListTag) tag.get("components")).add(unknown);

        ESObject reloaded = ESObject.deserialize(tag);
        assertEq(helper, "both components are there", 2, reloaded.components().size());
        assertEq(helper, "the known one is itself", "prefab_instance",
                reloaded.components().getFirst().type());
        assertEq(helper, "and the unknown one still reports its own type",
                "from_a_mod_we_do_not_have", reloaded.components().get(1).type());

        // the half that matters: saving it again must not have thrown the payload away
        CompoundTag written = reloaded.serialize();
        net.minecraft.nbt.ListTag components =
                written.getList("components", net.minecraft.nbt.Tag.TAG_COMPOUND);
        assertEq(helper, "both are written back", 2, components.size());
        CompoundTag round = components.getCompound(1);
        assertEq(helper, "under the original type", "from_a_mod_we_do_not_have",
                round.getString("type"));
        assertEq(helper, "with its data intact", "do not lose me",
                round.getCompound("data").getString("secret"));
        assertEq(helper, "all of it", 7, round.getCompound("data").getInt("count"));
        helper.succeed();
    }

    /**
     * {@code deepCopy} is a copy, not a share: it goes through the same NBT and then re-mints every
     * uuid, so an instance's rig has to point at its own bones rather than the template's.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void deepCopyRepointsTheRigAtItsOwnBones(GameTestHelper helper) {
        registerTypes();
        ESObject template = new ESObject("Character");
        ESObject bone = new ESObject("Hips");
        template.addChild(bone);
        SkinnedMeshRendererComponent renderer = template.addComponent(new SkinnedMeshRendererComponent());
        renderer.setBones(new ESObject[]{bone});

        ESObject instance = template.deepCopy();
        SkinnedMeshRendererComponent copied = instance.getComponent(SkinnedMeshRendererComponent.class);
        assertTrue(helper, "renderer was copied", copied != null);
        assertEq(helper, "rig length", 1, copied.bones().length);

        ESObject copiedBone = copied.bones()[0].resolve(instance);
        assertTrue(helper, "the copy's rig resolves inside the copy", copiedBone != null);
        assertTrue(helper, "and not at the template's bone", copiedBone != bone);
        assertEq(helper, "same joint", "Hips", copiedBone.name());
        helper.succeed();
    }
}
