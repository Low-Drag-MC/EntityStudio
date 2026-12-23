package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.*;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceRecord;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import java.io.File;
import java.util.*;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Nested prefabs through the loader's cache over real files and real registered components (doc 42 §4).
 * Each test writes its prefabs under its own namespace and deletes them after.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PrefabNestingGameTest {

    private PrefabNestingGameTest() {}

    private static final String NAMESPACE = "estest_nesting";

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(NAMESPACE, path);
    }

    private static void write(ResourceLocation id, ESObject root) {
        if (!PrefabLoader.write(id, root)) {
            throw new IllegalStateException("could not write " + id);
        }
    }

    /**
     * Moves a file's modification time on by a few seconds: {@code lastModified} is second-granular
     * on some filesystems, and two writes inside one second would look like one.
     */
    private static void touch(ResourceLocation id, int seconds) {
        File file = PrefabLoader.fileFor(id);
        if (!file.setLastModified(file.lastModified() + seconds * 1000L)) {
            throw new IllegalStateException("could not move the time of " + file);
        }
    }

    private static void delete(ResourceLocation... ids) {
        for (ResourceLocation id : ids) {
            File file = PrefabLoader.fileFor(id);
            if (file.isFile() && !file.delete()) {
                EntityStudio.LOGGER.warn("[estest] could not delete {}", file);
            }
        }
    }

    private static ESObject swordWithMaterials(String... materials) {
        ESObject sword = new ESObject("sword");
        sword.addComponent(new MeshRendererComponent()).setMaterials(materials);
        sword.addChild(new ESObject("blade"));
        return sword;
    }

    /** A knight holding one occurrence of {@code sword}, placed the way an author places one. */
    private static ESObject knightHolding(ResourceLocation sword, PrefabLoader.Cache library) {
        ESObject knight = new ESObject("knight");
        ESObject hand = new ESObject("hand");
        knight.addChild(hand);
        if (PrefabUtility.instantiatePrefab(hand, sword, library) == null) {
            throw new IllegalStateException(sword + " did not place");
        }
        return knight;
    }

    private static String[] materialsOf(ESObject knight) {
        return knight.findByName("sword")
                .getComponent(MeshRendererComponent.class)
                .materials();
    }

    /**
     * Two sides, one answer. The server and the client each read the knight and place its
     * sword with their own cache; every object and component of the two copies has to answer to the
     * same id, or a reference sent between the sides names nothing on the other one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void twoSidesPlaceANestedPrefabFromDiskTheSameWay(GameTestHelper helper) {
        ESCommonComponents.register();
        ResourceLocation sword = id("sides_sword");
        ResourceLocation knight = id("sides_knight");
        try {
            ESObject swordRoot = swordWithMaterials("a", "b", "c");
            write(sword, swordRoot);
            write(knight, knightHolding(sword, new PrefabLoader.Cache()));

            ESObject server = new PrefabLoader.Cache().template(knight).copy();
            ESObject client = new PrefabLoader.Cache().template(knight).copy();

            List<String> serverIds = new ArrayList<>();
            List<String> clientIds = new ArrayList<>();
            server.forEachInSubtree(object -> serverIds.add(identity(object)));
            client.forEachInSubtree(object -> clientIds.add(identity(object)));
            assertEq(helper, "every object and component answers to the same id on both sides", serverIds, clientIds);
            assertTrue(helper, "the sword is placed, not merely named", server.findByName("blade") != null);
            assertTrue(
                    helper,
                    "under an id of this occurrence, not the sword file's own",
                    !server.findByName("blade")
                            .uuid()
                            .equals(swordRoot.findByName("blade").uuid()));
            assertTrue(
                    helper,
                    "and a copy of it is plain — the world knows nothing of where it came from",
                    server.findByName("blade").prefabLink() == null);
        } finally {
            delete(sword, knight);
        }
        helper.succeed();
    }

    private static String identity(ESObject object) {
        StringBuilder out = new StringBuilder(object.name()).append('=').append(object.uuid());
        for (ESComponent component : object.components()) {
            out.append(' ').append(component.type()).append('=').append(component.id());
        }
        return out.toString();
    }

    /**
     * Saving the sword reaches the knight, although the knight's own file never moved: its
     * template was built from both files, and is rebuilt when either changes.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void savingANestedPrefabReachesThePrefabThatHoldsIt(GameTestHelper helper) {
        ESCommonComponents.register();
        ResourceLocation sword = id("reach_sword");
        ResourceLocation knight = id("reach_knight");
        try {
            ESObject swordRoot = swordWithMaterials("a", "b", "c");
            write(sword, swordRoot);
            PrefabLoader.Cache library = new PrefabLoader.Cache();
            write(knight, knightHolding(sword, library));
            assertEq(
                    helper,
                    "the knight's sword as saved",
                    List.of("a", "b", "c"),
                    Arrays.asList(materialsOf(library.template(knight))));

            swordRoot.getComponent(MeshRendererComponent.class).setMaterials(new String[] {"x", "y", "z"});
            write(sword, swordRoot);
            touch(sword, 3);

            assertEq(
                    helper,
                    "the knight's sword after the sword was saved again",
                    List.of("x", "y", "z"),
                    Arrays.asList(materialsOf(library.template(knight))));
        } finally {
            delete(sword, knight);
        }
        helper.succeed();
    }

    /**
     * What one side saves the other sees at once, though it looked at the file this very tick: the editor's save reaches
     * the server's next spawn. A file put there by another program is seen at once by a reload.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSaveOrAReloadIsSeenByTheOtherSideAtOnce(GameTestHelper helper) {
        ESCommonComponents.register();
        ResourceLocation sword = id("at_once_sword");
        try {
            ESObject root = swordWithMaterials("a");
            write(sword, root);
            touch(sword, -9);
            PrefabLoader.Cache server = new PrefabLoader.Cache();
            PrefabLoader.Cache client = new PrefabLoader.Cache();
            assertEq(helper, "as first saved", List.of("a"), materials(server.template(sword)));

            root.getComponent(MeshRendererComponent.class).setMaterials(new String[] {"b"});
            assertTrue(helper, "saved", client.write(sword, PrefabFile.toTag(root)));
            assertEq(helper, "saved by the other side", List.of("b"), materials(server.template(sword)));

            ESObject before = server.template(sword);
            touch(sword, 3);
            ESAssets.reloaded();
            assertTrue(helper, "looked at again by a reload", server.template(sword) != before);
        } finally {
            delete(sword);
        }
        helper.succeed();
    }

    private static List<String> materials(ESObject sword) {
        return Arrays.asList(sword.getComponent(MeshRendererComponent.class).materials());
    }

    /**
     * One material slot, overridden in the knight, is one change — and the other slots go on
     * following the sword. The materials are an annotated array that LDLib2 writes, so this is the
     * positional override of doc 42 §5.2 on the shape the game really saves.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anOverriddenMaterialSlotIsOneChangeAndTheRestFollowTheSource(GameTestHelper helper) {
        ESCommonComponents.register();
        ResourceLocation sword = id("slot_sword");
        ResourceLocation knight = id("slot_knight");
        try {
            ESObject swordRoot = swordWithMaterials("a", "b", "c");
            write(sword, swordRoot);
            PrefabLoader.Cache library = new PrefabLoader.Cache();
            write(knight, knightHolding(sword, library));

            ESObject opened = PrefabFile.fromTag(new PrefabFile(PrefabLoader.fileFor(knight)).readTag(), library);
            opened.findByName("sword")
                    .getComponent(MeshRendererComponent.class)
                    .setMaterials(new String[] {"a", "gold", "c"});
            write(knight, opened);
            touch(knight, 3);

            CompoundTag saved = new PrefabFile(PrefabLoader.fileFor(knight)).readTag();
            CompoundTag hand = saved.getCompound("root")
                    .getList("children", Tag.TAG_COMPOUND)
                    .getCompound(0);
            PrefabInstanceRecord record = PrefabInstanceRecord.read(
                    hand.getList("children", Tag.TAG_COMPOUND).getCompound(0));
            assertTrue(helper, "the sword is saved as a record", record != null);
            assertEq(
                    helper,
                    "and the knight's change to it is one change: " + record.write(),
                    1,
                    record.modified().size());

            // the SAME sword edited and saved again, as its author would — a new tree would be new
            // ids, and an override of an object the sword no longer has is kept but not applied
            swordRoot.getComponent(MeshRendererComponent.class).setMaterials(new String[] {"x", "y", "z"});
            write(sword, swordRoot);
            touch(sword, 6);
            assertEq(
                    helper,
                    "the knight's slot stays gold while the others follow the sword",
                    List.of("x", "gold", "z"),
                    Arrays.asList(materialsOf(library.template(knight))));
        } finally {
            delete(sword, knight);
        }
        helper.succeed();
    }

    /**
     * A script's variable values are a map: overriding one in the knight, or clearing them all, must
     * leave the variables the sword sets later following the sword.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptVariableOverrideIsOneVariableAndTheRestFollowTheSource(GameTestHelper helper) {
        ESCommonComponents.register();
        ResourceLocation sword = id("variables_sword");
        ResourceLocation knight = id("variables_knight");
        ResourceLocation cleared = id("variables_cleared");
        try {
            ESObject swordRoot = new ESObject("sword");
            swordRoot.addComponent(new ScriptComponent());
            write(sword, swordRoot);
            PrefabLoader.Cache library = new PrefabLoader.Cache();

            ESObject knightRoot = knightHolding(sword, library);
            setVariables(knightRoot.findByName("sword"), "damage");
            write(knight, knightRoot);

            setVariables(swordRoot, "critChance", "range");
            write(sword, swordRoot);
            touch(sword, 3);
            ESObject clearedRoot = knightHolding(sword, library);
            setVariables(clearedRoot.findByName("sword"));
            write(cleared, clearedRoot);

            setVariables(swordRoot, "critChance", "range", "speed");
            write(sword, swordRoot);
            touch(sword, 6);
            assertEq(
                    helper,
                    "the knight keeps its variable and gains the sword's",
                    Set.of("damage", "critChance", "range", "speed"),
                    variablesOf(library.template(knight)));
            assertEq(
                    helper,
                    "the knight that cleared the sword's values still gains a new one",
                    Set.of("speed"),
                    variablesOf(library.template(cleared)));
        } finally {
            delete(sword, knight, cleared);
        }
        helper.succeed();
    }

    /** Sets exactly these variable values on the object's script, as the Inspector's rows store them. */
    private static void setVariables(ESObject object, String... names) {
        var script = object.getComponent(ScriptComponent.class);
        CompoundTag data = script.serialize();
        CompoundTag values = new CompoundTag();
        for (String name : names) {
            CompoundTag value = new CompoundTag();
            value.putFloat("value", name.length());
            values.put(name, value);
        }
        data.put("_additional", values);
        script.deserialize(data);
    }

    private static Set<String> variablesOf(ESObject root) {
        return root.findByName("sword").getComponent(ScriptComponent.class).overriddenVariables();
    }

    /**
     * A rig nested twice is rigged to its own bones, twice. The renderer's bones are an
     * annotated array of references, re-pointed on the saved data when the sword is placed — so the
     * sword in the left hand must not be deformed by the right sword's grip.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRigNestedTwiceIsRiggedToItsOwnBonesTwice(GameTestHelper helper) {
        ESCommonComponents.register();
        ResourceLocation sword = id("rig_sword");
        ResourceLocation knight = id("rig_knight");
        try {
            ESObject swordRoot = new ESObject("sword");
            ESObject grip = new ESObject("grip");
            swordRoot.addChild(grip);
            SkinnedMeshRendererComponent renderer = swordRoot.addComponent(new SkinnedMeshRendererComponent());
            renderer.setBones(new ESObject[] {grip});
            renderer.setRootBoneRef(new ESObjectRef(grip));
            write(sword, swordRoot);

            PrefabLoader.Cache library = new PrefabLoader.Cache();
            ESObject knightRoot = new ESObject("knight");
            for (String hand : new String[] {"hand.L", "hand.R"}) {
                ESObject mount = new ESObject(hand);
                knightRoot.addChild(mount);
                PrefabUtility.instantiatePrefab(mount, sword, library);
            }
            write(knight, knightRoot);

            ESObject instance = library.template(knight).copy();
            for (String hand : new String[] {"hand.L", "hand.R"}) {
                ESObject placed = instance.findByName(hand).childObjects().getFirst();
                ESObject ownGrip = placed.findByName("grip");
                SkinnedMeshRendererComponent rig = placed.getComponent(SkinnedMeshRendererComponent.class);
                assertTrue(
                        helper,
                        "the sword on " + hand + " has its root bone on its own grip",
                        rig.rootBone().resolve(instance) == ownGrip);
                assertTrue(helper, "and its bones too", rig.bones()[0].resolve(instance) == ownGrip);
            }
            UUID left = instance.findByName("hand.L")
                    .childObjects()
                    .getFirst()
                    .findByName("grip")
                    .uuid();
            UUID right = instance.findByName("hand.R")
                    .childObjects()
                    .getFirst()
                    .findByName("grip")
                    .uuid();
            assertTrue(helper, "two grips, two ids", !left.equals(right));
        } finally {
            delete(sword, knight);
        }
        helper.succeed();
    }
}
