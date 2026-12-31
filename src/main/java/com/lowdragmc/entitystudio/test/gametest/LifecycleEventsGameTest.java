package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.addEvent;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.addNode;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setFilter;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setFrom;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.setInputConstant;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.wire;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.EntityLifecycle;
import com.lowdragmc.entitystudio.runtime.entity.EntityLifecycle.MountChange;
import com.lowdragmc.entitystudio.runtime.entity.EntityLifecycle.MountReleaseReason;
import com.lowdragmc.entitystudio.runtime.entity.EntityRiding;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.event.ESEvents;
import com.lowdragmc.entitystudio.runtime.movement.MoverEvents;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsWake;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ComponentEvents;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.EndPlayReason;
import com.lowdragmc.entitystudio.runtime.prefab.LocalPrefabs;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabEvents;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptEnums;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayerEvents;
import com.lowdragmc.entitystudio.test.gametest.ComponentSwitchGameTest.Epitaph;
import com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode;
import com.lowdragmc.kilagraph.graph.core.PortIds;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;
import org.joml.Vector2f;

/**
 * The lifecycle events of doc 90: an entity leaving play and being destroyed, its mounts' trees built and released, a
 * component switched on and off — heard from Java, and by a script on the entity's own prefab.
 *
 * <p>Each test records what it was told together with whether the tree was still running then ({@link Epitaph}'s own
 * record), since "told while the tree stands" is half of what these events promise.
 */
@GameTestHolder(EntityStudio.MODID)
public final class LifecycleEventsGameTest {

    private static final String BATCH = "es_lifecycle_events";

    /** Its own batch: it unloads the level it runs in ({@code EntityLifecycleGameTest.ALONE} says why). */
    private static final String ALONE = "es_lifecycle_events_unload";

    /** Its own batch: a reload takes every carried tree in the level, the other tests' too. */
    private static final String RELOAD = "es_lifecycle_events_reload";

    /** Its own batch, as {@link #ALONE}. */
    private static final String UNLOAD_PLACING = "es_lifecycle_events_unload_placing";

    /** Its own batch, as {@link #RELOAD}. */
    private static final String RELOAD_ENDING = "es_lifecycle_events_reload_ending";

    private static final ResourceLocation FIRST = ResourceLocation.fromNamespaceAndPath("estest", "lifecycle_first");
    private static final ResourceLocation SECOND = ResourceLocation.fromNamespaceAndPath("estest", "lifecycle_second");
    private static final ResourceLocation SCRIPTED =
            ResourceLocation.fromNamespaceAndPath("estest", "lifecycle_scripted");
    private static final String SCRIPT_REF = "estest:lifecycle_script";
    private static final String MOUNT = "body";
    private static final String ARM = "arm";

    private LifecycleEventsGameTest() {}

    // ---- the entity ----

    /**
     * Killed: told it ended and why, then that it was destroyed, then its mount released — all while its tree still
     * runs, so a script on it hears every one. Once: the sweep after it tells nothing again.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void killedIsToldEndedDestroyedThenReleasedWhileItsTreeRuns(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        Epitaph epitaph = mounted(helper, pig, FIRST).root().getComponent(Epitaph.class);
        List<String> told = listen(pig, epitaph);

        pig.remove(Entity.RemovalReason.KILLED);

        assertEq(
                helper,
                "end play, destroyed, then its mount — the tree running through all three",
                "[end_play DESTROYED [enable], destroyed [enable], released body ENTITY_ENDED [enable]]",
                told.toString());
        assertEq(helper, "and then the tree went", "[enable, disable, destroy]", epitaph.events.toString());
        ESLevelRuntime.prune(helper.getLevel());
        assertEq(helper, "the sweep after it tells nothing again", 3, told.size());
        helper.succeed();
    }

    /**
     * Its chunk unloading: ended as removed from the world, not destroyed. The order only the per-tick sweep sees —
     * untracked first, removed after with no second event.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anUnloadedChunkEndsItWithoutDestroyingIt(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        PrefabInstance tree = mounted(helper, pig, FIRST);
        Epitaph epitaph = tree.root().getComponent(Epitaph.class);
        List<String> told = listen(pig, epitaph);
        tree.onEndPlay(ended -> told.add("tree end_play " + ended.reason()));
        tree.onDestroyed(destroyed -> told.add("tree destroyed"));

        pig.setPos(pig.getX(), pig.getY(), pig.getZ() + 4096.0);
        pig.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        assertEq(helper, "untracked before it was removed, so nothing told it yet", "[]", told.toString());
        ESLevelRuntime.prune(helper.getLevel());

        assertEq(
                helper,
                "the sweep ends it and its tree as removed from the world, and nothing says destroyed",
                "[end_play REMOVED_FROM_WORLD [enable], released body ENTITY_ENDED [enable], "
                        + "tree end_play REMOVED_FROM_WORLD]",
                told.toString());
        helper.succeed();
    }

    /**
     * A vanilla entity carrying nothing is told its end too, both ways it can end — by the leave event when it is
     * thrown away, by the sweep when its chunk goes — and listening gives it no runtime.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEntityCarryingNothingIsToldItsEndToo(GameTestHelper helper) {
        buildFloor(helper);
        Pig thrown = pig(helper, new BlockPos(1, 2, 1));
        List<String> thrownTold = listen(thrown, null);
        Pig unloaded = pig(helper, new BlockPos(3, 2, 1));
        List<String> unloadedTold = listen(unloaded, null);
        assertTrue(helper, "listening made no runtime", ESEntityRuntime.of(thrown) == null);

        thrown.discard();
        assertEq(helper, "thrown away is destroyed", "[end_play DESTROYED, destroyed]", thrownTold.toString());

        unloaded.setPos(unloaded.getX(), unloaded.getY(), unloaded.getZ() + 4096.0);
        unloaded.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        ESLevelRuntime.prune(helper.getLevel());
        assertEq(helper, "its chunk gone, it is not", "[end_play REMOVED_FROM_WORLD]", unloadedTold.toString());
        ESLevelRuntime.prune(helper.getLevel());
        assertEq(helper, "and is told once", 1, unloadedTold.size());
        helper.succeed();
    }

    // ---- its mounts ----

    /**
     * Put on, pointed at another prefab, taken off: built; released as replaced while the old tree still runs, then
     * the new one built; released as unmounted. A filter on another mount hears none of it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aMountIsToldBuiltReplacedAndTakenOff(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        serve();
        List<String> told = new ArrayList<>();
        List<Object> roots = new ArrayList<>();
        Body.of(pig).onMountBuilt(built -> {
            told.add("built " + built.mount() + " " + built.prefab());
            roots.add(built.root());
        });
        Body.of(pig)
                .onMountReleased(released -> told.add("released " + released.mount() + " " + released.prefab() + " "
                        + released.reason() + " " + released.root().getComponent(Epitaph.class).events));
        List<String> elsewhere = new ArrayList<>();
        EntityLifecycle.ON_MOUNT_BUILT.listen(pig, Map.of("mount", "mainhand"), built -> elsewhere.add(built.mount()));
        List<String> here = new ArrayList<>();
        EntityLifecycle.ON_MOUNT_BUILT.listen(pig, Map.of("mount", MOUNT), built -> here.add(built.prefab()));

        IESEntity.of(pig).addESMount(new ESMount(MOUNT, FIRST, ESMountFlags.NONE));
        ESLevelRuntime.tick(pig);
        PrefabInstance first = ESEntityRuntime.instance(pig, MOUNT);
        assertEq(helper, "built", "[built body estest:lifecycle_first]", told.toString());
        assertTrue(helper, "and handed the tree's root", first != null && roots.get(0) == first.root());

        IESEntity.of(pig).addESMount(new ESMount(MOUNT, SECOND, ESMountFlags.NONE));
        ESLevelRuntime.tick(pig);
        assertEq(
                helper,
                "repointed: the old one released while it runs, then the new one built",
                "[built body estest:lifecycle_first, released body estest:lifecycle_first REPLACED [enable], "
                        + "built body estest:lifecycle_second]",
                told.toString());

        IESEntity.of(pig).removeESMount(MOUNT);
        ESLevelRuntime.tick(pig);
        assertEq(
                helper,
                "taken off",
                "released body estest:lifecycle_second UNMOUNTED [enable]",
                told.get(told.size() - 1));
        assertEq(helper, "a filter on another mount heard nothing", "[]", elsewhere.toString());
        assertEq(
                helper,
                "while one on this mount heard both builds",
                "[estest:lifecycle_first, estest:lifecycle_second]",
                here.toString());
        helper.succeed();
    }

    /**
     * A listener that takes the entity away as its mount is being replaced: the old tree is released once, nothing is
     * built for a removed entity, and nothing of it is left behind.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEntityTakenAwayAsItsMountIsReplacedLeavesNothingBehind(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        Epitaph epitaph = mounted(helper, pig, FIRST).root().getComponent(Epitaph.class);
        List<String> told = new ArrayList<>();
        Body.of(pig).onMountReleased(released -> {
            told.add("released " + released.reason());
            pig.discard();
        });
        Body.of(pig).onMountBuilt(built -> told.add("built " + built.prefab()));

        IESEntity.of(pig).addESMount(new ESMount(MOUNT, SECOND, ESMountFlags.NONE));
        ESLevelRuntime.tick(pig);

        assertEq(helper, "released once, and nothing built after", "[released REPLACED]", told.toString());
        assertEq(helper, "the old tree went", "[enable, disable, destroy]", epitaph.events.toString());
        assertTrue(helper, "and the entity keeps no runtime", ESEntityRuntime.of(pig) == null);
        helper.succeed();
    }

    // ---- a component ----

    /**
     * Switched off and on — itself, then its object — it is told each time. Not when its tree goes, nor when it is
     * removed: Unreal's {@code OnComponentDeactivated} comes from {@code Deactivate} alone.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aComponentIsToldSwitchedOffAndOnButNotWhenItGoes(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        PrefabInstance tree = mounted(helper, pig, FIRST);
        ESObject arm = tree.root().childObjects().get(0);
        Epitaph armEpitaph = arm.getComponent(Epitaph.class);
        Epitaph rootEpitaph = tree.root().getComponent(Epitaph.class);
        List<String> told = new ArrayList<>();
        armEpitaph.onActivated(component -> told.add("activated " + (component == armEpitaph)));
        armEpitaph.onDeactivated(component -> told.add("deactivated " + (component == armEpitaph)));
        List<String> removedTold = new ArrayList<>();
        rootEpitaph.onDeactivated(component -> removedTold.add("deactivated"));

        armEpitaph.setEnabled(false);
        armEpitaph.setEnabled(true);
        arm.setEnabled(false);
        arm.setEnabled(true);
        assertEq(
                helper,
                "itself, then its object",
                "[deactivated true, activated true, deactivated true, activated true]",
                told.toString());

        tree.root().removeComponent(rootEpitaph);
        assertEq(helper, "removed, it stopped", "[enable, disable, destroy]", rootEpitaph.events.toString());
        assertEq(helper, "and was not told it was switched off", "[]", removedTold.toString());

        pig.discard();
        assertEq(helper, "its tree gone, it stopped", "disable", armEpitaph.events.get(armEpitaph.events.size() - 2));
        assertEq(helper, "and was not told either", 4, told.size());
        helper.succeed();
    }

    /**
     * A listener that takes an earlier component off its object as the object is switched off: the ones after it are
     * still switched off, none skipped.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aComponentTakenOffMidSwitchSkipsNoneAfterIt(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        ESObject arm = mounted(helper, pig, FIRST).root().childObjects().get(0);
        Epitaph first = arm.getComponent(Epitaph.class);
        Epitaph second = new Epitaph();
        Epitaph third = new Epitaph();
        arm.addComponent(second);
        arm.addComponent(third);
        second.onDeactivated(component -> arm.removeComponent(first));

        arm.setEnabled(false);

        assertEq(helper, "the one taken off stopped as it went", "[enable, disable, destroy]", first.events.toString());
        assertEq(helper, "the one that took it off stopped", "[enable, disable]", second.events.toString());
        assertEq(helper, "and the one after them too", "[enable, disable]", third.events.toString());
        helper.succeed();
    }

    // ---- a script on the entity's own prefab ----

    /**
     * What these events are for: a script on the prefab hears them. A component already running when the script
     * started is told once it has begun; switched off and on it is told each time; the entity killed, the script hears
     * that it ended and why, that it was destroyed, and that its own mount is being released.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptOnTheEntitysOwnPrefabHearsThemAll(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        PrefabInstance tree = mounted(helper, pig, SCRIPTED);
        ScriptComponent script = tree.root().getComponent(ScriptComponent.class);
        Epitaph epitaph = tree.root().getComponent(Epitaph.class);
        for (int i = 0; i < 3; i++) {
            ESGameTestHelpers.tick(pig);
        }
        EsScriptRunner runner = script.runner();
        assertTrue(helper, "the script resolved and began", runner != null);
        assertEq(
                helper,
                "the component before it on its object, already running as it started, told once it began",
                1f,
                floatOf(runner.variable("activated")));
        assertEq(
                helper,
                "unfiltered, it hears that one and itself, each once: itself starting as it listened is not told twice",
                2f,
                floatOf(runner.variable("anyActivated")));

        epitaph.setEnabled(false);
        epitaph.setEnabled(true);
        assertEq(helper, "switched off", 1f, floatOf(runner.variable("deactivated")));
        assertEq(helper, "and on again", 2f, floatOf(runner.variable("activated")));
        assertEq(helper, "on again unfiltered too", 3f, floatOf(runner.variable("anyActivated")));

        pig.remove(Entity.RemovalReason.KILLED);
        assertEq(helper, "it heard the entity end, and why", EndPlayReason.DESTROYED, runner.variable("endReason"));
        assertEq(helper, "that it was destroyed", 1f, floatOf(runner.variable("destroyed")));
        assertEq(
                helper,
                "and that its own mount was being released",
                MountReleaseReason.ENTITY_ENDED,
                runner.variable("releasedReason"));
        assertEq(helper, "but not that its tree's components stopped", 1f, floatOf(runner.variable("deactivated")));
        assertEq(helper, "its own End Play said destroyed", EndPlayReason.DESTROYED, runner.variable("stopReason"));
        helper.succeed();
    }

    /** Its chunk unloading, found by the sweep: the script still hears the end, and that it was not destroyed. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aScriptHearsItsEntityGoWithItsChunk(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        EsScriptRunner runner = begun(helper, pig);

        pig.setPos(pig.getX(), pig.getY(), pig.getZ() + 4096.0);
        pig.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        ESLevelRuntime.prune(helper.getLevel());

        assertEq(helper, "it heard the end", EndPlayReason.REMOVED_FROM_WORLD, runner.variable("endReason"));
        assertEq(helper, "not destroyed", 0f, floatOf(runner.variable("destroyed")));
        assertEq(helper, "its mount released", MountReleaseReason.ENTITY_ENDED, runner.variable("releasedReason"));
        assertEq(
                helper,
                "its prefab ended for the entity's reason",
                EndPlayReason.REMOVED_FROM_WORLD,
                runner.variable("prefabEndReason"));
        assertEq(helper, "and was not destroyed either", 0f, floatOf(runner.variable("prefabDestroyed")));
        assertEq(
                helper,
                "its own End Play said the same",
                EndPlayReason.REMOVED_FROM_WORLD,
                runner.variable("stopReason"));
        helper.succeed();
    }

    /**
     * A script's End Play says why it stopped: switched off is DISABLED; given another script (here none) is
     * REPLACED; its component taken off its object is DESTROYED. Each after a Begin Play, as End Play needs one.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void endPlayTellsAScriptWhyItStopped(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        PrefabInstance tree = scripted(helper, pig);
        ScriptComponent script = tree.root().getComponent(ScriptComponent.class);
        EsScriptRunner first = script.runner();

        script.setEnabled(false);
        assertEq(helper, "switched off", EndPlayReason.DISABLED, first.variable("stopReason"));
        assertEq(helper, "which is not its prefab ending", null, first.variable("prefabEndReason"));

        script.setEnabled(true);
        ticks(pig, 3);
        assertTrue(helper, "switched on, the same graph began again", script.runner() == first);
        script.setScriptRef("");
        ESGameTestHelpers.tick(pig);
        assertEq(helper, "given no script", EndPlayReason.REPLACED, first.variable("stopReason"));

        script.setScriptRef(SCRIPT_REF);
        ticks(pig, 3);
        EsScriptRunner second = script.runner();
        assertTrue(helper, "given its script back, a new graph began", second != null && second != first);
        tree.root().removeComponent(script);
        assertEq(helper, "taken off its object", EndPlayReason.DESTROYED, second.variable("stopReason"));
        assertTrue(helper, "and its tree is still up", !tree.isDestroyed() && tree.endingFor() == null);
        helper.succeed();
    }

    // ---- the prefab's own ----

    /**
     * The entity killed: its own end, destroyed and mount released first, then its tree's end and destroyed — every
     * one of them while the tree still runs — and only then does the tree stop. A script on it hears its prefab end
     * and be destroyed, and its End Play says destroyed.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aTreeIsToldItEndsAfterItsEntityAndBeforeItStops(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        PrefabInstance tree = scripted(helper, pig);
        EsScriptRunner runner = tree.root().getComponent(ScriptComponent.class).runner();
        Epitaph epitaph = tree.root().getComponent(Epitaph.class);
        List<String> told = listen(pig, epitaph);
        tree.onEndPlay(ended -> told.add("tree end_play " + ended.reason() + " " + ended.prefab() + " "
                + (ended.root() == tree.root()) + " " + epitaph.events));
        tree.onDestroyed(destroyed -> told.add("tree destroyed " + epitaph.events));

        pig.remove(Entity.RemovalReason.KILLED);

        assertEq(
                helper,
                "the entity's first, then the tree's, the tree running through all of them",
                "[end_play DESTROYED [enable], destroyed [enable], released body ENTITY_ENDED [enable], "
                        + "tree end_play DESTROYED estest:lifecycle_scripted true [enable], tree destroyed [enable]]",
                told.toString());
        assertEq(helper, "then it stopped", "[enable, disable, destroy]", epitaph.events.toString());
        assertEq(
                helper,
                "a script on it heard its prefab end",
                EndPlayReason.DESTROYED,
                runner.variable("prefabEndReason"));
        assertEq(helper, "and be destroyed", 1f, floatOf(runner.variable("prefabDestroyed")));
        assertEq(helper, "and its End Play said so", EndPlayReason.DESTROYED, runner.variable("stopReason"));
        helper.succeed();
    }

    /** Its mount pointed at another prefab, then taken off: each tree that goes is destroyed, not merely ended. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aTreeWhoseMountIsRepointedOrTakenOffIsDestroyed(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        PrefabInstance first = mounted(helper, pig, FIRST);
        List<String> told = new ArrayList<>();
        first.onEndPlay(ended -> told.add("end_play " + ended.prefab() + " " + ended.reason()));
        first.onDestroyed(destroyed -> told.add("destroyed " + destroyed.prefab()));

        IESEntity.of(pig).addESMount(new ESMount(MOUNT, SECOND, ESMountFlags.NONE));
        ESLevelRuntime.tick(pig);
        PrefabInstance second = ESEntityRuntime.instance(pig, MOUNT);
        assertTrue(helper, "the new tree is up", second != null && second != first);
        second.onEndPlay(ended -> told.add("end_play " + ended.prefab() + " " + ended.reason()));
        second.onDestroyed(destroyed -> told.add("destroyed " + destroyed.prefab()));

        IESEntity.of(pig).removeESMount(MOUNT);
        ESLevelRuntime.tick(pig);

        assertEq(
                helper,
                "repointed, then taken off: both destroyed",
                "[end_play estest:lifecycle_first DESTROYED, destroyed estest:lifecycle_first, "
                        + "end_play estest:lifecycle_second DESTROYED, destroyed estest:lifecycle_second]",
                told.toString());
        helper.succeed();
    }

    /**
     * A tree taken away before it began play is not told it ends, never having been in play — Unreal's
     * {@code RouteEndPlay} calls {@code EndPlay} only on an actor that has begun — but destroyed, it is told so, as
     * Unreal's {@code Destroyed} is whatever. Unloaded before it began, it is told nothing. Its entity is told its own
     * end either way.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aTreeTakenAwayBeforeItBeganIsToldOnlyThatItWasDestroyed(GameTestHelper helper) {
        buildFloor(helper);
        Pig killed = pig(helper, new BlockPos(1, 2, 1));
        PrefabInstance first = builtNotBegun(helper, killed);
        Epitaph epitaph = first.root().getComponent(Epitaph.class);
        List<String> told = listen(killed, null);
        first.onEndPlay(ended -> told.add("tree end_play " + ended.reason()));
        first.onDestroyed(destroyed -> told.add("tree destroyed"));
        killed.remove(Entity.RemovalReason.KILLED);
        assertEq(
                helper,
                "killed before its first tick: the entity's end, and the tree only destroyed",
                "[end_play DESTROYED, destroyed, released body ENTITY_ENDED, tree destroyed]",
                told.toString());
        assertEq(helper, "the tree ran, and stopped", "[enable, disable, destroy]", epitaph.events.toString());

        Pig unloaded = pig(helper, new BlockPos(3, 2, 1));
        PrefabInstance second = builtNotBegun(helper, unloaded);
        List<String> quiet = new ArrayList<>();
        second.onEndPlay(ended -> quiet.add("tree end_play " + ended.reason()));
        second.onDestroyed(destroyed -> quiet.add("tree destroyed"));
        unloaded.setPos(unloaded.getX(), unloaded.getY(), unloaded.getZ() + 4096.0);
        unloaded.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        ESLevelRuntime.prune(helper.getLevel());
        assertTrue(helper, "its chunk gone before it began: the tree went", second.isDestroyed());
        assertEq(helper, "and was told nothing", "[]", quiet.toString());

        ESObject root = new ESObject("by hand");
        PrefabInstance placed = PrefabInstance.placedIn(
                        helper.getLevel(), helper.absoluteVec(new Vec3(1, 2, 3)), new Quaternionf())
                .adopt(root);
        List<String> byHand = new ArrayList<>();
        placed.onEndPlay(ended -> byHand.add("end_play " + ended.reason()));
        placed.onDestroyed(destroyed -> byHand.add("destroyed"));
        placed.destroy();
        assertEq(
                helper, "one placed by hand and never put into play: destroyed only", "[destroyed]", byHand.toString());
        helper.succeed();
    }

    /** {@code entity} carrying the first prefab, built and not ticked, so not in play. */
    private static PrefabInstance builtNotBegun(GameTestHelper helper, Entity entity) {
        serve();
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, FIRST, ESMountFlags.NONE));
        ESLevelRuntime.buildNow(entity);
        PrefabInstance tree = ESEntityRuntime.instance(entity, MOUNT);
        assertTrue(helper, "the tree built and not in play", tree != null && !tree.hasBegunPlay());
        return tree;
    }

    /**
     * A tree placed by itself, no entity under it: thrown away, it is told its end and that it was destroyed, once,
     * however many times it is thrown away. One listening after that hears nothing and holds nothing; one waiting
     * for it to be gone runs at once.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aPlacedTreeIsToldItsEndOnce(GameTestHelper helper) {
        serve();
        ESObject root = new ESObject("placed");
        Epitaph epitaph = new Epitaph();
        root.addComponent(epitaph);
        PrefabInstance placed = LocalPrefabs.spawn(
                helper.getLevel(), root, helper.absoluteVec(new Vec3(1, 2, 1)), new Quaternionf(), null);
        List<String> told = new ArrayList<>();
        placed.onEndPlay(
                ended -> told.add("end_play '" + ended.prefab() + "' " + ended.reason() + " " + epitaph.events));
        placed.onDestroyed(destroyed -> told.add("destroyed " + epitaph.events));

        LocalPrefabs.destroy(placed);
        LocalPrefabs.destroy(placed);
        placed.destroy();

        assertEq(
                helper,
                "once, while it still ran; no prefab behind it",
                "[end_play '' DESTROYED [enable], destroyed [enable]]",
                told.toString());
        assertEq(helper, "then it stopped, once", "[enable, disable, destroy]", epitaph.events.toString());
        List<String> late = new ArrayList<>();
        assertTrue(
                helper,
                "a listener after the end holds nothing",
                placed.onEndPlay(ended -> late.add("end")) == Subscription.NONE
                        && placed.onDestroyed(destroyed -> late.add("destroyed")) == Subscription.NONE);
        placed.afterDestroyed(() -> late.add("after"));
        assertEq(helper, "and only what waits for it to be gone runs, at once", "[after]", late.toString());
        helper.succeed();
    }

    /**
     * A listener that throws the tree away again from inside its own end: nothing is told twice, and the tree stops
     * once. One that stops listening from inside is not told what follows.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aTreeThrownAwayFromItsOwnEndIsToldOnce(GameTestHelper helper) {
        serve();
        ESObject root = new ESObject("placed");
        Epitaph epitaph = new Epitaph();
        root.addComponent(epitaph);
        PrefabInstance placed = LocalPrefabs.spawn(
                helper.getLevel(), root, helper.absoluteVec(new Vec3(3, 2, 1)), new Quaternionf(), null);
        List<String> told = new ArrayList<>();
        Subscription[] quitter = new Subscription[1];
        placed.onEndPlay(ended -> {
            told.add("end_play " + ended.reason());
            LocalPrefabs.destroy(placed);
            placed.destroy();
            quitter[0].close();
        });
        quitter[0] = placed.onDestroyed(destroyed -> told.add("quitter destroyed"));
        placed.onDestroyed(destroyed -> told.add("destroyed"));

        LocalPrefabs.destroy(placed);

        assertEq(
                helper,
                "each told once; the one that stopped listening not at all",
                "[end_play DESTROYED, destroyed]",
                told.toString());
        assertEq(helper, "and the tree stopped once", "[enable, disable, destroy]", epitaph.events.toString());
        assertTrue(
                helper,
                "and is no longer placed",
                !LocalPrefabs.in(helper.getLevel()).contains(placed));
        helper.succeed();
    }

    // ---- what the entity carries ----

    /**
     * Put on, pointed at another prefab, taken off: each told as a change of what it carries, before the tree is
     * built or released for it — so a listener sees the change before the trees move.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aMountChangeIsToldBeforeItsTreeMoves(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        serve();
        List<String> told = new ArrayList<>();
        Body.of(pig)
                .onMountChanged(changed -> told.add(changed.change() + " " + changed.mount() + " '" + changed.prefab()
                        + "' '" + changed.previous() + "' " + (ESEntityRuntime.instance(pig, MOUNT) != null)));
        Body.of(pig).onMountBuilt(built -> told.add("built " + built.prefab()));
        Body.of(pig).onMountReleased(released -> told.add("released " + released.reason()));
        List<String> elsewhere = new ArrayList<>();
        EntityLifecycle.ON_MOUNT_CHANGED.listen(pig, Map.of("mount", "mainhand"), changed -> elsewhere.add("heard"));

        IESEntity.of(pig).addESMount(new ESMount(MOUNT, FIRST, ESMountFlags.NONE));
        ESLevelRuntime.tick(pig);
        IESEntity.of(pig).addESMount(new ESMount(MOUNT, SECOND, ESMountFlags.NONE));
        ESLevelRuntime.tick(pig);
        IESEntity.of(pig).removeESMount(MOUNT);
        ESLevelRuntime.tick(pig);

        assertEq(
                helper,
                "each change, then the trees for it",
                "[ADDED body 'estest:lifecycle_first' '' false, built estest:lifecycle_first, "
                        + "CHANGED body 'estest:lifecycle_second' 'estest:lifecycle_first' true, released REPLACED, "
                        + "built estest:lifecycle_second, "
                        + "REMOVED body '' 'estest:lifecycle_second' true, released UNMOUNTED]",
                told.toString());
        assertEq(helper, "a filter on another mount heard none of it", "[]", elsewhere.toString());
        ESLevelRuntime.tick(pig);
        assertEq(helper, "and nothing is told again", 7, told.size());
        helper.succeed();
    }

    /**
     * Not a change: what it already carried when the listener came, and a change undone before the tick saw it.
     * A listener that throws the entity away as it hears a change leaves nothing built and nothing behind.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aMountChangeIsOnlyWhatTheTickSawChange(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        PrefabInstance first = mounted(helper, pig, FIRST);
        List<String> told = new ArrayList<>();
        Subscription listening =
                Body.of(pig).onMountChanged(changed -> told.add(changed.change().toString()));

        ESLevelRuntime.tick(pig);
        assertEq(helper, "what it carried when the listener came is not a change", "[]", told.toString());

        IESEntity.of(pig).addESMount(new ESMount(MOUNT, SECOND, ESMountFlags.NONE));
        IESEntity.of(pig).addESMount(new ESMount(MOUNT, FIRST, ESMountFlags.NONE));
        ESLevelRuntime.tick(pig);
        assertEq(helper, "pointed away and back before the tick: nothing", "[]", told.toString());
        assertTrue(helper, "and the tree was left standing", ESEntityRuntime.instance(pig, MOUNT) == first);

        listening.close();
        IESEntity.of(pig).addESMount(new ESMount(ARM, SECOND, ESMountFlags.NONE));
        ESLevelRuntime.tick(pig);
        assertEq(helper, "no longer listening, not told", "[]", told.toString());

        Pig other = pig(helper, new BlockPos(3, 2, 1));
        serve();
        List<String> otherTold = new ArrayList<>();
        Body.of(other).onMountChanged(changed -> {
            otherTold.add(changed.change().toString());
            other.discard();
        });
        Body.of(other).onMountBuilt(built -> otherTold.add("built"));
        IESEntity.of(other).addESMount(new ESMount(MOUNT, FIRST, ESMountFlags.NONE));
        ESLevelRuntime.tick(other);
        assertEq(helper, "thrown away as it heard: nothing built after", "[ADDED]", otherTold.toString());
        assertTrue(helper, "and it keeps no runtime", ESEntityRuntime.of(other) == null);
        helper.succeed();
    }

    /**
     * Each listener is told from what the entity carried as it joined: one joining after a change still untold is not
     * told it — those listening already are, as it joins. A listener answering a change with another has that told
     * too before anything is built; one throwing the entity away hears nothing more of the change.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aMountChangeIsToldFromWhenEachListenerJoined(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        serve();
        List<String> first = new ArrayList<>();
        Body.of(pig).onMountChanged(changed -> first.add(changed.change() + " " + changed.mount()));
        IESEntity.of(pig).addESMount(new ESMount(MOUNT, FIRST, ESMountFlags.NONE));
        List<String> second = new ArrayList<>();
        Body.of(pig)
                .onMountChanged(changed -> second.add(changed.change() + " " + changed.mount() + " "
                        + (ESEntityRuntime.instance(pig, changed.mount()) != null)));
        assertEq(helper, "the first told as the second joined", "[ADDED body]", first.toString());
        assertTrue(helper, "before anything was built", ESEntityRuntime.instance(pig, MOUNT) == null);
        ESLevelRuntime.tick(pig);
        assertEq(helper, "the tick tells it to neither again", "[ADDED body]", first.toString());
        assertEq(helper, "the second joined after it", "[]", second.toString());
        assertTrue(helper, "and the tree is built", ESEntityRuntime.instance(pig, MOUNT) != null);

        Subscription answering = Body.of(pig).onMountChanged(changed -> {
            if (changed.change() == MountChange.REMOVED) {
                IESEntity.of(pig).addESMount(new ESMount(ARM, SECOND, ESMountFlags.NONE));
            }
        });
        IESEntity.of(pig).removeESMount(MOUNT);
        ESLevelRuntime.tick(pig);
        answering.close();
        assertEq(
                helper,
                "a change answered with another: both told in that tick, before the tree for the answer",
                "[REMOVED body true, ADDED arm false]",
                second.toString());
        assertTrue(helper, "then built", ESEntityRuntime.instance(pig, ARM) != null);

        Pig other = pig(helper, new BlockPos(3, 2, 1));
        IESEntity.of(other).addESMount(new ESMount(MOUNT, FIRST, ESMountFlags.NONE));
        IESEntity.of(other).addESMount(new ESMount(ARM, SECOND, ESMountFlags.NONE));
        ESLevelRuntime.tick(other);
        List<String> otherTold = new ArrayList<>();
        Body.of(other).onMountChanged(changed -> {
            otherTold.add(changed.change() + " " + changed.mount());
            other.discard();
        });
        IESEntity.of(other).removeESMount(MOUNT);
        IESEntity.of(other).removeESMount(ARM);
        ESLevelRuntime.tick(other);
        assertEq(helper, "thrown away at the first: told no more", 1, otherTold.size());
        assertTrue(helper, "and it keeps no runtime", ESEntityRuntime.of(other) == null);
        helper.succeed();
    }

    /**
     * A listener answering every change with another, on and on: four rounds are told in a tick, and what the fourth
     * answer changed is told on the next — so listeners answering each other cannot hold a tick for ever. Each change
     * is told once, in order, and everything is built.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void mountChangesAnsweredOnAndOnAreToldFourRoundsATick(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        serve();
        List<String> told = new ArrayList<>();
        Body.of(pig).onMountChanged(changed -> {
            told.add(changed.change() + " " + changed.mount());
            int next = Integer.parseInt(changed.mount().substring("chain".length())) + 1;
            if (next <= 5) {
                IESEntity.of(pig).addESMount(new ESMount("chain" + next, SECOND, ESMountFlags.NONE));
            }
        });

        IESEntity.of(pig).addESMount(new ESMount("chain0", SECOND, ESMountFlags.NONE));
        ESLevelRuntime.tick(pig);
        assertEq(
                helper,
                "four rounds told in the tick",
                "[ADDED chain0, ADDED chain1, ADDED chain2, ADDED chain3]",
                told.toString());
        ESLevelRuntime.tick(pig);
        assertEq(
                helper,
                "the rest on the next",
                "[ADDED chain0, ADDED chain1, ADDED chain2, ADDED chain3, ADDED chain4, ADDED chain5]",
                told.toString());
        ESLevelRuntime.tick(pig);
        assertEq(helper, "and nothing again", 6, told.size());
        for (int i = 0; i <= 5; i++) {
            assertTrue(helper, "chain" + i + " built", ESEntityRuntime.instance(pig, "chain" + i) != null);
        }
        helper.succeed();
    }

    /**
     * Built at once for a spawn ({@code ESLevelRuntime.buildNow}): a change still untold is told first, before the
     * build, as a tick would, and not again by the tick after. A listener throwing the entity away as it hears leaves
     * nothing built.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void buildingAtOnceTellsAnUntoldMountChangeFirst(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        serve();
        List<String> told = new ArrayList<>();
        Body.of(pig)
                .onMountChanged(changed -> told.add(changed.change() + " " + changed.mount() + " "
                        + (ESEntityRuntime.instance(pig, changed.mount()) != null)));
        Body.of(pig).onMountBuilt(built -> told.add("built " + built.mount()));

        IESEntity.of(pig).addESMount(new ESMount(MOUNT, FIRST, ESMountFlags.NONE));
        assertTrue(helper, "built at once", ESLevelRuntime.buildNow(pig) != null);
        assertTrue(helper, "the tree is up", ESEntityRuntime.instance(pig, MOUNT) != null);
        assertEq(helper, "the change told before the build", "[ADDED body false, built body]", told.toString());
        ESLevelRuntime.tick(pig);
        assertEq(helper, "and not again by the tick", 2, told.size());

        Pig other = pig(helper, new BlockPos(3, 2, 1));
        List<String> otherTold = new ArrayList<>();
        Body.of(other).onMountChanged(changed -> {
            otherTold.add(changed.change().toString());
            other.discard();
        });
        Body.of(other).onMountBuilt(built -> otherTold.add("built"));
        IESEntity.of(other).addESMount(new ESMount(MOUNT, FIRST, ESMountFlags.NONE));
        assertTrue(helper, "thrown away as it heard: nothing built", ESLevelRuntime.buildNow(other) == null);
        assertEq(helper, "told the change alone", "[ADDED]", otherTold.toString());
        assertTrue(helper, "and it keeps no runtime", ESEntityRuntime.of(other) == null);
        helper.succeed();
    }

    // ---- the level ----

    /**
     * The level going away: everything in it ends with it, for the level's reason, and nothing is destroyed. Its own
     * batch, as it really unloads this level's runtime.
     */
    @GameTest(template = "empty", batch = ALONE)
    @PrefixGameTestTemplate(false)
    public static void unloadingALevelEndsWhatIsInItForTheLevelsReason(GameTestHelper helper) {
        buildFloor(helper);
        Pig carrying = pig(helper, new BlockPos(1, 2, 1));
        Epitaph epitaph = mounted(helper, carrying, FIRST).root().getComponent(Epitaph.class);
        List<String> carryingTold = listen(carrying, epitaph);
        Pig bare = pig(helper, new BlockPos(3, 2, 1));
        List<String> bareTold = listen(bare, null);
        EsScriptRunner runner = begun(helper, pig(helper, new BlockPos(5, 2, 1)));
        ESObject root = new ESObject("placed");
        Epitaph placedEpitaph = new Epitaph();
        root.addComponent(placedEpitaph);
        PrefabInstance placed = LocalPrefabs.spawn(
                helper.getLevel(), root, helper.absoluteVec(new Vec3(7, 2, 1)), new Quaternionf(), null);
        List<String> placedTold = new ArrayList<>();
        placed.onEndPlay(ended -> placedTold.add("end_play " + ended.reason() + " " + placedEpitaph.events));
        placed.onDestroyed(destroyed -> placedTold.add("destroyed"));

        ESLevelRuntime.unload(helper.getLevel());

        assertEq(
                helper,
                "a level of the game that is not stopping went: a level transition",
                "[end_play LEVEL_TRANSITION [enable], released body ENTITY_ENDED [enable]]",
                carryingTold.toString());
        assertEq(helper, "one carrying nothing too", "[end_play LEVEL_TRANSITION]", bareTold.toString());
        assertEq(helper, "and a script on one heard it", EndPlayReason.LEVEL_TRANSITION, runner.variable("endReason"));
        assertEq(helper, "its prefab too", EndPlayReason.LEVEL_TRANSITION, runner.variable("prefabEndReason"));
        assertEq(helper, "and its End Play", EndPlayReason.LEVEL_TRANSITION, runner.variable("stopReason"));
        assertEq(
                helper,
                "a tree placed by itself ends with the level, not destroyed",
                "[end_play LEVEL_TRANSITION [enable]]",
                placedTold.toString());
        helper.succeed();
    }

    /**
     * The prefabs reloaded: every carried tree ends as replaced, built again from the library, and none of them is
     * destroyed; a script on one hears it end as replaced. Its own batch, as a reload takes every tree in the level.
     */
    @GameTest(template = "empty", batch = RELOAD)
    @PrefixGameTestTemplate(false)
    public static void reloadingThePrefabsReplacesTheTreesWithoutDestroyingThem(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        PrefabInstance tree = scripted(helper, pig);
        EsScriptRunner runner = tree.root().getComponent(ScriptComponent.class).runner();
        List<String> told = new ArrayList<>();
        Body.of(pig).onMountReleased(released -> told.add("released " + released.reason()));
        tree.onEndPlay(ended -> told.add("end_play " + ended.reason()));
        tree.onDestroyed(destroyed -> told.add("destroyed"));

        ESLevelRuntime.reloadPrefabs(helper.getLevel());

        assertEq(
                helper,
                "released as reloaded, ended as replaced",
                "[released RELOADED, end_play REPLACED]",
                told.toString());
        assertEq(
                helper,
                "the script heard its prefab replaced",
                EndPlayReason.REPLACED,
                runner.variable("prefabEndReason"));
        assertEq(helper, "and not destroyed", 0f, floatOf(runner.variable("prefabDestroyed")));
        assertEq(helper, "its End Play said replaced", EndPlayReason.REPLACED, runner.variable("stopReason"));
        ESLevelRuntime.tick(pig);
        PrefabInstance rebuilt = ESEntityRuntime.instance(pig, MOUNT);
        assertTrue(helper, "and the next tick built it again", rebuilt != null && rebuilt != tree);
        helper.succeed();
    }

    /**
     * A tree ending with the level places another as it goes: that one ends with the level too, as does an entity a
     * listener starts hearing as it is told. One that places a new tree every time it ends does not keep the unload
     * going for ever.
     */
    @GameTest(template = "empty", batch = UNLOAD_PLACING)
    @PrefixGameTestTemplate(false)
    public static void aTreePlacedAsTheLevelUnloadsEndsWithIt(GameTestHelper helper) {
        buildFloor(helper);
        Level level = helper.getLevel();
        Vec3 at = helper.absoluteVec(new Vec3(1, 2, 1));
        List<String> told = new ArrayList<>();
        PrefabInstance[] second = new PrefabInstance[1];
        LocalPrefabs.spawn(level, new ESObject("first"), at, new Quaternionf(), null)
                .onEndPlay(ended -> {
                    second[0] = LocalPrefabs.spawn(level, new ESObject("second"), at, new Quaternionf(), null);
                    second[0].onEndPlay(again -> told.add("second " + again.reason()));
                });

        ESLevelRuntime.unload(level);

        assertEq(helper, "the one placed as the first ended went too", "[second LEVEL_TRANSITION]", told.toString());
        assertTrue(helper, "and is let go", second[0].isDestroyed());
        assertTrue(helper, "nothing is left standing for the level", ESLevelRuntime.existing(level) == null);

        Pig first = pig(helper, new BlockPos(1, 2, 3));
        Pig later = pig(helper, new BlockPos(3, 2, 3));
        List<String> heard = new ArrayList<>();
        Body.of(first).onEndPlay(ended -> Body.of(later).onEndPlay(again -> heard.add("later " + again.reason())));
        ESLevelRuntime.unload(level);
        assertEq(helper, "one heard from as the level went is told too", "[later LEVEL_TRANSITION]", heard.toString());

        int[] ended = new int[1];
        placeOnEnd(level, at, ended);
        ESLevelRuntime.unload(level);
        assertEq(helper, "one placing another every time it ends is followed eight rounds", 8, ended[0]);
        assertTrue(helper, "and the level is let go all the same", ESLevelRuntime.existing(level) == null);
        helper.succeed();
    }

    private static void placeOnEnd(Level level, Vec3 at, int[] ended) {
        LocalPrefabs.spawn(level, new ESObject("again"), at, new Quaternionf(), null)
                .onEndPlay(gone -> {
                    ended[0]++;
                    placeOnEnd(level, at, ended);
                });
    }

    /**
     * A listener ends the entity in the middle of a reload, which comes back in to release what is left: the tree whose
     * release it heard still goes knowing every tree goes with it.
     */
    @GameTest(template = "empty", batch = RELOAD_ENDING)
    @PrefixGameTestTemplate(false)
    public static void anEntityEndedInTheMiddleOfAReloadStillGoesAsAWhole(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        PrefabInstance tree = mounted(helper, pig, FIRST);
        ESEntityRuntime runtime = tree.entity();
        Body.of(pig).onMountReleased(released -> pig.discard());
        List<Boolean> asAWhole = new ArrayList<>();
        tree.onEndPlay(ended -> asAWhole.add(runtime.isReleasingAll()));

        ESLevelRuntime.reloadPrefabs(helper.getLevel());

        assertTrue(helper, "the entity ended as it heard", pig.isRemoved());
        assertEq(helper, "its tree went knowing every tree goes", "[true]", asAWhole.toString());
        helper.succeed();
    }

    /** As above, of a reload that waits for the entity's tick, as a client's does: that tick builds it nothing. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void anEntityEndedByTheReloadOfItsTickIsBuiltNothing(GameTestHelper helper) {
        buildFloor(helper);
        Pig pig = pig(helper, new BlockPos(1, 2, 1));
        PrefabInstance tree = mounted(helper, pig, FIRST);
        ESEntityRuntime runtime = tree.entity();
        Body.of(pig).onMountReleased(released -> pig.discard());

        runtime.reloadAtNextTick();
        assertTrue(helper, "its tree stays until then", !tree.isDestroyed() && !pig.isRemoved());
        ESLevelRuntime.tick(pig);

        assertTrue(helper, "the entity ended as it heard", pig.isRemoved() && tree.isDestroyed());
        assertTrue(helper, "⭐ with no tree in that one's place", runtime.isEmpty());
        helper.succeed();
    }

    // ---- registered ----

    /** Each is a script's to pick, and each reason a script can compare with. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theEventsAreThereForScripts(GameTestHelper helper) {
        for (var event : List.of(
                EntityLifecycle.ON_END_PLAY,
                EntityLifecycle.ON_DESTROYED,
                EntityLifecycle.ON_MOUNT_BUILT,
                EntityLifecycle.ON_MOUNT_RELEASED,
                EntityLifecycle.ON_MOUNT_CHANGED,
                ComponentEvents.ON_COMPONENT_ACTIVATED,
                ComponentEvents.ON_COMPONENT_DEACTIVATED,
                PrefabEvents.ON_END_PLAY,
                PrefabEvents.ON_DESTROYED,
                EntityRiding.ON_PASSENGER_ADDED,
                EntityRiding.ON_PASSENGER_REMOVED,
                EntityRiding.ON_STARTED_RIDING,
                EntityRiding.ON_STOPPED_RIDING,
                EntityRiding.ON_DRIVER_CHANGED,
                SequencePlayerEvents.ON_PLAY,
                SequencePlayerEvents.ON_PAUSE,
                SequencePlayerEvents.ON_STOP,
                SequencePlayerEvents.ON_FINISHED,
                SequencePlayerEvents.ON_EVENT,
                MoverEvents.ON_PRE_SIMULATION_TICK,
                MoverEvents.ON_POST_SIMULATION_TICK,
                MoverEvents.ON_MOVEMENT_MODE_CHANGED,
                MoverEvents.ON_SIMULATION_ROLLBACK,
                MoverEvents.ON_TELEPORT_SUCCEEDED,
                MoverEvents.ON_TELEPORT_FAILED,
                MoverEvents.ON_TRANSITION_TRIGGERED,
                MoverEvents.ON_POST_FINALIZE,
                PhysicsWake.ON_COMPONENT_WAKE,
                PhysicsWake.ON_COMPONENT_SLEEP)) {
            assertTrue(helper, event.id() + " is registered", ESEvents.byId(event.id()) == event);
        }
        List<Class<?>> offered = new ArrayList<>();
        for (var handle : ScriptEnums.handles()) {
            if (handle.resolve() instanceof Class<?> type) {
                offered.add(type);
            }
        }
        assertTrue(
                helper,
                "a script's enum pickers offer every reason and kind of change",
                offered.contains(EndPlayReason.class)
                        && offered.contains(MountReleaseReason.class)
                        && offered.contains(MountChange.class));
        helper.succeed();
    }

    // ---- fixtures ----

    /** The entity's end, destroyed and mount released, each with what {@code epitaph} had been told by then. */
    private static List<String> listen(Entity entity, Epitaph epitaph) {
        List<String> told = new ArrayList<>();
        String tail = epitaph == null ? "" : " ";
        Body.of(entity)
                .onEndPlay(ended ->
                        told.add("end_play " + ended.reason() + tail + (epitaph == null ? "" : epitaph.events)));
        Body.of(entity)
                .onDestroyed(destroyed -> told.add("destroyed" + tail + (epitaph == null ? "" : epitaph.events)));
        Body.of(entity)
                .onMountReleased(released -> told.add("released " + released.mount() + " " + released.reason() + tail
                        + (epitaph == null ? "" : epitaph.events)));
        return told;
    }

    /** {@code entity} carrying the scripted prefab, ticked until its script has begun. */
    private static EsScriptRunner begun(GameTestHelper helper, Entity entity) {
        return scripted(helper, entity)
                .root()
                .getComponent(ScriptComponent.class)
                .runner();
    }

    /** The scripted prefab's tree on {@code entity}, ticked until its script has begun. */
    private static PrefabInstance scripted(GameTestHelper helper, Entity entity) {
        PrefabInstance tree = mounted(helper, entity, SCRIPTED);
        ticks(entity, 3);
        assertTrue(
                helper,
                "the script resolved and began",
                tree.root().getComponent(ScriptComponent.class).runner() != null);
        return tree;
    }

    private static void ticks(Entity entity, int count) {
        for (int i = 0; i < count; i++) {
            ESGameTestHelpers.tick(entity);
        }
    }

    private static PrefabInstance mounted(GameTestHelper helper, Entity entity, ResourceLocation prefab) {
        serve();
        IESEntity.of(entity).addESMount(new ESMount(MOUNT, prefab, ESMountFlags.NONE));
        ESLevelRuntime.tick(entity);
        PrefabInstance tree = ESEntityRuntime.instance(entity, MOUNT);
        assertTrue(helper, "the tree built", tree != null);
        return tree;
    }

    /**
     * Every prefab and the script these tests use, in one library, as it is the server's for every test: the tests of
     * a batch run side by side.
     */
    private static void serve() {
        ESComponents.register(Epitaph.TYPE, Epitaph::new);
        CompoundTag script = script();
        ESAssets.installServer(ESAssets.builder()
                .source(AssetSource.of(ESAssetKinds.PREFAB, LifecycleEventsGameTest::prefab))
                .source(AssetSource.of(ESAssetKinds.SCRIPT, ref -> SCRIPT_REF.equals(ref) ? script : null))
                .build());
    }

    private static ESObject prefab(String ref) {
        if (FIRST.toString().equals(ref)) {
            ESObject root = new ESObject("first");
            root.addComponent(new Epitaph());
            ESObject arm = new ESObject(ARM);
            arm.addComponent(new Epitaph());
            root.addChild(arm);
            return root;
        }
        if (SECOND.toString().equals(ref)) {
            ESObject root = new ESObject("second");
            root.addComponent(new Epitaph());
            return root;
        }
        if (SCRIPTED.toString().equals(ref)) {
            ESObject root = new ESObject("scripted");
            // before the script: running already as the script starts listening
            root.addComponent(new Epitaph());
            ScriptComponent script = new ScriptComponent();
            script.setScriptRef(SCRIPT_REF);
            root.addComponent(script);
            return root;
        }
        return null;
    }

    /**
     * <pre>
     * Event(On Component Activated, type = epitaph)   → activated += 1
     * Event(On Component Activated)                   → anyActivated += 1
     * Event(On Component Deactivated, type = epitaph) → deactivated += 1
     * Event(On End Play)                              → endReason = reason
     * Event(On Destroyed)                             → destroyed += 1
     * Event(On Mount Released)                        → releasedReason = reason
     * Event(On Prefab End Play)                       → prefabEndReason = reason
     * Event(On Prefab Destroyed)                      → prefabDestroyed += 1
     * End Play                                        → stopReason = reason
     * </pre>
     */
    private static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel activated = addEvent(model, ComponentEvents.ON_COMPONENT_ACTIVATED, new Vector2f(0, 0));
        setFilter(activated, "componentType", Epitaph.TYPE);
        wire(model, activated, "next", increment(model, "activated", 400, 0), "trigger");

        NodeModel anyActivated = addEvent(model, ComponentEvents.ON_COMPONENT_ACTIVATED, new Vector2f(0, 1500));
        wire(model, anyActivated, "next", increment(model, "anyActivated", 400, 1500), "trigger");

        NodeModel deactivated = addEvent(model, ComponentEvents.ON_COMPONENT_DEACTIVATED, new Vector2f(0, 300));
        setFilter(deactivated, "componentType", Epitaph.TYPE);
        wire(model, deactivated, "next", increment(model, "deactivated", 400, 300), "trigger");

        NodeModel ended = addEvent(model, EntityLifecycle.ON_END_PLAY, new Vector2f(0, 600));
        wire(model, ended, "next", setFrom(model, "endReason", ended, "reason", 400, 600), "trigger");

        NodeModel destroyed = addEvent(model, EntityLifecycle.ON_DESTROYED, new Vector2f(0, 900));
        wire(model, destroyed, "next", increment(model, "destroyed", 400, 900), "trigger");

        NodeModel released = addEvent(model, EntityLifecycle.ON_MOUNT_RELEASED, new Vector2f(0, 1200));
        wire(model, released, "next", setFrom(model, "releasedReason", released, "reason", 400, 1200), "trigger");

        NodeModel prefabEnded = addEvent(model, PrefabEvents.ON_END_PLAY, new Vector2f(0, 1800));
        wire(
                model,
                prefabEnded,
                "next",
                setFrom(model, "prefabEndReason", prefabEnded, "reason", 400, 1800),
                "trigger");

        NodeModel prefabDestroyed = addEvent(model, PrefabEvents.ON_DESTROYED, new Vector2f(0, 2100));
        wire(model, prefabDestroyed, "next", increment(model, "prefabDestroyed", 400, 2100), "trigger");

        NodeModel endPlay = addNode(model, EsScriptNodes.EndPlay.class, new Vector2f(0, 2400));
        wire(model, endPlay, "next", setFrom(model, "stopReason", endPlay, "reason", 400, 2400), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** {@code var = var + 1}, as a Set Var node to chain. */
    private static NodeModel increment(CustomGraphModelImpl model, String var, float x, float y) {
        var declared = (VariableDeclarationModelBase) model.createVariable(var, float.class, 0f, VariableKind.LOCAL);
        var read = model.createVariableNode(declared, new Vector2f(x - 150, y + 100), null, null);
        NodeModel add = addNode(model, AddNode.class, new Vector2f(x - 50, y + 100));
        model.createWire(GraphAuthoring.port(add, PortIds.in(1), true), read.getOutputPort());
        setInputConstant(add, PortIds.in(2), 1f);
        return setFrom(model, var, add, "out", x, y);
    }

    private static float floatOf(Object value) {
        return value instanceof Number number ? number.floatValue() : 0f;
    }
}
