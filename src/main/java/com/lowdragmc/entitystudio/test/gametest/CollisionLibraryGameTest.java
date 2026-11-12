package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionLibrary;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.collision.OverlapResults;
import com.lowdragmc.entitystudio.runtime.collision.TraceResults;
import com.lowdragmc.entitystudio.runtime.debug.DrawDebugTrace;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>Every shape and family of {@link CollisionLibrary}, called as a script calls them</b> — the functions' own
 * work: which filter each family asks with, a shape's size and turn reaching the query, the overlaps' place, who is
 * left out. That a graph reaches them is {@code CollisionNodesGameTest}'s.
 *
 * <p>⚠️ Turns are asserted through the overlaps, which stand on their object's place in doubles: a trace's ends are
 * vector pins, floats, a block apart where a game test is put, so the traces only ask a target too big to miss.
 *
 * <p>⚠️ By membership throughout: a shape this size reaches the next scene's bodies now and then.
 */
@GameTestHolder(EntityStudio.MODID)
public final class CollisionLibraryGameTest {

    private static final Vector3f HERE = new Vector3f();

    private CollisionLibraryGameTest() {}

    /**
     * The caster, with an attack volume on it lit for good, an ordinary pig two blocks along x, one six blocks along
     * x, and one four blocks along z wearing a hurt volume big enough for a trace's float ends to meet it.
     */
    private record Scene(
            Pig caster,
            PrefabInstance tree,
            ColliderComponent blade,
            Pig near,
            Pig far,
            Pig marked,
            ScriptContext run) {}

    @Nullable
    private static Scene scene(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            return null;
        }
        CollisionProfiles.bootstrap();
        buildFloor(helper);
        Pig near = pig(helper, new BlockPos(4, 2, 4));
        Pig far = pig(helper, new BlockPos(8, 2, 4));
        Pig marked = pig(helper, new BlockPos(2, 2, 8));
        ColliderGameTest.mounted(helper, marked, volume -> volume.shape().radius = 1.5f);
        Pig caster = pig(helper, new BlockPos(2, 2, 4));
        PrefabInstance tree = MoverPrefabs.giveBody(caster, () -> {
            ESObject root = new ESObject("body");
            ColliderComponent blade = ColliderComponent.attackVolume(EsShape.sphere(2.5f));
            blade.setCollisionEnabled(true);
            blade.offset().set(0f, 1f, 0f);
            root.addComponent(blade);
            return root;
        });
        assertTrue(helper, "the caster's tree built", tree != null);
        for (int i = 0; i < 2; i++) {
            ESGameTestHelpers.tick(caster);
            ESGameTestHelpers.tick(marked);
        }
        ColliderComponent blade = tree.root().getComponent(ColliderComponent.class);
        assertTrue(helper, "and its blade is in the world", blade != null && blade.isInWorld());
        return new Scene(caster, tree, blade, near, far, marked, ScriptContext.of(tree.root(), null, 0f, null));
    }

    // ---- overlaps ----

    private static OverlapResults sphere(
            Scene s, String objectTypes, @Nullable List<Entity> ignored, boolean ignoreSelf) {
        return CollisionLibrary.sphereOverlapActors(
                s.run(), s.tree().root(), HERE, 3f, objectTypes, ignored, ignoreSelf, DrawDebugTrace.NONE, 0, 0, 0f);
    }

    /**
     * ⭐ The three families of a sphere on the caster, Sphere Pos left at zero: For Objects finds bodies of the types
     * ticked, By Channel whoever answers it, By Profile whoever answers the profile — and Ignore Self, Actors To Ignore
     * and an Only Object Types naming nothing registered each leave out what they say.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theSphereOverlapsFindWhatTheirFamilyAsksFor(GameTestHelper helper) {
        Scene s = scene(helper);
        if (s == null) {
            helper.succeed();
            return;
        }
        OverlapResults bodies = sphere(s, CollisionChannels.BODY_ID, null, true);
        assertTrue(
                helper,
                "For Objects, bodies: the near pig, on the caster where Sphere Pos is zero: " + bodies.actors(),
                bodies.any() && bodies.actors().contains(s.near()));
        assertTrue(
                helper,
                "not the far one, nor the caster itself",
                !bodies.actors().contains(s.far()) && !bodies.actors().contains(s.caster()));
        assertTrue(
                helper,
                "Ignore Self off: the caster too",
                sphere(s, CollisionChannels.BODY_ID, null, false).actors().contains(s.caster()));
        assertTrue(
                helper,
                "Actors To Ignore: not the near pig",
                !sphere(s, CollisionChannels.BODY_ID, List.of(s.near()), true)
                        .actors()
                        .contains(s.near()));
        assertTrue(
                helper,
                "a type nothing is, nothing",
                !sphere(s, CollisionChannels.TRIGGER_ID, null, true).actors().contains(s.near()));

        OverlapResults channel = CollisionLibrary.sphereOverlapActorsByChannel(
                s.run(),
                s.tree().root(),
                HERE,
                3f,
                CollisionChannels.ATTACK_ID,
                "",
                null,
                true,
                DrawDebugTrace.NONE,
                0,
                0,
                0f);
        assertTrue(helper, "By Channel, attack: the near pig", channel.actors().contains(s.near()));
        OverlapResults narrowed = CollisionLibrary.sphereOverlapActorsByChannel(
                s.run(),
                s.tree().root(),
                HERE,
                3f,
                CollisionChannels.ATTACK_ID,
                CollisionChannels.TRIGGER_ID,
                null,
                true,
                DrawDebugTrace.NONE,
                0,
                0,
                0f);
        assertTrue(
                helper,
                "the same, triggers only: not the pig",
                !narrowed.actors().contains(s.near()));
        OverlapResults unknown = CollisionLibrary.sphereOverlapActorsByChannel(
                s.run(),
                s.tree().root(),
                HERE,
                3f,
                CollisionChannels.ATTACK_ID,
                "estest:no_such_type",
                null,
                true,
                DrawDebugTrace.NONE,
                0,
                0,
                0f);
        assertEq(helper, "only a type nothing registered: nothing at all, not everything", false, unknown.any());
        OverlapResults profile = CollisionLibrary.sphereOverlapActorsByProfile(
                s.run(),
                s.tree().root(),
                HERE,
                3f,
                CollisionProfiles.ATTACK_VOLUME,
                "",
                null,
                true,
                DrawDebugTrace.NONE,
                0,
                0,
                0f);
        assertTrue(
                helper,
                "By Profile, the attack volume's: the near pig",
                profile.actors().contains(s.near()));
        helper.succeed();
    }

    /**
     * ⭐ A box and a capsule are the size and the turn their pins say: long along x they reach the pig two blocks along
     * x; turned a quarter about up (a box) or laid along x by a roll (a capsule, standing on its own up), they do or do
     * not — Orientation's x, y, z are pitch, yaw, roll in degrees.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBoxAndACapsuleAreTheSizeAndTurnTheirPinsSay(GameTestHelper helper) {
        Scene s = scene(helper);
        if (s == null) {
            helper.succeed();
            return;
        }
        Vector3f longX = new Vector3f(2.5f, 0.5f, 0.3f);
        assertTrue(
                helper,
                "a box long along x reaches the near pig",
                CollisionLibrary.boxOverlapActors(
                                s.run(),
                                s.tree().root(),
                                HERE,
                                longX,
                                new Vector3f(),
                                CollisionChannels.BODY_ID,
                                null,
                                true,
                                DrawDebugTrace.NONE,
                                0,
                                0,
                                0f)
                        .actors()
                        .contains(s.near()));
        assertTrue(
                helper,
                "turned a quarter about up (yaw 90) it lies along z and does not",
                !CollisionLibrary.boxOverlapActors(
                                s.run(),
                                s.tree().root(),
                                HERE,
                                longX,
                                new Vector3f(0f, 90f, 0f),
                                CollisionChannels.BODY_ID,
                                null,
                                true,
                                DrawDebugTrace.NONE,
                                0,
                                0,
                                0f)
                        .actors()
                        .contains(s.near()));
        assertTrue(
                helper,
                "By Channel and By Profile boxes take the same size",
                CollisionLibrary.boxOverlapActorsByChannel(
                                        s.run(),
                                        s.tree().root(),
                                        HERE,
                                        longX,
                                        new Vector3f(),
                                        CollisionChannels.ATTACK_ID,
                                        "",
                                        null,
                                        true,
                                        DrawDebugTrace.NONE,
                                        0,
                                        0,
                                        0f)
                                .actors()
                                .contains(s.near())
                        && CollisionLibrary.boxOverlapActorsByProfile(
                                        s.run(),
                                        s.tree().root(),
                                        HERE,
                                        longX,
                                        new Vector3f(),
                                        CollisionProfiles.ATTACK_VOLUME,
                                        "",
                                        null,
                                        true,
                                        DrawDebugTrace.NONE,
                                        0,
                                        0,
                                        0f)
                                .actors()
                                .contains(s.near()));

        assertTrue(
                helper,
                "a capsule standing up, thin, does not reach it",
                !CollisionLibrary.capsuleOverlapActors(
                                s.run(),
                                s.tree().root(),
                                HERE,
                                0.3f,
                                2.5f,
                                new Vector3f(),
                                CollisionChannels.BODY_ID,
                                null,
                                true,
                                DrawDebugTrace.NONE,
                                0,
                                0,
                                0f)
                        .actors()
                        .contains(s.near()));
        Vector3f laidAlongX = new Vector3f(0f, 0f, 90f);
        assertTrue(
                helper,
                "rolled onto its side (roll 90) it lies along x and does",
                CollisionLibrary.capsuleOverlapActors(
                                s.run(),
                                s.tree().root(),
                                HERE,
                                0.3f,
                                2.5f,
                                laidAlongX,
                                CollisionChannels.BODY_ID,
                                null,
                                true,
                                DrawDebugTrace.NONE,
                                0,
                                0,
                                0f)
                        .actors()
                        .contains(s.near()));
        assertTrue(
                helper,
                "and so By Channel and By Profile",
                CollisionLibrary.capsuleOverlapActorsByChannel(
                                        s.run(),
                                        s.tree().root(),
                                        HERE,
                                        0.3f,
                                        2.5f,
                                        laidAlongX,
                                        CollisionChannels.ATTACK_ID,
                                        "",
                                        null,
                                        true,
                                        DrawDebugTrace.NONE,
                                        0,
                                        0,
                                        0f)
                                .actors()
                                .contains(s.near())
                        && CollisionLibrary.capsuleOverlapActorsByProfile(
                                        s.run(),
                                        s.tree().root(),
                                        HERE,
                                        0.3f,
                                        2.5f,
                                        laidAlongX,
                                        CollisionProfiles.ATTACK_VOLUME,
                                        "",
                                        null,
                                        true,
                                        DrawDebugTrace.NONE,
                                        0,
                                        0,
                                        0f)
                                .actors()
                                .contains(s.near()));
        helper.succeed();
    }

    /**
     * ⭐ Component Overlap Actors with object types listed finds whoever is one of them, from the volume's own shape
     * where it stands; a type nothing near is finds none of ours.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aVolumeAsksForTheObjectTypesListed(GameTestHelper helper) {
        Scene s = scene(helper);
        if (s == null) {
            helper.succeed();
            return;
        }
        OverlapResults bodies =
                s.blade().componentOverlapActors(CollisionChannels.BODY_ID, null, true, DrawDebugTrace.NONE, 0, 0, 0f);
        assertTrue(
                helper,
                "bodies: the near pig, not the caster carrying it: " + bodies.actors(),
                bodies.actors().contains(s.near()) && !bodies.actors().contains(s.caster()));
        assertTrue(helper, "nor the far one", !bodies.actors().contains(s.far()));
        assertTrue(
                helper,
                "triggers: not the pig",
                !s.blade()
                        .componentOverlapActors(CollisionChannels.TRIGGER_ID, null, true, DrawDebugTrace.NONE, 0, 0, 0f)
                        .actors()
                        .contains(s.near()));
        helper.succeed();
    }

    // ---- traces ----

    /**
     * ⭐ Every trace shape in every family, straight down through the pig that wears a hurt volume: For Objects meets
     * it and counts it a block; By Channel (attack, hurt only) and By Profile (an attack volume's) meet it only to
     * overlap it, so nothing blocked — Hit is "something blocked".
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyTraceShapeMeetsWhatItsFamilyAsksFor(GameTestHelper helper) {
        Scene s = scene(helper);
        if (s == null) {
            helper.succeed();
            return;
        }
        Vector3f from =
                new Vector3f((float) s.marked().getX(), (float) s.marked().getY() + 5f, (float)
                        s.marked().getZ());
        Vector3f to = new Vector3f((float) s.marked().getX(), (float) s.marked().getY() + 0.2f, (float)
                s.marked().getZ());
        Vector3f half = new Vector3f(0.3f, 0.3f, 0.3f);
        Vector3f none = new Vector3f();
        String hurt = CollisionChannels.HURT_ID;
        String attack = CollisionChannels.ATTACK_ID;
        String profile = CollisionProfiles.ATTACK_VOLUME;
        DrawDebugTrace off = DrawDebugTrace.NONE;
        ScriptContext run = s.run();
        Object[][] traces = {
            {
                "line, For Objects",
                CollisionLibrary.lineTraceForObjects(run, from, to, hurt, null, true, off, 0, 0, 0f),
                true
            },
            {
                "line, By Channel",
                CollisionLibrary.lineTraceByChannel(run, from, to, attack, hurt, null, true, off, 0, 0, 0f),
                false
            },
            {
                "line, By Profile",
                CollisionLibrary.lineTraceByProfile(run, from, to, profile, hurt, null, true, off, 0, 0, 0f),
                false
            },
            {
                "sphere, For Objects",
                CollisionLibrary.sphereTraceForObjects(run, from, to, 0.3f, hurt, null, true, off, 0, 0, 0f),
                true
            },
            {
                "sphere, By Channel",
                CollisionLibrary.sphereTraceByChannel(run, from, to, 0.3f, attack, hurt, null, true, off, 0, 0, 0f),
                false
            },
            {
                "sphere, By Profile",
                CollisionLibrary.sphereTraceByProfile(run, from, to, 0.3f, profile, hurt, null, true, off, 0, 0, 0f),
                false
            },
            {
                "box, For Objects",
                CollisionLibrary.boxTraceForObjects(run, from, to, half, none, hurt, null, true, off, 0, 0, 0f),
                true
            },
            {
                "box, By Channel",
                CollisionLibrary.boxTraceByChannel(run, from, to, half, none, attack, hurt, null, true, off, 0, 0, 0f),
                false
            },
            {
                "box, By Profile",
                CollisionLibrary.boxTraceByProfile(run, from, to, half, none, profile, hurt, null, true, off, 0, 0, 0f),
                false
            },
            {
                "capsule, For Objects",
                CollisionLibrary.capsuleTraceForObjects(
                        run, from, to, 0.3f, 0.3f, none, hurt, null, true, off, 0, 0, 0f),
                true
            },
            {
                "capsule, By Channel",
                CollisionLibrary.capsuleTraceByChannel(
                        run, from, to, 0.3f, 0.3f, none, attack, hurt, null, true, off, 0, 0, 0f),
                false
            },
            {
                "capsule, By Profile",
                CollisionLibrary.capsuleTraceByProfile(
                        run, from, to, 0.3f, 0.3f, none, profile, hurt, null, true, off, 0, 0, 0f),
                false
            },
        };
        for (Object[] trace : traces) {
            TraceResults met = (TraceResults) trace[1];
            boolean metIt = met.hits().stream().anyMatch(hit -> hit.volume() != null && hit.entity() == s.marked());
            assertTrue(helper, trace[0] + " meets the pig's hurt volume: " + met.hits(), metIt);
            assertEq(helper, trace[0] + ": whether that blocked", trace[2], met.hit());
            if ((boolean) trace[2]) {
                HitResult blocking = met.blockingHit();
                assertTrue(
                        helper,
                        trace[0] + ": and it is the blocking hit",
                        blocking != null && blocking.entity() == s.marked());
            }
        }
        helper.succeed();
    }
}
