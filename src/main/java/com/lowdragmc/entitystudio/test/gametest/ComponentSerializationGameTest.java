package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.DeformCacheUsage;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.MeshSortMode;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIBlendMode;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIFacing;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIGeometries;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIGeometry;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUITickMode;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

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

    private ComponentSerializationGameTest() {}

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

    /** Serialize → deserialize through the registry, exactly as {@code ESObject.copy} does. */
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
        renderer.setMaterials(new String[] {"file(steel)", ""});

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
        renderer.setBones(new ESObject[] {bone, null});

        CompoundTag tag = renderer.serialize();
        assertEq(helper, "bones is a list", (int) Tag.TAG_LIST, (int) tag.getTagType("bones"));
        assertEq(helper, "bone count", 2, tag.getList("bones", Tag.TAG_STRING).size());
        assertEq(
                helper,
                "bound joint",
                bone.uuid().toString(),
                tag.getList("bones", Tag.TAG_STRING).getString(0));
        // the array accessor writes a null element as the literal string "null", which would come
        // back as a reference to an object by that name — the setter normalises it away
        assertEq(
                helper,
                "unbound joint",
                "",
                tag.getList("bones", Tag.TAG_STRING).getString(1));

        SkinnedMeshRendererComponent reloaded = (SkinnedMeshRendererComponent) roundTrip(helper, renderer);
        assertEq(helper, "mesh", "file(body.es_mesh)", reloaded.meshName());
        assertEq(helper, "bones survived", 2, reloaded.bones().length);
        assertEq(helper, "bone uuid survived", bone.uuid(), reloaded.bones()[0].target());
        helper.succeed();
    }

    /**
     * The rigid renderer's two draw settings survive a round trip, and sorting beats instancing.
     *
     * <p>⚠️ The precedence is the part worth pinning: the two cannot both be honoured, so a
     * {@code sortMode} of anything but none has to take the renderer out of the batch whatever the
     * instancing flag says. Getting that backwards leaves a row on screen that does nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void meshRendererCarriesItsDrawSettings(GameTestHelper helper) {
        registerTypes();
        ESObject root = new ESObject("Prop");
        MeshRendererComponent renderer = root.addComponent(new MeshRendererComponent());
        assertTrue(helper, "instancing is on by default", renderer.allowsInstancing());
        assertEq(helper, "and nothing is sorted", MeshSortMode.NONE, renderer.sortMode());

        renderer.setGpuInstancing(false);
        renderer.setSortMode(MeshSortMode.DISTANCE);
        CompoundTag tag = renderer.serialize();
        assertEq(helper, "the sort mode is written by name", "distance", tag.getString("sortMode"));
        assertTrue(helper, "and the instancing flag is written", tag.contains("gpuInstancing"));

        MeshRendererComponent reloaded = (MeshRendererComponent) roundTrip(helper, renderer);
        assertEq(helper, "the sort mode came back", MeshSortMode.DISTANCE, reloaded.sortMode());
        assertTrue(helper, "and it still refuses the batch", !reloaded.allowsInstancing());

        // ⚠️ instancing back ON, sorting still on: sorting has to win
        reloaded.setGpuInstancing(true);
        assertTrue(helper, "sorting outranks the instancing flag", !reloaded.allowsInstancing());
        reloaded.setSortMode(MeshSortMode.NONE);
        assertTrue(helper, "and only stops when sorting is off", reloaded.allowsInstancing());
        helper.succeed();
    }

    /**
     * The deformation-cache setting survives a round trip, <b>and is written by name</b>.
     *
     * <p>⚠️ Both halves matter and the second is the one that bites. LDLib2 persists an enum through
     * {@code getSerializedName()}, so what lands in the prefab is the word, not the ordinal — which
     * is what makes reordering the constants safe and renaming one of them silently reset every
     * saved character to {@code AUTO}. A default-valued round trip proves nothing about either, so
     * this one sets the values that are not the default.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void skinnedRendererCarriesItsDeformCacheSetting(GameTestHelper helper) {
        registerTypes();
        ESObject root = rigWithBone();
        SkinnedMeshRendererComponent renderer = root.addComponent(new SkinnedMeshRendererComponent());
        assertEq(helper, "the default is automatic", DeformCacheUsage.AUTO, renderer.deformCacheUsage());

        renderer.setDeformCacheUsage(DeformCacheUsage.DISABLED);
        CompoundTag tag = renderer.serialize();
        assertEq(helper, "written as its name, not its ordinal", "disabled", tag.getString("deformCache"));

        SkinnedMeshRendererComponent reloaded = (SkinnedMeshRendererComponent) roundTrip(helper, renderer);
        assertEq(helper, "and comes back the same", DeformCacheUsage.DISABLED, reloaded.deformCacheUsage());

        renderer.setDeformCacheUsage(DeformCacheUsage.ENABLED);
        assertEq(
                helper,
                "and so does the other one",
                DeformCacheUsage.ENABLED,
                ((SkinnedMeshRendererComponent) roundTrip(helper, renderer)).deformCacheUsage());
        helper.succeed();
    }

    /** Every bounds setting of a renderer (doc 62 §7), and the two only a skinned one has, as written. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void skinnedRendererCarriesItsBoundsSettings(GameTestHelper helper) {
        registerTypes();
        ESObject root = rigWithBone();
        SkinnedMeshRendererComponent renderer = root.addComponent(new SkinnedMeshRendererComponent());
        com.lowdragmc.entitystudio.runtime.prefab.BoundsSettings bounds = renderer.boundsSettings();
        bounds.useCustomBounds = true;
        bounds.customCenter.set(0.5f, 1.25f, -2f);
        bounds.customSize.set(3f, 4.5f, 0.75f);
        bounds.neverCulled = true;
        bounds.neverDistanceCull = true;
        bounds.minDrawDistance = 2.5f;
        renderer.setBoundsScale(1.75f);
        renderer.setCullDistance(48f);
        renderer.setUseFixedSkelBounds(true);
        renderer.setConsiderAllBodiesForBounds(true);

        SkinnedMeshRendererComponent reloaded = (SkinnedMeshRendererComponent) roundTrip(helper, renderer);
        com.lowdragmc.entitystudio.runtime.prefab.BoundsSettings back = reloaded.boundsSettings();
        assertTrue(helper, "custom bounds on", back.useCustomBounds);
        assertTrue(helper, "custom center", back.customCenter.equals(0.5f, 1.25f, -2f));
        assertTrue(helper, "custom size", back.customSize.equals(3f, 4.5f, 0.75f));
        assertEq(helper, "bounds scale", 1.75f, back.boundsScale, 1e-6f);
        assertTrue(helper, "never culled", back.neverCulled);
        assertTrue(helper, "never distance culled", reloaded.neverDistanceCull());
        assertEq(helper, "max draw distance", 48f, reloaded.desiredMaxDrawDistance(), 1e-6f);
        assertEq(helper, "min draw distance", 2.5f, reloaded.minDrawDistance(), 1e-6f);
        assertTrue(helper, "fixed skel bounds", reloaded.useFixedSkelBounds());
        assertTrue(helper, "all bodies for bounds", reloaded.considerAllBodiesForBounds());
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
        animation.setBones(new ESObject[] {bone});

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
        blueprint.setBones(new ESObject[] {bone});

        AnimationBlueprintComponent reloaded = (AnimationBlueprintComponent) roundTrip(helper, blueprint);
        assertEq(helper, "blueprint", "file(Locomotion.es_abp)", reloaded.blueprintRef());
        assertEq(helper, "skeleton", "file(Rig.es_skeleton)", reloaded.skeletonRef());
        assertEq(helper, "layers", List.of("file(Sword.es_abp)"), reloaded.layerRefs());
        assertEq(helper, "rig survived", 1, reloaded.bones().length);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A blank Layers row survives being added.</b> The list editor hands the component a
     * blank row the instant someone clicks "+", so a setter that dropped empty entries deleted the
     * row before it could be filled — the Layers list could not be added to at all, and the row
     * vanished under the cursor with nothing logged.
     *
     * <p>The filtering it was doing belongs where the refs are <i>used</i>, not where they are
     * stored: a half-written list is a normal state of an editor field. Pinned here rather than in
     * the UI test because this is the component's contract, and the UI only exposed it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUnfilledLayerRowIsKeptSoItCanBeFilledIn(GameTestHelper helper) {
        registerTypes();
        AnimationBlueprintComponent blueprint = rigWithBone().addComponent(new AnimationBlueprintComponent());

        blueprint.setLayerRefs(List.of(""));
        assertEq(helper, "the blank row the '+' button adds is still there", List.of(""), blueprint.layerRefs());

        blueprint.setLayerRefs(List.of("file(Sword.es_abp)", ""));
        assertEq(
                helper,
                "and so is a blank one beside a filled one",
                List.of("file(Sword.es_abp)", ""),
                blueprint.layerRefs());

        // duplicates are the author's to see too — they are collapsed where they are linked
        blueprint.setLayerRefs(List.of("file(Sword.es_abp)", "file(Sword.es_abp)"));
        assertEq(
                helper,
                "a duplicate row is not silently deleted either",
                List.of("file(Sword.es_abp)", "file(Sword.es_abp)"),
                blueprint.layerRefs());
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
        renderer.setBones(new ESObject[] {bone});
        ESObject hand = new ESObject("Hand");
        bone.addChild(hand);
        hand.addComponent(new MeshRendererComponent()).setMeshName("file(sword)");

        ESObject reloaded = ESObject.deserialize(root.serialize());
        assertEq(helper, "tree shape", 1, reloaded.childObjects().size());

        SkinnedMeshRendererComponent reloadedRenderer = reloaded.getComponent(SkinnedMeshRendererComponent.class);
        assertTrue(helper, "renderer survived", reloadedRenderer != null);
        assertEq(helper, "mesh", "file(body)", reloadedRenderer.meshName());
        assertEq(helper, "rig", 1, reloadedRenderer.bones().length);

        ESObject reloadedHand = reloaded.findByName("Hand");
        assertTrue(helper, "hand survived", reloadedHand != null);
        assertEq(
                helper,
                "a component two levels down",
                "file(sword)",
                reloadedHand.getComponent(MeshRendererComponent.class).meshName());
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
        for (String type : new String[] {
            "mesh_renderer", "skinned_mesh_renderer", "animation", "animation_blueprint", "character_movement"
        }) {
            assertTrue(
                    helper,
                    "the server can build a '" + type + "'",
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
        object.addComponent(new MeshRendererComponent()).setMeshName("file(known)");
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
        assertEq(
                helper,
                "the known one is itself",
                "mesh_renderer",
                reloaded.components().getFirst().type());
        assertEq(
                helper,
                "and the unknown one still reports its own type",
                "from_a_mod_we_do_not_have",
                reloaded.components().get(1).type());

        // the half that matters: saving it again must not have thrown the payload away
        CompoundTag written = reloaded.serialize();
        net.minecraft.nbt.ListTag components = written.getList("components", net.minecraft.nbt.Tag.TAG_COMPOUND);
        assertEq(helper, "both are written back", 2, components.size());
        CompoundTag round = components.getCompound(1);
        assertEq(helper, "under the original type", "from_a_mod_we_do_not_have", round.getString("type"));
        assertEq(
                helper,
                "with its data intact",
                "do not lose me",
                round.getCompound("data").getString("secret"));
        assertEq(helper, "all of it", 7, round.getCompound("data").getInt("count"));
        helper.succeed();
    }

    /**
     * The item renderer carries a whole stack — <b>data components included</b>.
     *
     * <p>⚠️ The components are the half worth asserting: an item alone round-trips through any
     * accessor that knows the registry, while a damaged, renamed stack is what says the stack codec
     * is in use rather than an item id.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void itemRendererCarriesTheWholeStack(GameTestHelper helper) {
        registerTypes();
        var renderer = new com.lowdragmc.entitystudio.runtime.prefab.ItemRendererComponent();
        assertTrue(
                helper,
                "it draws nothing until something is chosen",
                renderer.stackFor(null).isEmpty());
        assertEq(
                helper,
                "the display context starts at the identity",
                net.minecraft.world.item.ItemDisplayContext.NONE,
                renderer.displayContext());

        var stack = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_SWORD);
        stack.setDamageValue(42);
        stack.set(
                net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal("Keeper"));
        renderer.setStack(stack);
        renderer.setDisplayContext(net.minecraft.world.item.ItemDisplayContext.THIRD_PERSON_RIGHT_HAND);

        CompoundTag tag = renderer.serialize();
        assertEq(
                helper,
                "the display context is written by name",
                "thirdperson_righthand",
                tag.getString("displayContext"));

        var reloaded = (com.lowdragmc.entitystudio.runtime.prefab.ItemRendererComponent) roundTrip(helper, renderer);
        assertTrue(
                helper,
                "the stack came back whole",
                net.minecraft.world.item.ItemStack.matches(stack, reloaded.stackFor(null)));
        assertEq(helper, "the damage with it", 42, reloaded.stackFor(null).getDamageValue());
        assertEq(
                helper,
                "and the display context",
                net.minecraft.world.item.ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,
                reloaded.displayContext());
        helper.succeed();
    }

    /**
     * The inventory renderer carries which slot it reads, <b>by name</b>, and the container index
     * beside it.
     *
     * <p>⚠️ The index is persisted without being configurable — its row is built by hand — which is
     * exactly the shape that silently stops being saved if the annotation is tidied away.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void inventoryRendererCarriesItsSlot(GameTestHelper helper) {
        registerTypes();
        var renderer = new com.lowdragmc.entitystudio.runtime.prefab.InventoryRendererComponent();
        assertEq(
                helper,
                "it starts at the main hand",
                com.lowdragmc.entitystudio.runtime.prefab.EntityItemSlot.MAIN_HAND,
                renderer.slot());

        renderer.setSlot(com.lowdragmc.entitystudio.runtime.prefab.EntityItemSlot.CONTAINER);
        renderer.setContainerSlot(17);
        CompoundTag tag = renderer.serialize();
        assertEq(helper, "the slot is written by name", "container", tag.getString("slot"));
        assertEq(helper, "and the index beside it", 17, tag.getInt("containerSlot"));

        var reloaded =
                (com.lowdragmc.entitystudio.runtime.prefab.InventoryRendererComponent) roundTrip(helper, renderer);
        assertEq(
                helper,
                "the slot came back",
                com.lowdragmc.entitystudio.runtime.prefab.EntityItemSlot.CONTAINER,
                reloaded.slot());
        assertEq(helper, "and the index", 17, reloaded.containerSlot());
        helper.succeed();
    }

    /** The block renderer carries a whole state, not just which block it is. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void blockRendererCarriesTheWholeState(GameTestHelper helper) {
        registerTypes();
        var renderer = new com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent();
        assertTrue(helper, "nothing is chosen to begin with", renderer.blockState() == null);

        // ⚠️ A state that is NOT the block's default: an accessor that wrote only the block id would
        // round-trip a default-state test perfectly and lose every property an author set.
        var state = net.minecraft.world.level.block.Blocks.OAK_LOG
                .defaultBlockState()
                .setValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS, net.minecraft.core.Direction.Axis.X);
        renderer.setBlockState(state);

        var reloaded = (com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent) roundTrip(helper, renderer);
        assertEq(helper, "the state came back", state, reloaded.blockState());
        assertEq(
                helper,
                "the property with it",
                net.minecraft.core.Direction.Axis.X,
                reloaded.blockState().getValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS));

        // and back to nothing, which LDLib2 writes as a null rather than dropping the field
        reloaded.setBlockState(null);
        var cleared = (com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent) roundTrip(helper, reloaded);
        assertTrue(helper, "clearing it survives too", cleared.blockState() == null);
        helper.succeed();
    }

    /**
     * {@code copy} is a copy, not a share: it goes through the same NBT and keeps every id, so an
     * instance's rig, resolved against the instance, finds the instance's own bones rather than the
     * template's — with no rewriting at all.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCopysRigResolvesToItsOwnBones(GameTestHelper helper) {
        registerTypes();
        ESObject template = new ESObject("Character");
        ESObject bone = new ESObject("Hips");
        template.addChild(bone);
        SkinnedMeshRendererComponent renderer = template.addComponent(new SkinnedMeshRendererComponent());
        renderer.setBones(new ESObject[] {bone});

        ESObject instance = template.copy();
        SkinnedMeshRendererComponent copied = instance.getComponent(SkinnedMeshRendererComponent.class);
        assertTrue(helper, "renderer was copied", copied != null);
        assertEq(helper, "rig length", 1, copied.bones().length);

        ESObject copiedBone = copied.bones()[0].resolve(instance);
        assertTrue(helper, "the copy's rig resolves inside the copy", copiedBone != null);
        assertTrue(helper, "and not at the template's bone", copiedBone != bone);
        assertEq(helper, "the copy's bone is the same bone, by id", bone.uuid(), copiedBone.uuid());
        helper.succeed();
    }

    /**
     * {@code copyWithNewIds} hands every object a new id, so a rig that still named the old ones
     * would resolve to nothing — or, in a tree that also holds the original, to the original's bones.
     * The rig is an annotated array of references, re-pointed on the saved data with no help from
     * the renderer ({@code ESReferences}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCopyWithNewIdsRepointsTheRigAtItsOwnBones(GameTestHelper helper) {
        registerTypes();
        ESObject template = new ESObject("Character");
        ESObject bone = new ESObject("Hips");
        template.addChild(bone);
        SkinnedMeshRendererComponent renderer = template.addComponent(new SkinnedMeshRendererComponent());
        renderer.setBones(new ESObject[] {bone});
        renderer.setRootBoneRef(new com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef(bone));

        ESObject duplicate = template.copyWithNewIds();
        ESObject newBone = duplicate.findByName("Hips");
        assertTrue(helper, "the bone has an id of its own", !bone.uuid().equals(newBone.uuid()));

        SkinnedMeshRendererComponent copied = duplicate.getComponent(SkinnedMeshRendererComponent.class);
        assertTrue(
                helper,
                "the rig follows the bone: bones[0] resolves to the new one",
                copied.bones()[0].resolve(duplicate) == newBone);
        assertTrue(helper, "and so does the root bone", copied.rootBone().resolve(duplicate) == newBone);
        assertTrue(helper, "and the template still points at its own", renderer.bones()[0].resolve(template) == bone);
        helper.succeed();
    }
    /**
     * Every authored field of a world UI survives a save and a load.
     *
     * <p>A GameTest and not a JUnit one for the reason at the top of this class, and present at all
     * because a component type that reaches the registry reaches save files: an unregistered or
     * mis-serialised one is dropped on load <b>and its data with it</b>, silently.
     *
     * <p>⚠️ Every field is set to something that is <b>not its default</b>. A round trip that only
     * ever compares defaults passes just as happily when the serialiser writes nothing at all.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void worldUiCarriesEveryAuthoredField(GameTestHelper helper) {
        registerTypes();
        ESObject root = new ESObject("Anchor");
        WorldUIComponent ui = root.addComponent(new WorldUIComponent());
        ui.setTemplate(com.lowdragmc.entitystudio.runtime.prefab.AssetRef.of("file(Plate.ui)"));
        ui.setDrawSize(96, 40);
        ui.setDrawAtDesiredSize(true);
        ui.setPivot(0.25f, 0.75f);
        ui.setPixelsPerBlock(64f);
        ui.setFacing(WorldUIFacing.BILLBOARD_Y);
        ui.setDepthTest(false);
        ui.setTwoSided(false);
        ui.setCullDistance(12f);
        ui.setRedrawInterval(0.25f);
        ui.setTickMode(WorldUITickMode.DISABLED);
        ui.setManuallyRedraw(true);
        ui.setBlendMode(WorldUIBlendMode.MASKED);
        ui.setGeometry(new WorldUIGeometry.Cylinder(90f));
        // floats a byte cannot hold, and an intensity: the colour is kept as written, not quantised (doc 49)
        ui.setTintColorAndOpacity(new com.lowdragmc.lowdraglib2.math.HDRColor(0.3f, 0.6f, 0.123f, 0.5f, 2f));
        ui.setBackgroundColor(new com.lowdragmc.lowdraglib2.math.HDRColor(0.0625f, 0.125f, 0.1875f, 0.25f, 1f));

        WorldUIComponent reloaded = (WorldUIComponent) roundTrip(helper, ui);
        assertEq(helper, "template", "file(Plate.ui)", reloaded.template().ref());
        assertEq(helper, "draw width", 96, reloaded.drawWidth());
        assertEq(helper, "draw height", 40, reloaded.drawHeight());
        assertTrue(helper, "draw at desired size", reloaded.drawAtDesiredSize());
        assertEq(helper, "pivot x", 0.25f, reloaded.pivotX(), 1e-6f);
        assertEq(helper, "pivot y", 0.75f, reloaded.pivotY(), 1e-6f);
        assertEq(helper, "pixels per block", 64f, reloaded.pixelsPerBlock(), 1e-6f);
        assertEq(helper, "facing", WorldUIFacing.BILLBOARD_Y, reloaded.facing());
        assertTrue(helper, "depth test off", !reloaded.depthTest());
        assertTrue(helper, "two sided off", !reloaded.twoSided());
        assertEq(helper, "max distance", 12f, reloaded.desiredMaxDrawDistance(), 1e-6f);
        assertEq(helper, "redraw interval", 0.25f, reloaded.redrawInterval(), 1e-6f);
        assertEq(helper, "tick mode", WorldUITickMode.DISABLED, reloaded.tickMode());
        assertTrue(helper, "manually redraw", reloaded.manuallyRedraw());
        assertEq(helper, "blend mode", WorldUIBlendMode.MASKED, reloaded.blendMode());
        assertTrue(helper, "geometry", reloaded.geometry() instanceof WorldUIGeometry.Cylinder);
        assertEq(helper, "cylinder arc", 90f, ((WorldUIGeometry.Cylinder) reloaded.geometry()).arcAngle(), 1e-6f);
        assertEq(
                helper,
                "tint",
                new com.lowdragmc.lowdraglib2.math.HDRColor(0.3f, 0.6f, 0.123f, 0.5f, 2f),
                reloaded.tintColorAndOpacity());
        assertEq(
                helper,
                "background",
                new com.lowdragmc.lowdraglib2.math.HDRColor(0.0625f, 0.125f, 0.1875f, 0.25f, 1f),
                reloaded.backgroundColor());
        helper.succeed();
    }

    /** A geometry a mod registers, with a setting of its own. */
    public static final class TestDome extends WorldUIGeometry {
        static final String ID = "entitystudio:test_dome";

        @com.lowdragmc.lowdraglib2.syncdata.annotation.Persisted
        float bulge = 0.25f;

        @Override
        public String id() {
            return ID;
        }

        @Override
        public void emit(Canvas canvas, Sink sink) {
            strip(sink, canvas.left(), 0f, canvas.right(), 0f, canvas.top(), canvas.bottom(), 0f, 1f);
        }
    }

    /**
     * A geometry registered in Java is saved as its id and its own fields, and comes back as its own
     * kind with its own settings — the open registry is only worth having if a mod's shape survives a
     * save the way a built-in does.
     *
     * <p>And one whose mod has gone loads flat rather than taking the component down with it: the
     * World UI keeps every other setting and still shows its interface.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void worldUiGeometryFromJavaSurvivesASave(GameTestHelper helper) {
        registerTypes();
        WorldUIGeometries.register(TestDome.ID, TestDome::new);
        ESObject root = new ESObject("Anchor");
        WorldUIComponent ui = root.addComponent(new WorldUIComponent());
        TestDome dome = new TestDome();
        dome.bulge = 0.75f;
        ui.setGeometry(dome);
        ui.setDrawSize(96, 40);

        WorldUIComponent reloaded = (WorldUIComponent) roundTrip(helper, ui);
        assertTrue(helper, "a dome again", reloaded.geometry() instanceof TestDome);
        assertEq(helper, "with its own setting", 0.75f, ((TestDome) reloaded.geometry()).bulge, 1e-6f);
        assertTrue(helper, "an instance of its own, not the saved component's", reloaded.geometry() != dome);

        CompoundTag orphaned = ui.serialize();
        orphaned.getCompound("geometry").putString("id", "gone:mod_shape");
        WorldUIComponent flat = new WorldUIComponent();
        root.addComponent(flat);
        flat.deserialize(orphaned);
        assertEq(
                helper,
                "an unregistered geometry loads flat",
                WorldUIGeometry.Plane.ID,
                flat.geometry().id());
        assertEq(helper, "and the rest of the component is intact", 96, flat.drawWidth());
        helper.succeed();
    }

    /**
     * The redraw counter is <b>not</b> part of the document.
     *
     * <p>{@code requestRenderUpdate()} is a message to whichever machine has a screen, not authored state.
     * Persisting it would put a number that changes every time a readout updates into the prefab
     * file, so opening an editor on a running world would show it permanently dirty.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void worldUiRedrawRequestsAreNotSaved(GameTestHelper helper) {
        registerTypes();
        ESObject root = new ESObject("Anchor");
        WorldUIComponent ui = root.addComponent(new WorldUIComponent());
        CompoundTag before = ui.serialize();
        ui.requestRenderUpdate();
        ui.requestRenderUpdate();
        assertEq(helper, "the counter did move", 2, ui.redrawRequests());
        assertEq(helper, "but nothing was written", before, ui.serialize());
        helper.succeed();
    }
}
