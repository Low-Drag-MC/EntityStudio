package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.frameThenTick;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.prefab.AttachStatus;
import com.lowdragmc.entitystudio.runtime.prefab.AttachmentRule;
import com.lowdragmc.entitystudio.runtime.prefab.DetachmentRule;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentType;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.Prefabs;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * An object attached to another mount's object (doc 76 §10.3): it hangs from that object instead of its parent and
 * stays in its own tree; a name the tree lacks gives its root, a mount the entity lacks its own parent until the mount
 * comes; a loop is refused; the run-time calls follow Unreal's rules; the attachment is saved and copied.
 *
 * <p>The body is {@code Body → arm (0, 1, 0) → hand (0.5, 0, 0), turned 90° about y}, its root raised half a block so
 * "on the body's root" and "on the weapon's own parent" are told apart. The weapon is {@code Weapon → grip (0, 0,
 * 0.25), attached to body / hand → tip (0, 0, 1)}.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ObjectAttachGameTest {

    private static final float EPS = 1e-4f;
    private static final ResourceLocation BODY = id("attach_body");
    private static final ResourceLocation WEAPON = id("attach_weapon");
    private static final ResourceLocation LOST = id("attach_lost");
    private static final ResourceLocation LOOSE = id("attach_loose");
    private static final Vector3f OFFSET = new Vector3f(0f, 0f, 0.25f);

    private ObjectAttachGameTest() {}

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("estest", path);
    }

    private static ESObject body() {
        ESObject root = new ESObject("Body");
        root.transform().localPosition(0f, 0.5f, 0f);
        ESObject arm = new ESObject("arm");
        arm.transform().localPosition(0f, 1f, 0f);
        root.addChild(arm);
        ESObject hand = new ESObject("hand");
        hand.transform().localPosition(0.5f, 0f, 0f);
        hand.transform().localRotation(new Quaternionf().rotateY((float) Math.toRadians(90)));
        arm.addChild(hand);
        return root;
    }

    private static ESObject weapon(String target) {
        ESObject root = new ESObject("Weapon");
        ESObject grip = new ESObject("grip");
        grip.transform().localPosition(OFFSET);
        grip.setAttachment(ESMount.BODY, target);
        root.addChild(grip);
        ESObject tip = new ESObject("tip");
        tip.transform().localPosition(0f, 0f, 1f);
        grip.addChild(tip);
        return root;
    }

    private static ESObject loose() {
        ESObject root = new ESObject("Loose");
        ESObject grip = new ESObject("grip");
        grip.transform().localPosition(0.3f, 0.2f, 0f);
        root.addChild(grip);
        return root;
    }

    private static void withFixture(Runnable test) {
        List<ResourceLocation> ids = List.of(BODY, WEAPON, LOST, LOOSE);
        ids.forEach(Prefabs::unregister);
        Prefabs.register(BODY, ObjectAttachGameTest::body);
        Prefabs.register(WEAPON, () -> weapon("hand"));
        Prefabs.register(LOST, () -> weapon("nowhere"));
        Prefabs.register(LOOSE, ObjectAttachGameTest::loose);
        try {
            test.run();
        } finally {
            ids.forEach(Prefabs::unregister);
        }
    }

    private static ESObject object(Entity host, String mount, String name) {
        PrefabInstance tree = ESEntityRuntime.instance(host, mount);
        if (tree == null) {
            throw new IllegalStateException("no tree on " + mount);
        }
        return tree.root().findByName(name);
    }

    /** Where {@code object} is in its tree, {@code offset} from it. */
    private static Vector3f at(ESObject object, Vector3f offset) {
        return object.transform().localToWorld().transformPosition(new Vector3f(offset));
    }

    private static Vector3f at(ESObject object) {
        return object.transform().worldPosition();
    }

    private static void assertNear(GameTestHelper helper, String label, Vector3f expected, Vector3f actual) {
        assertTrue(helper, label + ": expected " + expected + ", was " + actual, expected.distance(actual) < EPS);
    }

    /** The prefab says it: the grip hangs from the hand at its offset, the tip under the grip, and both follow the arm. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAttachedObjectFollowsTheOtherMountsObject(GameTestHelper helper) {
        withFixture(() -> {
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity.of(host).addESMount(new ESMount(ESMount.BODY, BODY, ESMountFlags.SKIN));
            IESEntity.of(host).addESMount(new ESMount("weapon", WEAPON, ESMountFlags.ADDITIVE));
            frameThenTick(host);
            ESObject hand = object(host, ESMount.BODY, "hand");
            ESObject grip = object(host, "weapon", "grip");
            ESObject tip = object(host, "weapon", "tip");
            assertEq(helper, "⭐ on the hand", AttachStatus.ATTACHED, grip.attachStatus());
            assertTrue(helper, "the hand is its target", grip.attachTarget() == hand);
            assertTrue(
                    helper,
                    "and it is still the weapon's",
                    grip.parent() == grip.root() && grip.root().name().equals("Weapon"));
            assertNear(helper, "⭐ the grip at its offset from the hand", at(hand, OFFSET), at(grip));
            assertNear(helper, "the tip under it", at(hand, new Vector3f(0f, 0f, 1.25f)), at(tip));
            // the offset is turned with the hand: the hand's z is the body's x
            assertNear(helper, "turned with the hand", new Vector3f(0.75f, 1.5f, 0f), at(grip));

            object(host, ESMount.BODY, "arm").transform().localPosition(0f, 2f, 0f);
            assertNear(helper, "⭐ the arm moves, the grip goes with it", new Vector3f(0.75f, 2.5f, 0f), at(grip));
            assertTrue(
                    helper, "⭐ the trees go in waves", ESEntityRuntime.of(host).evaluatesInWaves());

            Vec3 level = grip.levelPosition();
            Vector3f expected = hand.levelMatrix(new Matrix4f(), 1f, host.getX(), host.getY(), host.getZ())
                    .transformPosition(new Vector3f(OFFSET));
            assertTrue(
                    helper,
                    "and in the level: " + level,
                    level.distanceTo(host.position().add(expected.x, expected.y, expected.z)) < EPS);
        });
        helper.succeed();
    }

    /** One tree fitted to its host and the other not: the attached object follows the body as drawn, at its scale. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAttachedObjectTakesItsTargetsScale(GameTestHelper helper) {
        withFixture(() -> {
            Prefabs.unregister(BODY);
            Prefabs.register(BODY, () -> {
                ESObject root = body();
                root.setUnitHeight(1.8f);
                return root;
            });
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity.of(host).addESMount(new ESMount(ESMount.BODY, BODY, ESMountFlags.SKIN | ESMountFlags.FIT_HOST));
            IESEntity.of(host).addESMount(new ESMount("weapon", WEAPON, ESMountFlags.ADDITIVE));
            frameThenTick(host);
            PrefabInstance body = ESEntityRuntime.instance(host, ESMount.BODY);
            PrefabInstance weapon = ESEntityRuntime.instance(host, "weapon");
            assertTrue(
                    helper,
                    "the body is drawn smaller than the weapon: " + body.hostScale() + " vs " + weapon.hostScale(),
                    Math.abs(body.hostScale() - weapon.hostScale()) > 0.1f);
            ESObject hand = object(host, ESMount.BODY, "hand");
            ESObject grip = object(host, "weapon", "grip");
            Vector3f handLevel = hand.levelMatrix(new Matrix4f(), 1f, host.getX(), host.getY(), host.getZ())
                    .transformPosition(new Vector3f(OFFSET));
            Vector3f gripLevel = grip.levelMatrix(new Matrix4f(), 1f, host.getX(), host.getY(), host.getZ())
                    .getTranslation(new Vector3f());
            assertNear(helper, "⭐ in the level, at the offset from the hand as drawn", handLevel, gripLevel);
            Vector3f handScale = hand.levelMatrix(new Matrix4f(), 1f).getScale(new Vector3f());
            Vector3f gripScale = grip.levelMatrix(new Matrix4f(), 1f).getScale(new Vector3f());
            assertNear(helper, "⭐ and the hand's scale", handScale, gripScale);
        });
        helper.succeed();
    }

    /**
     * A name the other tree lacks gives its root; a mount the entity lacks, the object's own parent, until the mount
     * comes, when it goes on without being asked; and a body put on again is found again.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMissingTargetFallsBackAndAComingMountIsTakenUp(GameTestHelper helper) {
        withFixture(() -> {
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity es = IESEntity.of(host);
            es.addESMount(new ESMount(ESMount.BODY, BODY, ESMountFlags.SKIN));
            es.addESMount(new ESMount("lost", LOST, ESMountFlags.ADDITIVE));
            frameThenTick(host);
            ESObject lost = object(host, "lost", "grip");
            assertEq(helper, "⭐ no such object", AttachStatus.NO_OBJECT, lost.attachStatus());
            assertNear(helper, "⭐ so on the body's root", new Vector3f(0f, 0.5f, 0.25f), at(lost));

            es.removeESMount(ESMount.BODY);
            es.addESMount(new ESMount("weapon", WEAPON, ESMountFlags.ADDITIVE));
            frameThenTick(host);
            ESObject grip = object(host, "weapon", "grip");
            assertEq(helper, "⭐ no body", AttachStatus.NO_MOUNT, grip.attachStatus());
            assertNear(helper, "⭐ so on its own parent", new Vector3f(OFFSET), at(grip));
            assertTrue(helper, "nothing to wait for", !ESEntityRuntime.of(host).evaluatesInWaves());

            es.addESMount(new ESMount(ESMount.BODY, BODY, ESMountFlags.SKIN));
            frameThenTick(host);
            assertEq(helper, "⭐ the body came: on its hand", AttachStatus.ATTACHED, grip.attachStatus());
            assertNear(helper, "at the offset from it", new Vector3f(0.75f, 1.5f, 0f), at(grip));

            es.removeESMount(ESMount.BODY);
            frameThenTick(host);
            Prefabs.unregister(BODY);
            Prefabs.register(BODY, () -> {
                ESObject root = body();
                root.findByName("arm").transform().localPosition(0f, 3f, 0f);
                return root;
            });
            es.addESMount(new ESMount(ESMount.BODY, BODY, ESMountFlags.SKIN));
            frameThenTick(host);
            assertTrue(helper, "⭐ the new body's hand", grip.attachTarget() == object(host, ESMount.BODY, "hand"));
            assertNear(helper, "where that hand is", new Vector3f(0.75f, 3.5f, 0f), at(grip));
        });
        helper.succeed();
    }

    /** Unreal's rules, one part at a time: kept where it is, moved onto the target, or the offset kept. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void attachingAndDetachingFollowTheRules(GameTestHelper helper) {
        withFixture(() -> {
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity.of(host).addESMount(new ESMount(ESMount.BODY, BODY, ESMountFlags.SKIN));
            IESEntity.of(host).addESMount(new ESMount("loose", LOOSE, ESMountFlags.ADDITIVE));
            frameThenTick(host);
            ESObject hand = object(host, ESMount.BODY, "hand");
            ESObject grip = object(host, "loose", "grip");
            Vector3f before = at(grip);
            AttachmentRule world = AttachmentRule.KEEP_WORLD;
            assertTrue(helper, "⭐ attached", grip.attachTo(ESMount.BODY, "hand", world, world, world));
            assertEq(helper, "on the hand", AttachStatus.ATTACHED, grip.attachStatus());
            assertNear(helper, "⭐ Keep World: where it was", before, at(grip));
            assertNear(
                    helper,
                    "its local is now from the hand",
                    hand.transform().worldToLocal().transformPosition(new Vector3f(before)),
                    new Vector3f(grip.transform().localPosition()));
            assertTrue(helper, "asked again, it already is", grip.attachTo(ESMount.BODY, "hand", world, world, world));

            DetachmentRule keepWorld = DetachmentRule.KEEP_WORLD;
            grip.detach(keepWorld, keepWorld, keepWorld);
            assertEq(helper, "⭐ detached", AttachStatus.NONE, grip.attachStatus());
            assertNear(helper, "⭐ Keep World: still there", before, at(grip));
            assertNear(
                    helper,
                    "its own local again",
                    new Vector3f(0.3f, 0.2f, 0f),
                    grip.transform().localPosition());

            AttachmentRule snap = AttachmentRule.SNAP_TO_TARGET;
            grip.attachTo(ESMount.BODY, "hand", snap, snap, snap);
            assertNear(helper, "⭐ Snap: on the hand", at(hand), at(grip));
            assertNear(helper, "no offset", new Vector3f(), grip.transform().localPosition());

            DetachmentRule keepRelative = DetachmentRule.KEEP_RELATIVE;
            grip.detach(keepRelative, keepRelative, keepRelative);
            assertNear(helper, "⭐ Keep Relative: back under its own parent", new Vector3f(), at(grip));

            grip.transform().localPosition(OFFSET);
            AttachmentRule relative = AttachmentRule.KEEP_RELATIVE;
            grip.attachTo(ESMount.BODY, "hand", relative, relative, relative);
            assertNear(helper, "⭐ Keep Relative: the offset from the hand", at(hand, OFFSET), at(grip));

            assertTrue(
                    helper, "⭐ not to its own mount", !grip.attachTo("loose", "Loose", relative, relative, relative));
            assertEq(helper, "which changed nothing", ESMount.BODY, grip.attachedMount());

            assertTrue(helper, "⭐ a loop is refused", !hand.attachTo("loose", "grip", relative, relative, relative));
            assertEq(helper, "and changed nothing", "", hand.attachedMount());
            assertNear(helper, "the hand where it was", new Vector3f(0.5f, 1.5f, 0f), at(hand));

            // written into a prefab rather than asked for: the one looked up second is kept
            hand.setAttachment("loose", "grip");
            assertEq(helper, "⭐ a loop in the data: the newcomer is refused", AttachStatus.LOOP, hand.attachStatus());
            assertEq(helper, "the grip stays on", AttachStatus.ATTACHED, grip.attachStatus());
            assertNear(helper, "and both can still be placed", at(hand, OFFSET), at(grip));
        });
        helper.succeed();
    }

    /** Saved as one own property, copied with the tree, and put back through the setters; nothing written when unset. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAttachmentIsSavedAndCopied(GameTestHelper helper) {
        ESObject root = weapon("hand");
        ESObject grip = root.findByName("grip");
        CompoundTag saved = grip.ownProperties().getCompound(ESObject.ATTACH_KEY);
        assertEq(helper, "⭐ the mount", ESMount.BODY, saved.getString("mount"));
        assertEq(helper, "⭐ the object", "hand", saved.getString("object"));
        assertTrue(helper, "unset, nothing", !root.ownProperties().contains(ESObject.ATTACH_KEY));

        ESObject copied = root.copy().findByName("grip");
        assertEq(helper, "⭐ copied", ESMount.BODY, copied.attachedMount());
        assertEq(helper, "with its object", "hand", copied.attachedObjectName());

        ESObject fresh = new ESObject("fresh");
        fresh.applyOwnProperties(grip.ownProperties());
        assertEq(helper, "⭐ applied", "hand", fresh.attachedObjectName());
        CompoundTag none = new ESObject("plain").ownProperties();
        fresh.applyOwnProperties(none);
        assertEq(helper, "and taken off by a tag without it", "", fresh.attachedMount());

        fresh.setAttachment("", "hand");
        assertEq(helper, "no mount, no object", "", fresh.attachedObjectName());
        helper.succeed();
    }

    /** Counts its frames. */
    public static final class Counted extends ESComponent {
        static final String TYPE = "es_test_attach_counted";
        int frames;

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public void updateFrame(float deltaSeconds) {
            frames++;
        }
    }

    /**
     * Attaches {@link #target} to the body's hand from its own frame update, then asks the order as a pose source
     * reading another tree does.
     */
    public static final class AttachesMidFrame extends ESComponent {
        static final String TYPE = "es_test_attach_mid_frame";
        ESObject target;
        boolean before;

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public void updateFrame(float deltaSeconds) {
            if (target != null && target.attachedMount().isEmpty()) {
                target.setAttachment(ESMount.BODY, "hand");
                ESEntityRuntime entity = owner().tree().entity();
                before = entity.evaluatesBefore(owner().tree(), target.tree());
            }
        }
    }

    /**
     * Something attaching a tree in the middle of a frame changes the order of the next frame, not of the one under
     * way: the tree that already ran is not run again behind the one it is now attached to.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void attachingInTheMiddleOfAFrameRunsEachTreeOnceInIt(GameTestHelper helper) {
        ESComponents.register(
                ESComponentType.of(Counted.TYPE, Counted::new).frameVisibility(ESComponentType.FrameVisibility.ALWAYS));
        ESComponents.register(ESComponentType.of(AttachesMidFrame.TYPE, AttachesMidFrame::new)
                .frameVisibility(ESComponentType.FrameVisibility.ALWAYS));
        withFixture(() -> {
            Pig host = pig(helper, new BlockPos(2, 2, 2));
            IESEntity es = IESEntity.of(host);
            // first: its tree runs first while nothing is attached
            es.addESMount(new ESMount("loose", LOOSE, ESMountFlags.ADDITIVE));
            es.addESMount(new ESMount(ESMount.BODY, BODY, ESMountFlags.SKIN));
            frameThenTick(host);
            ESEntityRuntime runtime = ESEntityRuntime.of(host);
            Counted counted = ESEntityRuntime.instance(host, "loose").root().addComponent(new Counted());
            AttachesMidFrame attacher =
                    ESEntityRuntime.instance(host, ESMount.BODY).root().addComponent(new AttachesMidFrame());
            attacher.target = object(host, "loose", "grip");
            assertTrue(helper, "nothing attached: one wave", !runtime.evaluatesInWaves());

            frameThenTick(host);
            assertEq(helper, "attached mid-frame", AttachStatus.ATTACHED, attacher.target.attachStatus());
            assertEq(helper, "⭐ the loose tree ran once in that frame", 1, counted.frames);
            assertTrue(helper, "⭐ and in this frame's order, not after the body", !attacher.before);
            assertTrue(helper, "that frame went in one wave", !runtime.ranInWaves());

            frameThenTick(host);
            assertEq(helper, "the next frame, once more", 2, counted.frames);
            assertTrue(helper, "⭐ after the body now", runtime.ranInWaves());
        });
        helper.succeed();
    }
}
