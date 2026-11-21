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

/**
 * A prefab worn by a body with values of its own (doc 65 §10.18): its tree made from the prefab and what its mount
 * changes of it, on whichever side builds it; made again when they change; the prefab's own values wherever they do not.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MountOverridesGameTest {

    private MountOverridesGameTest() {}

    static final ResourceLocation LAMP = ResourceLocation.fromNamespaceAndPath("estest", "override_lamp");
    static final ResourceLocation SHADED_LAMP = ResourceLocation.fromNamespaceAndPath("estest", "override_lamp_shaded");
    static final String MOUNT = "body";

    /**
     * A prefab served as one template, the same object every time it is asked for — as a library's is, its ids those
     * of its file. A fixture making it afresh on each ask would give each tree other ids than the changes name.
     */
    static ESObject installLamp() {
        ESAssets.installServer(Lamp.LIBRARY);
        return Lamp.PLAIN;
    }

    /** {@link #installLamp}'s lamp with a shade under it, a walk on the shade: {@link #SHADED_LAMP}. */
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
     * {@link #installLamp}'s library, for its two prefabs whose state is saved, in the same slots:
     * {@link #PLAYING_LAMP} and {@link #PLAYING_LANTERN}, a blueprint component on each that saves which blueprint it
     * plays — {@link #LAMP_BLUEPRINT}, {@link #LANTERN_BLUEPRINT}; neither is served, as a server plays none.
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
     * The same lamps, in the same library, for every test that installs one: tests run side by side, and a lamp made
     * for each — or one changed by one test — would put another template, other ids, under the changes another test is
     * still making to its own.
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

    /** What the lamp's walk component changes: its speed {@code speed}, told apart from the template's. */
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
     * Its tree is the prefab changed as the mount says, made again when that changes, the prefab's own once it says
     * nothing; a value it does not change is the prefab's; and the body's save keeps the changes.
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
     * What a client's Inspector sets is its tree at once (doc 65 §10.18): the server saying back the ones set before,
     * a tick or two behind a drag, does not make it again; saying the last, it is caught up; a change refused, it is made
     * again from what the server has; a value reverted, made again from the prefab and what is left. The same runtime
     * on either side, so tested on this one.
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

        // two values set on the tree, as a drag sets them, each the tree's at once
        walkOf(body).setSpeed(3f);
        MountOverrides first = walkingAt(template, 3f).after(declared.overrides());
        runtime.setAhead(declared.withOverrides(first), true);
        walkOf(body).setSpeed(5f);
        MountOverrides second = walkingAt(template, 5f).after(first);
        runtime.setAhead(declared.withOverrides(second), true);
        ESLevelRuntime.tick(body);
        assertTrue(helper, "not made again for what it was set to", ESEntityRuntime.instance(body, MOUNT) == tree);

        // the server says the first back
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

        // and the second: caught up
        IESEntity.of(body).updateESMount(declared.withOverrides(second));
        ESLevelRuntime.tick(body);
        assertTrue(helper, "caught up, not made again", ESEntityRuntime.instance(body, MOUNT) == tree);
        assertEq(
                helper,
                "the server's word again",
                second.revision(),
                runtime.current(MOUNT).overrides().revision());

        // a third set and refused: made again from what the server has
        walkOf(body).setSpeed(7f);
        runtime.setAhead(declared.withOverrides(walkingAt(template, 7f).after(second)), true);
        runtime.dropAhead(MOUNT);
        ESLevelRuntime.tick(body);
        assertTrue(helper, "made again once refused", ESEntityRuntime.instance(body, MOUNT) != tree);
        assertEq(helper, "as the server has it", 5f, walkOf(body).speed(), 1e-6f);

        // reverted: set ahead, not as built — made again from the prefab
        PrefabInstance before = ESEntityRuntime.instance(body, MOUNT);
        runtime.setAhead(declared.withOverrides(MountOverrides.NONE.after(second)), false);
        assertTrue(helper, "a tree to build for it", runtime.waitsToBeBuilt(mounts(body)));
        ESLevelRuntime.tick(body);
        assertTrue(helper, "made again for the revert", ESEntityRuntime.instance(body, MOUNT) != before);
        assertEq(helper, "the prefab's value", 1f, walkOf(body).speed(), 1e-6f);
        helper.succeed();
    }

    /**
     * What a mount adds to its prefab and takes off it (doc 65 §10.19) is its tree: a component of the prefab's taken
     * off, another put on after the one it was put after, an object of the prefab's taken out with what is under it, one
     * added with a component of its own — on the body, in its save, and all of it the prefab's again once it says
     * nothing.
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
                // under the one added, and given a component there: all of it kept in the added object's save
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

    /** The walk components on {@code object} itself, in its order. */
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
