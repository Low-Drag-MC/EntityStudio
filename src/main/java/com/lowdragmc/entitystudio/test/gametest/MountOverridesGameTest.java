package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.ESMounts;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.MountOverrides;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/** A mount's overrides of its prefab (doc 65 §10.18, §10.19) applied to the tree it builds. */
@GameTestHolder(EntityStudio.MODID)
public final class MountOverridesGameTest {

    private MountOverridesGameTest() {}

    static final ResourceLocation LAMP = ResourceLocation.fromNamespaceAndPath("estest", "override_lamp");
    static final ResourceLocation SHADED_LAMP = ResourceLocation.fromNamespaceAndPath("estest", "override_lamp_shaded");
    static final String MOUNT = "body";

    /**
     * Serves the lamp as the same object on every lookup, as a library does. A fixture made afresh per lookup would
     * give each tree other ids than the overrides name.
     */
    static ESObject installLamp() {
        ESAssets.installServer(Lamp.LIBRARY);
        return Lamp.PLAIN;
    }

    /** The lamp with a "Shade" child carrying its own walk ({@link #SHADED_LAMP}). */
    static ESObject installShadedLamp() {
        ESAssets.installServer(Lamp.LIBRARY);
        return Lamp.SHADED;
    }

    static final ResourceLocation PLAYING_LAMP =
            ResourceLocation.fromNamespaceAndPath("estest", "override_lamp_playing");
    static final ResourceLocation PLAYING_LANTERN =
            ResourceLocation.fromNamespaceAndPath("estest", "override_lantern_playing");
    static final String LAMP_BLUEPRINT = "estest:override_lamp_glow";
    static final String LANTERN_BLUEPRINT = "estest:override_lantern_flicker";

    /**
     * For {@link #PLAYING_LAMP} and {@link #PLAYING_LANTERN}: each has one blueprint component, in the same slot,
     * saving which blueprint it plays. The blueprints themselves are not served; a server plays none.
     */
    static void installPlayingLamps() {
        ESAssets.installServer(Lamp.LIBRARY);
    }

    /** The blueprint component on {@code body}'s {@link #MOUNT}; null without a tree. */
    @Nullable
    static AnimationBlueprintComponent blueprintOf(Entity body) {
        PrefabInstance tree = ESEntityRuntime.instance(body, MOUNT);
        return tree == null ? null : tree.root().getComponent(AnimationBlueprintComponent.class);
    }

    /**
     * Shared by every test: tests run side by side, and a lamp made per test (or changed by one) would put a template
     * with other ids under another test's overrides.
     */
    private static final class Lamp {

        static final ESObject PLAIN = make(false);
        static final ESObject SHADED = make(true);
        static final ESObject PLAYING = playing("Lamp", LAMP_BLUEPRINT);
        static final ESObject LANTERN = playing("Lantern", LANTERN_BLUEPRINT);
        static final ESAssets LIBRARY = ESAssets.of(AssetSource.of(ESAssetKinds.PREFAB, Lamp::template));

        @Nullable
        private static ESObject template(String ref) {
            if (LAMP.toString().equals(ref)) {
                return PLAIN;
            }
            if (SHADED_LAMP.toString().equals(ref)) {
                return SHADED;
            }
            if (PLAYING_LAMP.toString().equals(ref)) {
                return PLAYING;
            }
            return PLAYING_LANTERN.toString().equals(ref) ? LANTERN : null;
        }

        private static ESObject playing(String name, String blueprint) {
            ESObject root = new ESObject(name);
            AnimationBlueprintComponent player = new AnimationBlueprintComponent();
            player.setBlueprintRef(blueprint);
            root.addComponent(player);
            return root;
        }

        private static ESObject make(boolean shaded) {
            ESObject root = new ESObject("Lamp");
            WalkForwardComponent walk = new WalkForwardComponent();
            walk.setSpeed(1f);
            root.addComponent(walk);
            root.addComponent(new ControllerComponent());
            if (shaded) {
                ESObject shade = new ESObject("Shade");
                shade.addComponent(new WalkForwardComponent());
                root.addChild(shade);
            }
            return root;
        }
    }

    /** Overrides setting the template's walk speed to {@code speed}. */
    static MountOverrides walkingAt(ESObject template, float speed) {
        WalkForwardComponent walk = template.getComponent(WalkForwardComponent.class);
        WalkForwardComponent changed = new WalkForwardComponent();
        changed.deserialize(walk.serialize());
        changed.setSpeed(speed);
        return MountOverrides.NONE.taking(
                template.uuid(), walk.id(), walk.serialize(), changed.serialize(), List.of(List.of()));
    }

    @Nullable
    static WalkForwardComponent walkOf(Entity body) {
        PrefabInstance tree = ESEntityRuntime.instance(body, MOUNT);
        return tree == null ? null : tree.root().getComponent(WalkForwardComponent.class);
    }

    /**
     * The tree is the prefab with the overrides applied, untouched values the prefab's; it is rebuilt when they change,
     * and the body's save keeps them.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMountsTreeIsItsPrefabChangedAsItSays(GameTestHelper helper) {
        ESObject template = installLamp();
        StudioEntity body = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        IESEntity.of(body).addESMount(new ESMount(MOUNT, LAMP, ESMountFlags.REPLACE, walkingAt(template, 3f)));
        ESLevelRuntime.tick(body);
        PrefabInstance first = ESEntityRuntime.instance(body, MOUNT);
        assertTrue(helper, "a tree made", first != null);
        assertEq(helper, "the speed the mount says", 3f, walkOf(body).speed(), 1e-6f);
        assertTrue(
                helper,
                "a component it says nothing of is the prefab's",
                first.root().getComponent(ControllerComponent.class) != null);
        assertEq(helper, "its ids the prefab's", template.uuid(), first.root().uuid());

        ESLevelRuntime.tick(body);
        assertTrue(helper, "not made again for nothing", ESEntityRuntime.instance(body, MOUNT) == first);

        CompoundTag saved = body.saveWithoutId(new CompoundTag());
        saved.remove(Entity.UUID_TAG);
        StudioEntity loaded = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 1));
        loaded.load(saved);
        ESLevelRuntime.tick(loaded);
        assertEq(helper, "read back from its save as it was", 3f, walkOf(loaded).speed(), 1e-6f);

        IESEntity.of(body).updateESMount(IESEntity.of(body).esMount(MOUNT).withOverrides(walkingAt(template, 5f)));
        ESLevelRuntime.tick(body);
        assertTrue(helper, "made again when they change", ESEntityRuntime.instance(body, MOUNT) != first);
        assertEq(helper, "to the new speed", 5f, walkOf(body).speed(), 1e-6f);

        IESEntity.of(body).updateESMount(IESEntity.of(body).esMount(MOUNT).withOverrides(MountOverrides.NONE));
        ESLevelRuntime.tick(body);
        assertEq(
                helper,
                "the prefab's own once it changes nothing",
                1f,
                walkOf(body).speed(),
                1e-6f);
        helper.succeed();
    }

    /**
     * A change that no longer finds what it changed (the prefab re-authored since) is kept, not lost: the tree is made
     * without it and the body saves it as it was.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aChangeOfSomethingGoneIsKept(GameTestHelper helper) {
        ESObject template = installLamp();
        ESObject gone = new ESObject("Gone");
        WalkForwardComponent other = new WalkForwardComponent();
        gone.addComponent(other);
        WalkForwardComponent changed = new WalkForwardComponent();
        changed.setSpeed(9f);
        MountOverrides overrides = MountOverrides.NONE.taking(
                gone.uuid(), other.id(), other.serialize(), changed.serialize(), List.of(List.of()));
        StudioEntity body = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        IESEntity.of(body).addESMount(new ESMount(MOUNT, LAMP, ESMountFlags.REPLACE, overrides));
        ESLevelRuntime.tick(body);
        assertEq(helper, "made all the same, the prefab's", 1f, walkOf(body).speed(), 1e-6f);
        CompoundTag saved = body.saveWithoutId(new CompoundTag());
        StudioEntity loaded = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 1));
        saved.remove(Entity.UUID_TAG);
        loaded.load(saved);
        assertEq(
                helper,
                "and saved as it was",
                overrides,
                IESEntity.of(loaded).esMount(MOUNT).overrides());
        assertEq(
                helper,
                "the template untouched",
                1f,
                template.getComponent(WalkForwardComponent.class).speed(),
                0f);
        helper.succeed();
    }

    /**
     * Overrides a client's Inspector sets ahead of the server (doc 65 §10.18) are not rebuilt for when the server
     * echoes older ones; a refused or reverted change is. Both sides share this runtime, so it is tested on the server.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTreeSetAheadIsNotMadeAgainForWhatComesBehind(GameTestHelper helper) {
        ESObject template = installLamp();
        StudioEntity body = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        IESEntity.of(body).addESMount(new ESMount(MOUNT, LAMP, ESMountFlags.REPLACE));
        ESLevelRuntime.tick(body);
        ESEntityRuntime runtime = ESEntityRuntime.of(body);
        PrefabInstance tree = ESEntityRuntime.instance(body, MOUNT);
        ESMount declared = IESEntity.of(body).esMount(MOUNT);

        // as a drag does: the value set on the live tree first, then set ahead as built
        walkOf(body).setSpeed(3f);
        MountOverrides first = walkingAt(template, 3f).after(declared.overrides());
        runtime.setAhead(declared.withOverrides(first), true);
        walkOf(body).setSpeed(5f);
        MountOverrides second = walkingAt(template, 5f).after(first);
        runtime.setAhead(declared.withOverrides(second), true);
        ESLevelRuntime.tick(body);
        assertTrue(helper, "not made again for what it was set to", ESEntityRuntime.instance(body, MOUNT) == tree);

        // updateESMount stands in for the server echoing the first
        IESEntity.of(body).updateESMount(declared.withOverrides(first));
        assertTrue(helper, "nothing to build for it", !runtime.waitsToBeBuilt(mounts(body)));
        ESLevelRuntime.tick(body);
        assertTrue(helper, "still not made again", ESEntityRuntime.instance(body, MOUNT) == tree);
        assertEq(helper, "the last value kept", 5f, walkOf(body).speed(), 1e-6f);
        assertEq(
                helper,
                "the mount as set, ahead",
                second,
                runtime.current(MOUNT).overrides());

        IESEntity.of(body).updateESMount(declared.withOverrides(second));
        ESLevelRuntime.tick(body);
        assertTrue(helper, "caught up, not made again", ESEntityRuntime.instance(body, MOUNT) == tree);
        assertEq(
                helper,
                "the server's word again",
                second.revision(),
                runtime.current(MOUNT).overrides().revision());

        walkOf(body).setSpeed(7f);
        runtime.setAhead(declared.withOverrides(walkingAt(template, 7f).after(second)), true);
        runtime.dropAhead(MOUNT);
        ESLevelRuntime.tick(body);
        assertTrue(helper, "made again once refused", ESEntityRuntime.instance(body, MOUNT) != tree);
        assertEq(helper, "as the server has it", 5f, walkOf(body).speed(), 1e-6f);

        // a revert is set ahead but not as built: the live tree still has the old value
        PrefabInstance before = ESEntityRuntime.instance(body, MOUNT);
        runtime.setAhead(declared.withOverrides(MountOverrides.NONE.after(second)), false);
        assertTrue(helper, "a tree to build for it", runtime.waitsToBeBuilt(mounts(body)));
        ESLevelRuntime.tick(body);
        assertTrue(helper, "made again for the revert", ESEntityRuntime.instance(body, MOUNT) != before);
        assertEq(helper, "the prefab's value", 1f, walkOf(body).speed(), 1e-6f);
        helper.succeed();
    }

    /**
     * Components and objects a mount adds or removes (doc 65 §10.19) shape its tree, survive the body's save, and are
     * all the prefab's again once the overrides are cleared.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void partsAMountAddsAndTakesOffAreItsTree(GameTestHelper helper) {
        ESObject template = installShadedLamp();
        ESObject shade = template.childObjects().getFirst();
        WalkForwardComponent walk = template.getComponent(WalkForwardComponent.class);
        ControllerComponent controller = template.getComponent(ControllerComponent.class);

        WalkForwardComponent second = new WalkForwardComponent();
        second.setSpeed(4f);
        ESObject extra = new ESObject("Extra");
        WalkForwardComponent extraWalk = new WalkForwardComponent();
        extraWalk.setSpeed(6f);
        extra.addComponent(extraWalk);
        ESObject inner = new ESObject("Inner");
        WalkForwardComponent innerWalk = new WalkForwardComponent();
        innerWalk.setSpeed(7f);
        MountOverrides overrides = MountOverrides.NONE
                .removingComponent(template.uuid(), controller.id())
                .addingComponent(template.uuid(), walk.id(), ESObject.writeComponent(second))
                .removingObject(shade.uuid(), Set.of(shade.uuid()))
                .addingObject(template.uuid(), shade.uuid(), extra.serialize())
                // nested under the added object: kept inside its save, not as separate additions
                .addingObject(extra.uuid(), null, inner.serialize())
                .addingComponent(inner.uuid(), null, ESObject.writeComponent(innerWalk));

        StudioEntity body = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        IESEntity.of(body).addESMount(new ESMount(MOUNT, SHADED_LAMP, ESMountFlags.REPLACE, overrides));
        ESLevelRuntime.tick(body);
        assertBuiltAsChanged(helper, body, template, shade, extra, "on the body");

        CompoundTag saved = body.saveWithoutId(new CompoundTag());
        saved.remove(Entity.UUID_TAG);
        StudioEntity loaded = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 1));
        loaded.load(saved);
        ESLevelRuntime.tick(loaded);
        assertBuiltAsChanged(helper, loaded, template, shade, extra, "read back from its save");

        IESEntity.of(body).updateESMount(IESEntity.of(body).esMount(MOUNT).withOverrides(MountOverrides.NONE));
        ESLevelRuntime.tick(body);
        ESObject root = ESEntityRuntime.instance(body, MOUNT).root();
        assertTrue(helper, "the controller back", root.getComponent(ControllerComponent.class) != null);
        assertEq(helper, "one walk again", 1, walksOn(root).size());
        assertTrue(helper, "the shade back", root.findByUuid(shade.uuid()) != null);
        assertTrue(helper, "the extra gone", root.findByUuid(extra.uuid()) == null);
        assertEq(helper, "the template untouched", 1, template.childObjects().size());
        helper.succeed();
    }

    private static void assertBuiltAsChanged(
            GameTestHelper helper, Entity body, ESObject template, ESObject shade, ESObject extra, String where) {
        PrefabInstance tree = ESEntityRuntime.instance(body, MOUNT);
        assertTrue(helper, "a tree, " + where, tree != null);
        ESObject root = tree.root();
        assertTrue(helper, "the controller taken off, " + where, root.getComponent(ControllerComponent.class) == null);
        List<WalkForwardComponent> walks = walksOn(root);
        assertEq(helper, "a second walk on it, " + where, 2, walks.size());
        assertEq(helper, "the prefab's first", 1f, walks.get(0).speed(), 1e-6f);
        assertEq(helper, "the added after it", 4f, walks.get(1).speed(), 1e-6f);
        assertTrue(helper, "the shade taken out, " + where, root.findByUuid(shade.uuid()) == null);
        ESObject added = root.findByUuid(extra.uuid());
        assertTrue(helper, "the extra put under it, " + where, added != null && added.parent() == root);
        assertEq(
                helper,
                "with its own component, " + where,
                6f,
                added.getComponent(WalkForwardComponent.class).speed(),
                1e-6f);
        ESObject inner =
                added.childObjects().isEmpty() ? null : added.childObjects().getFirst();
        assertTrue(
                helper,
                "one added under it, " + where,
                inner != null && inner.name().equals("Inner"));
        assertEq(
                helper,
                "with the component given it there, " + where,
                7f,
                inner.getComponent(WalkForwardComponent.class).speed(),
                1e-6f);
        assertEq(helper, "its ids the prefab's, " + where, template.uuid(), root.uuid());
    }

    /** The same prefab worn again keeps its tree and what it changes of the prefab; another prefab does not. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void wearingTheSamePrefabAgainKeepsWhatItChanges(GameTestHelper helper) {
        ESObject template = installLamp();
        StudioEntity body = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 2, 1));
        MountOverrides overrides = walkingAt(template, 3f);
        IESEntity.of(body).addESMount(new ESMount(MOUNT, LAMP, ESMountFlags.REPLACE, overrides));
        IESEntity.of(body).addESMount(new ESMount(MOUNT, LAMP, ESMountFlags.ADDITIVE));
        ESMount worn = IESEntity.of(body).esMount(MOUNT);
        assertEq(helper, "the new flags", ESMountFlags.ADDITIVE, worn.flags());
        assertEq(helper, "the changes kept", overrides, worn.overrides());
        IESEntity.of(body).addESMount(new ESMount(MOUNT, ResourceLocation.fromNamespaceAndPath("estest", "other"), 0));
        assertTrue(
                helper,
                "another prefab changes nothing of it",
                IESEntity.of(body).esMount(MOUNT).overrides().isEmpty());
        helper.succeed();
    }

    private static ESMounts mounts(Entity body) {
        return body.getExistingDataOrNull(ESAttachments.MOUNTS);
    }

    /** The walk components on {@code object} itself, not its children, in order. */
    static List<WalkForwardComponent> walksOn(ESObject object) {
        List<WalkForwardComponent> walks = new ArrayList<>();
        for (var component : object.components()) {
            if (component instanceof WalkForwardComponent walk) {
                walks.add(walk);
            }
        }
        return walks;
    }
}
