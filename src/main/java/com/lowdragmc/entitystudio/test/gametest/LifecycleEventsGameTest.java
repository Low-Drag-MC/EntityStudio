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
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.EntityLifecycle;
import com.lowdragmc.entitystudio.runtime.entity.EntityLifecycle.EndPlayReason;
import com.lowdragmc.entitystudio.runtime.entity.EntityLifecycle.MountReleaseReason;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.event.ESEvents;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ComponentEvents;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptEnums;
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
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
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
        Epitaph epitaph = mounted(helper, pig, FIRST).root().getComponent(Epitaph.class);
        List<String> told = listen(pig, epitaph);

        pig.setPos(pig.getX(), pig.getY(), pig.getZ() + 4096.0);
        pig.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        assertEq(helper, "untracked before it was removed, so nothing told it yet", "[]", told.toString());
        ESLevelRuntime.prune(helper.getLevel());

        assertEq(
                helper,
                "the sweep ends it as removed from the world, and nothing says destroyed",
                "[end_play REMOVED_FROM_WORLD [enable], released body ENTITY_ENDED [enable]]",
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

        ESLevelRuntime.unload(helper.getLevel());

        assertEq(
                helper,
                "a level of the game that is not stopping went: a level transition",
                "[end_play LEVEL_TRANSITION [enable], released body ENTITY_ENDED [enable]]",
                carryingTold.toString());
        assertEq(helper, "one carrying nothing too", "[end_play LEVEL_TRANSITION]", bareTold.toString());
        assertEq(helper, "and a script on one heard it", EndPlayReason.LEVEL_TRANSITION, runner.variable("endReason"));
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
                ComponentEvents.ON_COMPONENT_ACTIVATED,
                ComponentEvents.ON_COMPONENT_DEACTIVATED)) {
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
                "a script's enum pickers offer both reasons",
                offered.contains(EndPlayReason.class) && offered.contains(MountReleaseReason.class));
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
        ScriptComponent script = mounted(helper, entity, SCRIPTED).root().getComponent(ScriptComponent.class);
        for (int i = 0; i < 3; i++) {
            ESGameTestHelpers.tick(entity);
        }
        EsScriptRunner runner = script.runner();
        assertTrue(helper, "the script resolved and began", runner != null);
        return runner;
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
