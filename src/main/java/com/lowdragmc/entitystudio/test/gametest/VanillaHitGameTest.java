package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.ChannelResponse;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.collision.VanillaHits;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Minecraft's own aiming finds our colliders — doc 28 §5, through the real helper.
 *
 * <p>Not a test of {@code VanillaHits} in isolation: it calls {@code ProjectileUtil} itself, which is what an arrow, a
 * snowball and the crosshair all call. If the mixin does not apply — a wrong descriptor, a remap that missed, an
 * overload hooked and the other forgotten — these go red, where a unit test of our own class would be blind.
 *
 * <p>The volume is put well above the body on purpose (see {@link #scene}): outside the pig's own bounding box, so
 * vanilla's broad phase does not even return the pig — the case a narrow-phase-only refinement could never have fixed,
 * and the case a dragon's wing actually is.
 */
@GameTestHolder(EntityStudio.MODID)
public final class VanillaHitGameTest {

    private VanillaHitGameTest() {}

    private static final String BATCH = "collider";

    /** Vanilla's own crosshair predicate. */
    private static final Predicate<Entity> PICKABLE = e -> !e.isSpectator() && e.isPickable();

    /** A body carrying one hurt volume six blocks over it, and a shooter well away from both. */
    private record Scene(Pig target, Pig shooter, ColliderComponent volume) {}

    private static Scene scene(GameTestHelper helper) {
        CollisionChannels.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig target = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        ColliderComponent volume = ColliderGameTest.mounted(helper, target, c -> {
            c.shape().radius = 0.6f;
            // Six blocks up, not one or two. It has to be outside the search box a real caller
            // builds (the line, inflated by one) AND further from the body than a player's reach,
            // or the two premises these tests rest on are quietly false — which is how the first
            // draft of this file passed its setup and proved nothing.
            c.offset().set(0f, 6f, 0f);
        });
        ESGameTestHelpers.tick(target);
        ESGameTestHelpers.tick(target);
        Pig shooter = ESGameTestHelpers.pig(helper, new BlockPos(1, 2, 1));
        return new Scene(target, shooter, volume);
    }

    /** A short vertical line through the volume, well above the body. Vertical, so it stays in this scene. */
    private static Vec3 from(Scene scene) {
        Pig t = scene.target();
        return new Vec3(t.getX(), t.getY() + 9.0, t.getZ());
    }

    private static Vec3 to(Scene scene) {
        Pig t = scene.target();
        return new Vec3(t.getX(), t.getY() + 5.0, t.getZ());
    }

    /**
     * The crosshair's overload finds a volume the body's box does not contain. The search box handed to vanilla is the
     * line's own, inflated by one — the shape a real caller builds — and the pig's body is nowhere near it, so
     * vanilla's own loop has nothing to iterate and every part of the answer comes from the collider.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void vanillaAimingFindsAColliderOutsideTheBodyBox(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Scene scene = scene(helper);
        Vec3 from = from(scene);
        Vec3 to = to(scene);
        AABB search = new AABB(from, to).inflate(1.0);
        assertTrue(
                helper,
                "the body itself is not in the search box — this is the broad-phase case",
                !search.intersects(scene.target().getBoundingBox()));

        EntityHitResult hit = ProjectileUtil.getEntityHitResult(scene.shooter(), from, to, search, PICKABLE, 100.0);

        assertTrue(helper, "vanilla's aiming found something", hit != null);
        assertEq(helper, "and it is the body the volume belongs to", scene.target(), hit.getEntity());
        assertTrue(
                helper,
                "at the volume, not at the body's feet",
                hit.getLocation().y > scene.target().getY() + 5.0);
        helper.succeed();
    }

    /** The thrown overload — a different method with its own loop, and arrows use that one. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aThrownProjectileFindsItToo(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Scene scene = scene(helper);
        Vec3 from = from(scene);
        Vec3 to = to(scene);

        EntityHitResult hit = ProjectileUtil.getEntityHitResult(
                helper.getLevel(), scene.shooter(), from, to, new AABB(from, to).inflate(1.0), PICKABLE);

        assertTrue(helper, "the thrown overload found it as well", hit != null);
        assertEq(helper, "and it is the same body", scene.target(), hit.getEntity());
        helper.succeed();
    }

    /**
     * A volume that ignores {@code es:vanilla_aim} is invisible to Minecraft's aiming — a row of the response table.
     * The other direction of the same assertion, which stops "always hits" from passing the two above.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aVolumeMayOptOutOfVanillaAiming(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Scene scene = scene(helper);
        assertTrue(
                helper,
                "by default a hurt volume is aimed at",
                scene.volume().responseTo(CollisionChannels.VANILLA_AIM_ID) != ChannelResponse.IGNORE);

        scene.volume().setResponse(CollisionChannels.VANILLA_AIM_ID, ChannelResponse.IGNORE);
        ESGameTestHelpers.tick(scene.target());

        Vec3 from = from(scene);
        Vec3 to = to(scene);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(
                scene.shooter(), from, to, new AABB(from, to).inflate(1.0), PICKABLE, 100.0);

        assertTrue(helper, "an opted-out volume is not aimed at", hit == null);
        helper.succeed();
    }

    /**
     * Precise first, for vanilla's aim too (doc 41 §18 #5): while a volume answers the aim, the body's own box is not
     * aimed at — a line through the pig's box and nowhere near its volume
     * meets nothing — and once no volume answers, the box does, rather than the entity becoming
     * unhittable. The second half is what a server not posing a rig relies on.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void theBodysBoxIsAimedAtOnlyWhenNoVolumeAnswers(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Scene scene = scene(helper);
        Pig target = scene.target();
        Vec3 from = new Vec3(target.getX(), target.getY() + 3.0, target.getZ());
        Vec3 to = new Vec3(target.getX(), target.getY() + 0.2, target.getZ());
        AABB search = new AABB(from, to).inflate(1.0);
        assertTrue(
                helper,
                "the line runs through the pig's box, which is the premise",
                search.intersects(target.getBoundingBox()));

        assertTrue(
                helper,
                "with a volume answering the aim, the box is not aimed at",
                ProjectileUtil.getEntityHitResult(scene.shooter(), from, to, search, PICKABLE, 100.0) == null);

        scene.volume().setResponse(CollisionChannels.VANILLA_AIM_ID, ChannelResponse.IGNORE);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(scene.shooter(), from, to, search, PICKABLE, 100.0);
        assertTrue(helper, "with none answering, the box is", hit != null);
        assertEq(helper, "and it is the pig", target, hit.getEntity());
        helper.succeed();
    }

    /**
     * The server's reach check reaches a collider the body's box cannot — the half a player would notice as "I clicked
     * the wing, the sword swung, nothing happened": the client picks the target and sends its id, and the server
     * re-measures to {@code entity.getBoundingBox()}. Asserted against the body's own box first, so the collider is
     * doing the work rather than the player merely being close enough anyway.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCollidersReachIsTheServersReachToo(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        Scene scene = scene(helper);
        var player = helper.makeMockServerPlayerInLevel();
        // standing at the volume, six blocks above the body it belongs to
        Pig target = scene.target();
        player.setPos(target.getX() + 1.0, target.getY() + 6.0, target.getZ());

        assertTrue(
                helper,
                "vanilla's own check fails from here — the body is six blocks below",
                !player.canInteractWithEntity(target.getBoundingBox(), 1.0));
        assertTrue(helper, "but the volume is within reach", VanillaHits.anyColliderWithinReach(player, target, 1.0));

        // ...and it is the volume that decides, not merely "this entity has one somewhere"
        player.setPos(target.getX() + 12.0, target.getY() + 6.0, target.getZ());
        assertTrue(
                helper,
                "twelve blocks away, nothing is within reach",
                !VanillaHits.anyColliderWithinReach(player, target, 1.0));
        helper.succeed();
    }

    /**
     * A volume inside a nested prefab is within reach too (doc 42 §7.1) — a dragon whose wing
     * is a prefab of its own. The reach check gathers the body's colliders by walking its trees, and
     * that walk used to stop at a nested prefab: the wing was in the level and took arrows, and a
     * player standing at it could not strike it.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aVolumeInsideANestedPrefabIsWithinReachToo(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return;
        }
        CollisionChannels.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        Pig target = ESGameTestHelpers.pig(helper, new BlockPos(4, 2, 4));
        ColliderGameTest.mountedInANestedPrefab(helper, target, c -> {
            c.shape().radius = 0.6f;
            c.offset().set(0f, 6f, 0f); // out of reach of the body, as in the scene above
        });
        ESGameTestHelpers.tick(target);
        ESGameTestHelpers.tick(target);
        var player = helper.makeMockServerPlayerInLevel();
        player.setPos(target.getX() + 1.0, target.getY() + 6.0, target.getZ());

        assertTrue(
                helper,
                "vanilla's own check fails from here — the body is six blocks below",
                !player.canInteractWithEntity(target.getBoundingBox(), 1.0));
        assertTrue(
                helper,
                "but the nested volume is within reach",
                VanillaHits.anyColliderWithinReach(player, target, 1.0));
        helper.succeed();
    }
}
