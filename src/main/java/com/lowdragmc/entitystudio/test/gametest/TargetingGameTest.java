package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.collision.ChannelName;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemLibrary;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAssets;
import com.lowdragmc.entitystudio.runtime.ability.TargetingLocation;
import com.lowdragmc.entitystudio.runtime.ability.tasks.PerformTargetingTask;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.script.*;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.targeting.EntityClasses;
import com.lowdragmc.entitystudio.runtime.targeting.EntityTypeNames;
import com.lowdragmc.entitystudio.runtime.targeting.PerformTargetingAction;
import com.lowdragmc.entitystudio.runtime.targeting.Targeting;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingPreset;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingPresetCodec;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingRequest;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingResult;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingResults;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingSourceContext;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingTaskTypes;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.ActorClassFilter;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.AliveFilter;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.AllegianceFilter;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.AoeSelection;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.FilterTask;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.LineOfSightFilter;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.SortByDistance;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.SortTask;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.SourceActorSelection;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.TraceSelection;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * Targeting presets (doc 41 §10.6) — Unreal's Targeting System: select, filter, sort; now or over ticks.
 *
 * <p>Every search test is its own batch: an area search finds whatever stands in it, and the next test's pigs stand a
 * few blocks away.
 */
@GameTestHolder(EntityStudio.MODID)
public class TargetingGameTest {

    private static final float EPS = 1e-4f;

    /**
     * Every body a test here made is taken away at its end: they stand outside the one-block structure, which the
     * runner does not clear, and the next batch's area search — or trigger — would find them.
     */
    private static void gone(Entity... bodies) {
        for (Entity body : bodies) {
            body.discard();
        }
    }

    /** A sheep that stands still — the kind no other test spawns, so a search can be told to keep only these. */
    private static Entity sheep(GameTestHelper helper, BlockPos at) {
        var sheep = helper.spawn(EntityType.SHEEP, at);
        sheep.goalSelector.removeAllGoals(goal -> true);
        return sheep;
    }

    /** A lock-on: everything within {@code radius}, foes only, alive, in sight, nearest first. */
    private static TargetingPreset lockOn(float radius) {
        AoeSelection area = new AoeSelection();
        area.shapeType = AoeSelection.Shape.SPHERE;
        area.radius = radius;
        area.ignoreSourceActor = true;
        return TargetingPreset.of(
                area, new AllegianceFilter(), new AliveFilter(), new LineOfSightFilter(), new SortByDistance());
    }

    /**
     * The Actor Class filter's classes are picked from every entity class there is — the game's, from the base class
     * down, and the interfaces they take on — and nothing else; saved by name, read back, a class covers what extends
     * it, and one this game does not have matches nothing.
     */
    @GameTest(template = "empty", batch = "c5_classes")
    @PrefixGameTestTemplate(false)
    public static void theClassFilterPicksFromEveryEntityClassAndKeepsThem(GameTestHelper helper) {
        List<String> all = EntityClasses.all();
        for (Class<?> wanted : List.of(
                Entity.class,
                LivingEntity.class,
                Monster.class,
                Enemy.class,
                Pig.class,
                ArmorStand.class,
                ItemEntity.class,
                Projectile.class,
                Player.class)) {
            assertTrue(helper, "offers " + wanted.getSimpleName(), all.contains(wanted.getName()));
        }
        assertTrue(helper, "and not a block entity", !all.contains(BlockEntity.class.getName()));
        assertTrue(helper, "nor Object", !all.contains(Object.class.getName()));
        assertEq(
                helper,
                "shown by its own name",
                "LivingEntity",
                EntityClasses.simpleName(LivingEntity.class.getName()));

        ActorClassFilter filter = new ActorClassFilter();
        filter.requiredClasses.add(Animal.class.getName());
        filter.ignoredClasses.add(Pig.class.getName());
        filter.requiredClasses.add("com.example.NoSuchMob");
        ActorClassFilter read =
                (ActorClassFilter) TargetingPresetCodec.read(TargetingPresetCodec.write(TargetingPreset.of(filter)))
                        .tasks()
                        .getFirst();
        assertEq(helper, "the classes saved and read back", filter.requiredClasses, read.requiredClasses);
        assertEq(helper, "both lists", filter.ignoredClasses, read.ignoredClasses);

        buildFloor(helper);
        Entity pig = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(1, 2, 1));
        Entity cow = helper.spawnWithNoFreeWill(EntityType.COW, new BlockPos(3, 2, 1));
        Entity zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(1, 2, 3));
        try {
            AoeSelection area = new AoeSelection();
            area.shapeType = AoeSelection.Shape.SPHERE;
            area.radius = 4f;
            area.ignoreSourceActor = false;
            List<Entity> found = Targeting.execute(TargetingPreset.of(area, read), TargetingSourceContext.of(cow))
                    .actors();
            assertEq(helper, "only the animal that is no pig, and no zombie", List.of(cow), found);
        } finally {
            gone(pig, cow, zombie);
        }
        helper.succeed();
    }

    /**
     * The type lists take a type by id and a tag of types as a data pack writes one, offered from every type and every
     * tag the game has, types first; a tag that is no id matches nothing, and an ignored tag wins over a required class.
     */
    @GameTest(template = "empty", batch = "c5_types")
    @PrefixGameTestTemplate(false)
    public static void theTypeFilterTakesTypesAndTagsOfThem(GameTestHelper helper) {
        List<String> all = EntityTypeNames.all();
        assertTrue(helper, "offers the pig", all.contains("minecraft:pig"));
        assertTrue(helper, "and the skeletons' tag", all.contains("#minecraft:skeletons"));
        assertTrue(helper, "types before tags", all.indexOf("minecraft:zombie") < all.indexOf("#minecraft:skeletons"));
        assertEq(helper, "a type by its id", EntityType.PIG, EntityTypeNames.type("minecraft:pig"));
        assertTrue(helper, "a tag is no type", EntityTypeNames.type("#minecraft:skeletons") == null);
        assertTrue(helper, "a tag that is no id is none", EntityTypeNames.tag("#Not An Id") == null);

        List<String> skel = EntityTypeNames.search("Skel");
        assertTrue(
                helper,
                "a search finds types and tags by id: " + skel,
                skel.contains("minecraft:skeleton")
                        && skel.contains("minecraft:wither_skeleton")
                        && skel.contains("#minecraft:skeletons")
                        && !skel.contains("minecraft:pig"));
        assertTrue(
                helper,
                "and a type by its name",
                EntityTypeNames.search("monster spawner").contains("minecraft:spawner_minecart"));
        assertEq(
                helper,
                "a tag no world has is offered as typed",
                List.of("#mymod:foes"),
                EntityTypeNames.search("#mymod:foes"));
        assertEq(helper, "written out in full", List.of("#minecraft:foes"), EntityTypeNames.search("#Foes"));
        List<String> part = EntityTypeNames.search("#minecraft:skel");
        assertEq(
                helper,
                "a tag a listed one starts with is offered after it, being one a pack may have",
                List.of("#minecraft:skeletons", "#minecraft:skel"),
                part);
        assertEq(
                helper,
                "a listed one typed out is offered once",
                List.of("#minecraft:skeletons"),
                EntityTypeNames.search("#minecraft:skeletons"));
        assertEq(helper, "nor a tag with no path", List.of(), EntityTypeNames.search("#nomod:"));

        ActorClassFilter kinds = new ActorClassFilter();
        kinds.requiredActorTypes.add("#minecraft:skeletons");
        kinds.requiredActorTypes.add("minecraft:pig");
        kinds.requiredActorTypes.add("#Not An Id");
        ActorClassFilter read =
                (ActorClassFilter) TargetingPresetCodec.read(TargetingPresetCodec.write(TargetingPreset.of(kinds)))
                        .tasks()
                        .getFirst();
        assertEq(helper, "the types and tags saved and read back", kinds.requiredActorTypes, read.requiredActorTypes);
        ActorClassFilter notSkeletons = new ActorClassFilter();
        notSkeletons.requiredClasses.add(Monster.class.getName());
        notSkeletons.ignoredActorTypes.add("#minecraft:skeletons");

        buildFloor(helper);
        Entity cow = helper.spawnWithNoFreeWill(EntityType.COW, new BlockPos(2, 2, 2));
        Entity pig = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(1, 2, 1));
        Entity skeleton = helper.spawnWithNoFreeWill(EntityType.SKELETON, new BlockPos(3, 2, 1));
        Entity zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(1, 2, 3));
        try {
            AoeSelection area = new AoeSelection();
            area.shapeType = AoeSelection.Shape.SPHERE;
            area.radius = 4f;
            area.ignoreSourceActor = false;
            Set<Entity> kept =
                    new HashSet<>(Targeting.execute(TargetingPreset.of(area, read), TargetingSourceContext.of(cow))
                            .actors());
            assertEq(helper, "the skeleton by its tag and the pig by its id", Set.of(skeleton, pig), kept);
            List<Entity> monsters = Targeting.execute(
                            TargetingPreset.of(area, notSkeletons), TargetingSourceContext.of(cow))
                    .actors();
            assertEq(helper, "the monsters but the skeletons", List.of(zombie), monsters);
        } finally {
            gone(cow, pig, skeleton, zombie);
        }
        helper.succeed();
    }

    /**
     * Lock on to the nearest foe. The nearest body is an ally, the next is behind a wall; the one picked is the nearest
     * foe in sight, and a farther foe in sight comes after it.
     */
    @GameTest(template = "empty", batch = "c5_lock_on")
    @PrefixGameTestTemplate(false)
    public static void aLockOnPicksTheNearestFoeItCanSee(GameTestHelper helper) {
        buildFloor(helper);
        Entity source = pig(helper, new BlockPos(2, 2, 2));
        // Sheep, and a preset that keeps only sheep: every earlier batch leaves its pigs standing around
        // this spot, and a lock-on is exactly the search that would pick the nearest of them
        Entity ally = sheep(helper, new BlockPos(3, 2, 3));
        Entity walled = sheep(helper, new BlockPos(2, 2, 4));
        Entity foe = sheep(helper, new BlockPos(5, 2, 2));
        Entity far = sheep(helper, new BlockPos(6, 2, 0));
        // a foe in sight and near, of the kind the preset does not want
        Entity decoy = pig(helper, new BlockPos(4, 2, 1));
        helper.setBlock(new BlockPos(2, 2, 3), Blocks.STONE);
        helper.setBlock(new BlockPos(2, 3, 3), Blocks.STONE);
        Scoreboard scores = helper.getLevel().getScoreboard();
        PlayerTeam team = scores.addPlayerTeam("estest_lock_on");
        try {
            scores.addPlayerToTeam(source.getScoreboardName(), team);
            scores.addPlayerToTeam(ally.getScoreboardName(), team);

            TargetingPreset preset = lockOn(6f);
            ActorClassFilter sheepOnly = new ActorClassFilter();
            sheepOnly.requiredActorTypes.add("minecraft:sheep");
            TargetingPreset sheepLockOn = TargetingPreset.of(preset.tasks().get(0), sheepOnly);
            for (int i = 1; i < preset.tasks().size(); i++) {
                sheepLockOn.add(preset.tasks().get(i));
            }
            TargetingRequest request = Targeting.execute(sheepLockOn, TargetingSourceContext.of(source));
            List<Entity> found = request.actors();
            assertTrue(helper, "it completed at once", request.isComplete());
            assertTrue(
                    helper, "⭐ the nearest foe it can see is first: " + found, !found.isEmpty() && found.get(0) == foe);
            assertTrue(helper, "not the nearer ally", !found.contains(ally));
            assertTrue(helper, "not the nearer foe behind the wall", !found.contains(walled));
            assertTrue(helper, "not itself", !found.contains(source));
            assertEq(helper, "and the farther foe in sight after it — only those two", List.of(foe, far), found);

            // the area alone: it finds the source unless told not to
            AoeSelection area = (AoeSelection) preset.tasks().get(0);
            area.ignoreSourceActor = false;
            assertTrue(
                    helper,
                    "an area around the source finds the source",
                    Targeting.execute(TargetingPreset.of(area), TargetingSourceContext.of(source))
                            .actors()
                            .contains(source));
            area.ignoreSourceActor = true;
            assertTrue(
                    helper,
                    "and not with Ignore Source Actor",
                    !Targeting.execute(TargetingPreset.of(area), TargetingSourceContext.of(source))
                            .actors()
                            .contains(source));
            assertEq(
                    helper,
                    "its target data is one hit each, in the same order",
                    found.size(),
                    request.toTargetData().size());
            assertTrue(
                    helper,
                    "the first entry names the foe",
                    request.toTargetData().containsActor(0, foe));
        } finally {
            scores.removePlayerTeam(team);
            helper.setBlock(new BlockPos(2, 2, 3), Blocks.AIR);
            helper.setBlock(new BlockPos(2, 3, 3), Blocks.AIR);
        }
        gone(source, ally, walled, foe, far, decoy);
        helper.succeed();
    }

    /**
     * A trace from the source along its look: every body on the line, nearest first, once each; a body
     * off the line is not met.
     */
    @GameTest(template = "empty", batch = "c5_trace")
    @PrefixGameTestTemplate(false)
    public static void aTraceFindsWhatTheSourceLooksAt(GameTestHelper helper) {
        buildFloor(helper);
        Entity source = pig(helper, new BlockPos(1, 2, 2));
        Entity near = sheep(helper, new BlockPos(3, 2, 2));
        Entity far = sheep(helper, new BlockPos(6, 2, 2));
        Entity aside = sheep(helper, new BlockPos(4, 2, 5));
        frameThenTick(source);
        // Minecraft's yaw: -90 faces +X
        source.setYRot(-90f);
        source.setXRot(0f);
        TraceSelection trace = new TraceSelection();
        trace.traceChannel = ChannelName.of(CollisionChannels.ATTACK_ID);
        trace.defaultTraceLength = 8f;
        trace.defaultSourceOffset.set(0f, 0.5f, 0f);
        trace.ignoreSourceActor = true;
        ActorClassFilter sheepOnly = new ActorClassFilter();
        sheepOnly.requiredActorTypes.add("minecraft:sheep");
        List<Entity> found = Targeting.execute(TargetingPreset.of(trace, sheepOnly), TargetingSourceContext.of(source))
                .actors();
        assertEq(helper, "⭐ both bodies on the line, nearest first", List.of(near, far), found);
        assertTrue(helper, "not the one aside", !found.contains(aside));
        gone(source, near, far, aside);
        helper.succeed();
    }

    /**
     * A new area selection finds what is around its source and not the source: a sphere of three blocks that leaves
     * the source out, where it used to be a box of nothing that took the source in.
     */
    @GameTest(template = "empty", batch = "c5_aoe_defaults")
    @PrefixGameTestTemplate(false)
    public static void aNewAreaSelectionFindsWhatIsAroundItsSource(GameTestHelper helper) {
        buildFloor(helper);
        Entity source = pig(helper, new BlockPos(2, 2, 2));
        Entity near = sheep(helper, new BlockPos(4, 2, 2));
        Entity far = sheep(helper, new BlockPos(7, 2, 2));
        frameThenTick(source);
        List<Entity> found = Targeting.execute(
                        TargetingPreset.of(new AoeSelection()), TargetingSourceContext.of(source))
                .actors();
        assertTrue(helper, "⭐ the one two blocks off is found: " + found, found.contains(near));
        assertTrue(helper, "⭐ not the one five off", !found.contains(far));
        assertTrue(helper, "⭐ nor the source", !found.contains(source));
        gone(source, near, far);
        helper.succeed();
    }

    /**
     * Relative Offset is measured in the source's own frame, its front −Z (doc 84): three blocks along −Z puts the area
     * ahead of a body facing east, not behind it; and the source's Targeting Location is turned the same way.
     */
    @GameTest(template = "empty", batch = "c5_aoe_relative")
    @PrefixGameTestTemplate(false)
    public static void anAreaOffsetRelativeToItsSourceIsAheadOfIt(GameTestHelper helper) {
        buildFloor(helper);
        Pig source = pig(helper, new BlockPos(4, 2, 2));
        Entity ahead = sheep(helper, new BlockPos(7, 2, 2));
        Entity behind = sheep(helper, new BlockPos(1, 2, 2));
        frameThenTick(source);
        // Minecraft's yaw: -90 faces +X
        source.setYRot(-90f);
        source.setYBodyRot(-90f);
        source.yBodyRotO = -90f;
        AoeSelection area = new AoeSelection();
        area.shapeType = AoeSelection.Shape.SPHERE;
        area.radius = 1.5f;
        area.useRelativeOffset = true;
        area.defaultSourceOffset.set(0f, 0.5f, -3f);
        List<Entity> found = Targeting.execute(TargetingPreset.of(area), TargetingSourceContext.of(source))
                .actors();
        assertTrue(helper, "⭐ the one three blocks ahead is found: " + found, found.contains(ahead));
        assertTrue(helper, "⭐ not the one behind", !found.contains(behind));
        Vector3f front = TargetingLocation.of(source).rotation().transform(new Vector3f(0f, 0f, -1f));
        assertTrue(
                helper,
                "⭐ its Targeting Location's front faces the same way: " + front,
                front.distance(1f, 0f, 0f) < 1e-3f);
        gone(source, ahead, behind);
        helper.succeed();
    }

    /**
     * A new trace selection meets the body in front of it, up to five blocks, and leaves the source out — on its own
     * channel, length and source settings; only its start is raised off the feet here, which is not a default this
     * changed.
     */
    @GameTest(template = "empty", batch = "c5_trace_defaults")
    @PrefixGameTestTemplate(false)
    public static void aNewTraceSelectionMeetsTheBodyInFront(GameTestHelper helper) {
        buildFloor(helper);
        Entity source = pig(helper, new BlockPos(1, 2, 2));
        Entity near = sheep(helper, new BlockPos(4, 2, 2));
        Entity far = sheep(helper, new BlockPos(8, 2, 2));
        frameThenTick(source);
        source.setYRot(-90f);
        source.setXRot(0f);
        TraceSelection trace = new TraceSelection();
        trace.defaultSourceOffset.set(0f, 0.5f, 0f);
        List<Entity> found = Targeting.execute(TargetingPreset.of(trace), TargetingSourceContext.of(source))
                .actors();
        assertTrue(helper, "⭐ the body three blocks ahead is met: " + found, found.contains(near));
        assertTrue(helper, "⭐ not the one seven ahead, past five", !found.contains(far));
        assertTrue(helper, "⭐ nor the source", !found.contains(source));
        gone(source, near, far);
        helper.succeed();
    }

    /**
     * Async: on the tick, and taken back before it. A queued search completes on the next tick and
     * calls back once; one removed first never calls back; one requeued calls back every round; and with no
     * budget a three-task preset takes three ticks — one task a tick, never none.
     */
    @GameTest(template = "empty", batch = "c5_async")
    @PrefixGameTestTemplate(false)
    public static void anAsyncSearchRunsOnTheTickAndCanBeTakenBack(GameTestHelper helper) {
        buildFloor(helper);
        Entity source = pig(helper, new BlockPos(1, 2, 1));
        TargetingPreset self = TargetingPreset.of(new SourceActorSelection());
        int[] called = new int[3];
        List<Integer> found = new ArrayList<>();

        TargetingRequest queued =
                Targeting.startAsync(self, TargetingSourceContext.of(source), List.of(), done -> called[0]++);
        assertTrue(helper, "queued, not run", !queued.isComplete() && called[0] == 0);
        Targeting.tick();
        assertTrue(helper, "⭐ the tick ran it", queued.isComplete());
        assertEq(helper, "and it called back once", 1, called[0]);
        assertEq(helper, "with the source", List.of(source), queued.actors());

        TargetingRequest removed =
                Targeting.startAsync(self, TargetingSourceContext.of(source), List.of(), done -> called[1]++);
        int waiting = Targeting.queued();
        assertTrue(helper, "a queued search can be taken back", Targeting.remove(removed));
        // out of the queue NOW — the flag alone would keep it from running, and queued() is the leak reading
        assertEq(helper, "and is out of the queue at once, not at the next tick", waiting - 1, Targeting.queued());
        Targeting.tick();
        assertEq(helper, "⭐ and then never calls back", 0, called[1]);

        TargetingRequest again = Targeting.startAsync(self, TargetingSourceContext.of(source), List.of(), done -> {
                    called[2]++;
                    found.add(done.actors().size());
                })
                .requeueOnCompletion(true);
        Targeting.tick();
        Targeting.tick();
        assertEq(
                helper, "a requeued search calls back every round, finding the source each time", List.of(1, 1), found);
        assertTrue(
                helper,
                "its results emptied for the next round, as Unreal's requeue does",
                again.actors().isEmpty() && !again.isComplete());
        assertTrue(helper, "and it can be taken back while it goes round", Targeting.remove(again));

        long budget = Targeting.maxAsyncTickNanos;
        try {
            Targeting.maxAsyncTickNanos = 0L;
            TargetingRequest slow = Targeting.startAsync(
                    TargetingPreset.of(
                            new SourceActorSelection(), new SourceActorSelection(), new SourceActorSelection()),
                    TargetingSourceContext.of(source),
                    List.of(),
                    null);
            Targeting.tick();
            assertTrue(helper, "one task on the first tick", !slow.isComplete());
            Targeting.tick();
            assertTrue(helper, "one on the second", !slow.isComplete());
            Targeting.tick();
            assertTrue(helper, "⭐ and done on the third — never none a tick", slow.isComplete());
        } finally {
            Targeting.maxAsyncTickNanos = budget;
        }
        assertEq(helper, "nothing left queued", 0, Targeting.queued());
        gone(source);
        helper.succeed();
    }

    // ---- filters and sorts ----------------------------------------------------------------------

    /** A sort by a number the test fixes per body — to see the arithmetic, not a distance. */
    public static final class FixedScore extends SortTask {
        static final TargetingTaskTypes.Type<FixedScore> TYPE =
                TargetingTaskTypes.register("estest:fixed_score", FixedScore::new);
        final List<Entity> order = new ArrayList<>();
        final List<Float> raw = new ArrayList<>();

        @Override
        public TargetingTaskTypes.Type<?> type() {
            return TYPE;
        }

        @Override
        protected float rawScore(TargetingRequest request, TargetingResult result) {
            int at = order.indexOf(result.actor());
            return at < 0 ? 0f : raw.get(at);
        }
    }

    /** A filter that drops one body the test names. */
    public static final class Drop extends FilterTask {
        static final TargetingTaskTypes.Type<Drop> TYPE = TargetingTaskTypes.register("estest:drop", Drop::new);
        Entity dropped;

        @Override
        public TargetingTaskTypes.Type<?> type() {
            return TYPE;
        }

        @Override
        protected boolean shouldRemove(TargetingRequest request, TargetingResult result) {
            return result.actor() == dropped;
        }
    }

    /**
     * Sorts add up; filters keep the order. Two sorts rank by the sum of both, each counted from 0 to
     * 1 against its own largest (Unreal's {@code TargetingSortTask_Base}); a filter after them keeps what
     * stays in order, where Unreal's swap-removal moves the last into the hole.
     */
    @GameTest(template = "empty", batch = "c5_sorts")
    @PrefixGameTestTemplate(false)
    public static void sortsAddUpAndFiltersKeepTheOrder(GameTestHelper helper) {
        buildFloor(helper);
        Entity source = pig(helper, new BlockPos(1, 2, 1));
        List<Entity> bodies = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            bodies.add(pig(helper, new BlockPos(3 + i, 2, 3)));
        }
        FixedScore first = new FixedScore();
        FixedScore second = new FixedScore();
        first.order.addAll(bodies);
        second.order.addAll(bodies);
        // first: 10 20 30 40 → 0.25 0.5 0.75 1; second: 0.4 0 0 0 → 1 0 0 0; totals 1.25 0.5 0.75 1.
        // Scales far apart on purpose: summed raw, the first sort's tens would drown the second's 0.4
        first.raw.addAll(List.of(10f, 20f, 30f, 40f));
        second.raw.addAll(List.of(0.4f, 0f, 0f, 0f));
        List<Entity> ranked = Targeting.execute(
                        TargetingPreset.of(first, second), TargetingSourceContext.of(source), bodies)
                .actors();
        assertEq(
                helper,
                "⭐ ranked by the sum",
                List.of(bodies.get(1), bodies.get(2), bodies.get(3), bodies.get(0)),
                ranked);

        Drop drop = new Drop();
        drop.dropped = bodies.get(2);
        List<Entity> kept = Targeting.execute(
                        TargetingPreset.of(first, second, drop), TargetingSourceContext.of(source), bodies)
                .actors();
        assertEq(
                helper,
                "⭐ a filter after the sort keeps the rest in order",
                List.of(bodies.get(1), bodies.get(3), bodies.get(0)),
                kept);

        first.ascending = false;
        List<Entity> descending = Targeting.execute(
                        TargetingPreset.of(first), TargetingSourceContext.of(source), bodies)
                .actors();
        assertEq(
                helper,
                "descending is largest first",
                List.of(bodies.get(3), bodies.get(2), bodies.get(1), bodies.get(0)),
                descending);
        gone(source);
        gone(bodies.toArray(Entity[]::new));
        helper.succeed();
    }

    // ---- through an ability ---------------------------------------------------------------------

    private static final String PRESET_REF = "estest:lock_on";
    private static final String FILTER_REF = "estest:alive_only";
    private static final String ABILITY_REF = "estest:targeting_ability";
    private static final String MARK = "estest:targeting_mark";
    private static final String MARK_SET = "estest:targeting_marks";
    private static final String MARKS = "estest:targeting_marked";

    static {
        AttributeSets.register(AttributeSetDef.of(MARK_SET, AttributeDef.atLeast(MARKS, 0f, 0f)));
    }

    private static AbilitySystemComponent withSystem(GameTestHelper helper, Entity pig, CompoundTag graph) {
        AbilityDef ability = graph == null
                ? null
                : AbilityDef.of(ABILITY_REF, graph, AbilitySettings.of(null, null, null, null, null, "", ""));
        var assets = withTargetingPresets(
                withAbilities(
                        withEffects(
                                clipLibrary(ref -> null, ref -> null),
                                ref -> MARK.equals(ref)
                                        ? EffectDef.instant(MARK, EffectModifier.of(MARKS, ModOp.ADD_BASE, 1f))
                                        : null),
                        ref -> ABILITY_REF.equals(ref) ? ability : null),
                ref -> PRESET_REF.equals(ref) ? lockOn(4f) : null);
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), assets, root -> {
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAttributeSets(List.of(AttributeSets.VITALS, MARK_SET));
            root.addComponent(system);
        });
        return component.owner().getComponent(AbilitySystemComponent.class);
    }

    /**
     * An ability that locks on and strikes: {@code Perform Targeting} resolves its preset through the
     * body's library, and its target data goes straight into {@code Apply Gameplay Effect To Target} — now,
     * and with {@code Allow Async} on the tick after.
     */
    @GameTest(template = "empty", batch = "c5_task")
    @PrefixGameTestTemplate(false)
    public static void anAbilityLocksOnThroughItsLibrary(GameTestHelper helper) {
        buildFloor(helper);
        Entity caster = pig(helper, new BlockPos(1, 2, 1));
        Entity foe = pig(helper, new BlockPos(3, 2, 1));
        AbilitySystemComponent casting = withSystem(helper, caster, lockOnGraph(false));
        AbilitySystemComponent struck = withSystem(helper, foe, null);
        frameThenTick(caster);
        int handle = casting.grantAbility(GameplayAssets.get(ESAssetKinds.ABILITY, casting, ABILITY_REF), 1);
        assertTrue(helper, "it starts", casting.tryActivateAbility(handle));
        frameThenTick(caster);
        assertEq(helper, "⭐ the foe it locked on to took the effect", 1f, struck.attribute(MARKS), EPS);
        assertEq(helper, "and not the caster", 0f, casting.attribute(MARKS), EPS);
        casting.endAbility(handle, false);

        Entity third = pig(helper, new BlockPos(1, 2, 3));
        AbilitySystemComponent later = withSystem(helper, third, lockOnGraph(true));
        int async = later.grantAbility(GameplayAssets.get(ESAssetKinds.ABILITY, later, ABILITY_REF), 1);
        assertTrue(helper, "the async one starts", later.tryActivateAbility(async));
        float before = struck.attribute(MARKS);
        assertEq(helper, "and has struck nothing yet", before, struck.attribute(MARKS), EPS);
        Targeting.tick();
        assertEq(helper, "⭐ and strikes when the tick finishes its search", before + 1f, struck.attribute(MARKS), EPS);
        later.endAbility(async, false);
        gone(caster, foe, third);
        helper.succeed();
    }

    // ---- from a character's script ----------------------------------------------------------------

    private static final String SCRIPT_REF = "estest:targeting_script";
    private static final String PING = "event.targeting.ping";

    /**
     * {@code Custom Script Event(search / search_async) → Perform Targeting → Targeted → Apply Effect To Targets(mark)};
     * {@code Custom Script Event(filter) → Perform Targeting → Targeted → Perform Filtering(alive only, its targets)
     * → Targeted → Apply Effect To Targets(mark)};
     * {@code Custom Script Event(send) → Make Gameplay Event Data(ping, 3) → Send Gameplay Event(payload)}.
     */
    private static CompoundTag searchScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        int row = 0;
        for (boolean async : new boolean[] {false, true}) {
            NodeModel event = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, row));
            setOption(event, "name", async ? "search_async" : "search");
            NodeModel search = addFunction(
                    model, PerformTargetingAction.class, "performTargetingAsyncAction", new Vector2f(200, row));
            setInputConstant(search, "targetingPreset", PRESET_REF);
            setInputConstant(search, "useAsyncTargeting", async);
            wire(model, event, "next", search, "trigger");
            NodeModel strike = addFunction(
                    model, AbilitySystemComponent.class, "applyGameplayEffectToTargets", new Vector2f(400, row));
            setInputConstant(strike, EFFECT_CLASS_PIN, MARK);
            wire(model, search, "targeted", strike, "trigger");
            wire(model, search, "targets", strike, "targets");
            row += 300;
        }
        // filter: what the search found, handed to a preset with no selection of its own
        NodeModel filter = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, row));
        setOption(filter, "name", "filter");
        NodeModel found =
                addFunction(model, PerformTargetingAction.class, "performTargetingAsyncAction", new Vector2f(200, row));
        setInputConstant(found, "targetingPreset", PRESET_REF);
        wire(model, filter, "next", found, "trigger");
        NodeModel kept =
                addFunction(model, PerformTargetingAction.class, "performFilteringAsyncAction", new Vector2f(400, row));
        setInputConstant(kept, "targetingPreset", FILTER_REF);
        wire(model, found, "targeted", kept, "trigger");
        wire(model, found, "targets", kept, "inTargets");
        NodeModel strikeKept = addFunction(
                model, AbilitySystemComponent.class, "applyGameplayEffectToTargets", new Vector2f(600, row));
        setInputConstant(strikeKept, EFFECT_CLASS_PIN, MARK);
        wire(model, kept, "targeted", strikeKept, "trigger");
        wire(model, kept, "targets", strikeKept, "targets");
        row += 300;
        // immediate: the search as a plain function, for a script that holds no task
        NodeModel immediate = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, row));
        setOption(immediate, "name", "immediate");
        NodeModel executed =
                addFunction(model, PerformTargetingAction.class, "executeTargetingRequest", new Vector2f(200, row));
        setInputConstant(executed, "targetingPreset", PRESET_REF);
        wire(model, immediate, "next", executed, "trigger");
        NodeModel results = GraphAuthoring.addBreak(model, TargetingResults.class, new Vector2f(400, row + 100));
        wire(model, executed, MemberNodes.RESULT, results, MemberNodes.STRUCT);
        NodeModel strikeNow = addFunction(
                model, AbilitySystemComponent.class, "applyGameplayEffectToTargets", new Vector2f(600, row));
        setInputConstant(strikeNow, EFFECT_CLASS_PIN, MARK);
        wire(model, executed, "next", strikeNow, "trigger");
        wire(model, results, "targets", strikeNow, "targets");
        row += 300;
        NodeModel send = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, row));
        setOption(send, "name", "send");
        NodeModel payload =
                addFunction(model, GameplayEventData.class, "makeGameplayEventData", new Vector2f(200, row + 100));
        setInputConstant(payload, "eventTag", PING);
        setInputConstant(payload, "eventMagnitude", 3f);
        NodeModel tell =
                addFunction(model, AbilitySystemLibrary.class, "sendGameplayEventToActor", new Vector2f(400, row));
        wire(model, send, "next", tell, "trigger");
        wire(model, payload, MemberNodes.RESULT, tell, "payload");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * A character's script locks on too — {@code Perform Targeting} now, and with
     * {@code Use Async Targeting} resumed from the tick that finishes the search (Unreal's async action), unless the
     * script stops first; {@code Perform Filtering} over what a search found; and {@code Send Gameplay Event} sends a
     * payload made by {@code Make Gameplay Event Data} under its tag.
     */
    @GameTest(template = "empty", batch = "c5_script")
    @PrefixGameTestTemplate(false)
    public static void aScriptLocksOnNowAndLater(GameTestHelper helper) {
        buildFloor(helper);
        Entity caster = pig(helper, new BlockPos(1, 2, 1));
        Entity foe = pig(helper, new BlockPos(3, 2, 1));
        // one tag for every lookup, as a library hands out: a fresh one each time is the script saved over each time
        CompoundTag search = searchScript();
        var assets = withTargetingPresets(
                withEffects(
                        clipLibrary(ref -> null, ref -> SCRIPT_REF.equals(ref) ? search : null),
                        ref -> MARK.equals(ref)
                                ? EffectDef.instant(MARK, EffectModifier.of(MARKS, ModOp.ADD_BASE, 1f))
                                : null),
                ref -> PRESET_REF.equals(ref)
                        ? lockOn(4f)
                        : FILTER_REF.equals(ref) ? TargetingPreset.of(new AliveFilter()) : null);
        var component = giveBlueprintUnresolved(caster, montageSlotBlueprint("idle"), assets, root -> {
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAttributeSets(List.of(AttributeSets.VITALS, MARK_SET));
            root.addComponent(system);
            var scripted = new ScriptComponent();
            scripted.setScriptRef(SCRIPT_REF);
            root.addComponent(scripted);
        });
        var script = component.owner().getComponent(ScriptComponent.class);
        AbilitySystemComponent own = component.owner().getComponent(AbilitySystemComponent.class);
        AbilitySystemComponent struck = withSystem(helper, foe, null);
        frameThenTick(caster);

        assertTrue(helper, "the search ran", script.callCustomScriptEvent("search"));
        assertEq(helper, "⭐ now: the foe took it before the call returned", 1f, struck.attribute(MARKS), EPS);

        assertTrue(helper, "the async search started", script.callCustomScriptEvent("search_async"));
        assertEq(helper, "async: nothing yet", 1f, struck.attribute(MARKS), EPS);
        Targeting.tick();
        assertEq(helper, "⭐ and the tick that finished it resumed the script", 2f, struck.attribute(MARKS), EPS);

        assertTrue(helper, "the filtering ran", script.callCustomScriptEvent("filter"));
        assertEq(
                helper,
                "⭐ Perform Filtering kept what it was handed, with no selection of its own",
                3f,
                struck.attribute(MARKS),
                EPS);

        assertTrue(helper, "the immediate search ran", script.callCustomScriptEvent("immediate"));
        assertEq(
                helper,
                "⭐ Execute Targeting Request handed back what it found, there and then",
                4f,
                struck.attribute(MARKS),
                EPS);

        List<GameplayEventData> heard = new ArrayList<>();
        var listening = own.addEventListener(GameplayTag.of(PING), true, heard::add);
        assertTrue(helper, "the send ran", script.callCustomScriptEvent("send"));
        listening.close();
        assertEq(helper, "⭐ the payload arrived under its own tag", 1, heard.size());
        assertEq(helper, "carrying its magnitude", 3f, heard.getFirst().magnitude(), EPS);
        // ours: Unreal passes a payload on as it is, so an instigator and a target nobody set stay empty
        assertTrue(
                helper,
                "⭐ who it left empty was filled in: the script's body sent it, to itself",
                heard.getFirst().instigator() == caster && heard.getFirst().target() == caster);

        int queued = Targeting.queued();
        assertTrue(helper, "another async search started", script.callCustomScriptEvent("search_async"));
        assertEq(helper, "and is waiting in the queue", queued + 1, Targeting.queued());
        script.setEnabled(false);
        // the queue, not the marks: a switched-off script ignores what its tasks fire anyway, so the marks would
        // stay put even if the search went on
        assertEq(helper, "⭐ the script switched off took its search out of the queue", queued, Targeting.queued());
        gone(caster, foe);
        helper.succeed();
    }

    private static CompoundTag lockOnGraph(boolean async) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel search =
                addFunction(model, PerformTargetingTask.class, "performTargetingRequest", new Vector2f(200, 0));
        setInputConstant(search, "inTargetingPreset", PRESET_REF);
        setInputConstant(search, "allowAsync", async);
        wire(model, activate, "next", search, "trigger");
        NodeModel strike =
                addFunction(model, AbilityActivation.class, "applyGameplayEffectToTarget", new Vector2f(400, 0));
        setInputConstant(strike, EFFECT_CLASS_PIN, MARK);
        wire(model, search, "onTargetReady", strike, "trigger");
        wire(model, search, "targetData", strike, "targetData");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }
}
