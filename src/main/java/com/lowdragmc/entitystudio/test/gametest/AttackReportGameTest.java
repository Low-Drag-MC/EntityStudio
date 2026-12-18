package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionWorld;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.combat.AttackActions;
import com.lowdragmc.entitystudio.runtime.combat.AttackInfo;
import com.lowdragmc.entitystudio.runtime.combat.AttackReportEvent;
import com.lowdragmc.entitystudio.runtime.combat.AttackReports;
import com.lowdragmc.entitystudio.runtime.combat.AttackWindow;
import com.lowdragmc.entitystudio.runtime.combat.Hit;
import com.lowdragmc.entitystudio.runtime.combat.OpenAttackWindows;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.notify.AttackNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ServerPoseEvaluation;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A hit the steering player's client reports, checked on the server (doc 32 §10) — the server's half, against
 * real bodies in a real level. The reports go in through the component's own call ({@code server_attack_reports}),
 * made on the server, where it runs on the spot: its arguments through the call's codec and the report's own wire form
 * there and back, but not the owner gate a client's call meets on arrival — that gate is
 * {@code RpcGameTest}'s, and the call from a real client is {@code es_snow_sword}'s and {@code es_mp_attack_reports}'.
 *
 * <h2>The fixture</h2>
 *
 * <p>The attacker is a body a player steers — on the server, the case that takes reports: a boat with a mock player at
 * its helm (see {@link #attacker(GameTestHelper, double, double, Consumer)} for why not the player's own body). Its
 * prefab has a {@code Hand} on the rig's spine carrying an attack sphere of {@link #HAND_RADIUS}, and the montage
 * raises the spine straight up, 0.3 → 4.3 blocks over a second; the window is open from 0.2 to 0.6 s. The montage is
 * played under a prediction key, as the server plays one its player's client predicted.
 *
 * <p>The target is a pig two blocks off along x carrying a chest sphere of {@link #HURT_RADIUS} at
 * {@link #CHEST_HEIGHT}: the hand rising on the attacker's own axis passes it 0.8 of a block short. The server's own
 * sweep never reaches it ({@link #withoutAReportTheServersOwnSweepNeverReachesThatChest}) — the shape of the
 * reported fault, where the server's blade swung from a body that had not arrived yet — so a hit on it is a report's.
 *
 * <p>Ticked by hand, within the test's own server tick: the window's time and the montage's are the attacker's
 * ticks. The grace is the level's game time, which only real ticks advance — the tests about it wait for them.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AttackReportGameTest {

    private AttackReportGameTest() {}

    private static final String BATCH = "attack_report";
    private static final String MONTAGE_REF = "slash_reported";
    private static final int KEY = 42;
    private static final float HAND_RADIUS = 0.45f;
    private static final float HURT_RADIUS = 0.75f;
    private static final float CHEST_HEIGHT = 1.4f;

    /** The attacker, its animation, and the window's name as the dispatcher knows it once it opens. */
    private static final class Attacker {
        final Entity body;
        final AnimationBlueprintComponent animation;
        final Montage montage;
        /** The mock player driving it; null for a mob. */
        @Nullable
        ServerPlayer driver;

        int instanceId;
        String source;
        int event = -1;

        Attacker(Entity body, AnimationBlueprintComponent animation, Montage montage) {
            this.body = body;
            this.animation = animation;
            this.montage = montage;
        }
    }

    /** The spine rises from 0.3 to 4.3 blocks over one second. */
    private static Clip rise() {
        Track rise = new Track("spine", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            0f, 0.3f, 0f, 0f, 4.3f, 0f
        });
        return new Clip("rise", 1f, false, new Track[] {rise}, Clip.NO_NOTIFIES, null);
    }

    private static ESObject hurt(String name, float height) {
        ESObject carrier = new ESObject(name);
        ColliderComponent collider = new ColliderComponent();
        collider.shape().kind = EsShape.Kind.SPHERE;
        collider.shape().radius = HURT_RADIUS;
        collider.offset().set(0f, height, 0f);
        carrier.addComponent(collider);
        return carrier;
    }

    /** A pig at {@code at} carrying {@code volumes}, its tree in the world. */
    private static Pig target(GameTestHelper helper, BlockPos at, ESObject... volumes) {
        Pig pig = pig(helper, at);
        var tree = MoverPrefabs.giveBody(pig, () -> {
            ESObject root = new ESObject("body");
            for (ESObject volume : volumes) {
                root.addChild(volume);
            }
            return root;
        });
        assertTrue(helper, "the target's tree built", tree != null);
        ESGameTestHelpers.tick(pig);
        ESGameTestHelpers.tick(pig);
        return pig;
    }

    private static ColliderComponent part(Entity body, String name) {
        for (ColliderComponent collider : ESEntityRuntime.instance(body, MoverPrefabs.MOUNT)
                .root()
                .getComponentsInChildren(ColliderComponent.class, new ArrayList<>())) {
            if (collider.owner() != null && name.equals(collider.owner().name())) {
                return collider;
            }
        }
        throw new IllegalStateException("no volume on an object called " + name);
    }

    /**
     * A body a player steers, at {@code (x, 2, z)} of the structure: a boat carrying the prefab, a mock player at its
     * helm — {@code AbilityNetGameTest}'s arrangement. Not the mock player's own body: mounting a prefab on a player
     * syncs the mount to its client, and a mock connection cannot send that. The boat is mounted before the player
     * exists, so nobody is watching it yet.
     */
    private static Attacker attacker(GameTestHelper helper, double x, double z, Consumer<AttackNotify> configure) {
        return attacker(helper, x, z, configure, true);
    }

    /** @param drives whether the prefab drives the boat, as a {@code CONTROL} mount does, or only rides it as a skin */
    private static Attacker attacker(
            GameTestHelper helper, double x, double z, Consumer<AttackNotify> configure, boolean drives) {
        Boat boat = helper.spawn(EntityType.BOAT, new Vec3(x, 2, z));
        Attacker attacker = attacker(helper, boat, configure, drives);
        ServerPlayer driver = helper.makeMockServerPlayerInLevel();
        assertTrue(helper, "the player took the helm", driver.startRiding(boat, true));
        assertTrue(
                helper,
                "and steers it",
                ESEntityRuntime.controllingPlayer(boat) == driver && !ESEntityRuntime.isLocallyControlled(boat));
        attacker.driver = driver;
        return attacker;
    }

    /** The same prefab on {@code body} — a mob, which nobody steers. */
    private static Attacker attacker(GameTestHelper helper, Entity body, Consumer<AttackNotify> configure) {
        return attacker(helper, body, configure, true);
    }

    private static Attacker attacker(
            GameTestHelper helper, Entity body, Consumer<AttackNotify> configure, boolean drives) {
        AttackNotify notify = new AttackNotify("Slash");
        configure.accept(notify);
        Clip clip = rise();
        Montage montage = ESGameTestHelpers.montageOf(
                "slash_reported_montage", clip, NotifyEvent.state(1, 0.2f, 0.4f, 0, notify));
        var instance = MoverPrefabs.giveBody(body, () -> {
            ESObject root = new ESObject("attacker");
            AnimationBlueprintComponent abp = new AnimationBlueprintComponent();
            root.addComponent(abp);
            ESObject hand = new ESObject("Hand");
            hand.addComponent(ColliderComponent.attackVolume(EsShape.sphere(HAND_RADIUS)));
            root.addChild(hand);
            abp.setSkeletonRef("rig");
            abp.setBones(new ESObject[] {null, hand, null});
            return root;
        });
        assertTrue(helper, "the attacker's tree built", instance != null);
        var animation = instance.root().getComponent(AnimationBlueprintComponent.class);
        PrefabInstance.in(clipLibrary(
                        ref -> clip.name().equals(ref) ? clip : null,
                        ref -> null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null))
                .host(body)
                .controlledBy(() -> drives)
                .adopt(instance.root());
        animation.setServerPoseEvaluation(ServerPoseEvaluation.WHILE_MONTAGE_PLAYING);
        Attacker attacker = new Attacker(body, animation, montage);
        animation.montages().addListener(new MontageListener() {
            @Override
            public void onMontageNotifyBegin(int instanceId, String notifyName, NotifyFire fire) {
                attacker.source = fire.ref().sourceName();
                attacker.event = fire.ref().event().id();
            }
        });
        return attacker;
    }

    /** The player's body for one tick — its trees, as the level ticks them; not the player's own tick. */
    private static void tick(Attacker attacker) {
        ESLevelRuntime.tick(attacker.body);
    }

    private static void ticks(Attacker attacker, int count) {
        for (int i = 0; i < count; i++) {
            tick(attacker);
        }
    }

    /** Plays the slash under the client's key, as the server plays one its player's client predicted. */
    private static void play(GameTestHelper helper, Attacker attacker, int key) {
        attacker.instanceId = attacker.animation.montages().play(attacker.montage, MONTAGE_REF, 1f, 0f, true, key);
        assertTrue(helper, "the montage started", attacker.instanceId > 0);
    }

    /** What the hits on {@code body} by this attacker were, as they arrive. */
    private static AutoCloseable taken(Entity body, Attacker attacker, List<Hit> into) {
        return Body.of(body).onTakeHit(hit -> {
            if (hit.attacker() == attacker.body) {
                into.add(hit);
            }
        });
    }

    /**
     * The client's report of the hand meeting {@code part} at {@code point}, sent up the real call: an outbox of
     * the server's own component, whose way up on the server is the call run on the spot.
     */
    private static void report(
            GameTestHelper helper, Attacker attacker, Entity body, @Nullable ColliderComponent part, Vec3 point) {
        assertTrue(helper, "the window has opened, so its name is known", attacker.event >= 0);
        AttackReports.Outbox outbox =
                attacker.animation.attackReports().outbox(attacker.instanceId, attacker.source, attacker.event);
        assertTrue(helper, "a play its client predicted can be reported", outbox != null);
        HitResult met = new HitResult(
                body,
                part,
                null,
                null,
                part == null ? CollisionChannels.BODY_ID : part.objectType(),
                point,
                point,
                new Vector3f(-1, 0, 0),
                0.5f,
                0.0,
                point,
                point,
                false,
                false,
                null);
        AttackInfo info =
                new AttackInfo(attacker.body, null, "Slash", 1, attacker.instanceId, new AttackActions(), false);
        outbox.hit(new Hit(met, info, null, "", 0.5f, true), 0);
        outbox.flush();
    }

    /** Where the chest of a target {@code dx} blocks along x is struck, on its side facing the attacker. */
    private static Vec3 chestFacing(Pig pig) {
        Vec3 centre = part(pig, "Chest").worldPositionAbsolute();
        return centre.subtract(HURT_RADIUS, 0, 0);
    }

    private static void done(GameTestHelper helper, Attacker attacker, AutoCloseable... closing) {
        for (AutoCloseable each : closing) {
            try {
                each.close();
            } catch (Exception ignored) {
                // a listener's close does not throw
            }
        }
        gone(helper, attacker);
        helper.succeed();
    }

    private static void gone(GameTestHelper helper, Attacker attacker) {
        if (attacker.driver != null) {
            attacker.driver.stopRiding();
            helper.getLevel().getServer().getPlayerList().remove(attacker.driver);
        }
        attacker.body.discard();
    }

    private static boolean skip(GameTestHelper helper) {
        if (!CollisionWorld.isAvailable()) {
            helper.fail("no collision world: MineBox3D did not load");
            return true;
        }
        CollisionChannels.bootstrap();
        ESGameTestHelpers.buildFloor(helper);
        return false;
    }

    // ---- the tests ----

    /** The control: the same swing at the same chest, with no report, hits nothing — so a hit there is a report's. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void withoutAReportTheServersOwnSweepNeverReachesThatChest(GameTestHelper helper) {
        if (skip(helper)) {
            return;
        }
        Pig pig = target(helper, new BlockPos(6, 2, 4), hurt("Chest", CHEST_HEIGHT));
        Attacker attacker = attacker(helper, 4.5, 4.5, notify -> {});
        List<Hit> hits = new ArrayList<>();
        AutoCloseable told = taken(pig, attacker, hits);
        play(helper, attacker, KEY);
        ticks(attacker, 20);
        assertEq(helper, "the server's own sweep: no hit", 0, hits.size());
        done(helper, attacker, told);
    }

    /**
     * A reported hit lands where the server's own sweep misses — on the server, as the authority, marked
     * reported, at the point the client saw, on the part this side has there.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aReportedHitLandsWhereTheServersOwnSweepMisses(GameTestHelper helper) {
        if (skip(helper)) {
            return;
        }
        Pig pig = target(helper, new BlockPos(6, 2, 4), hurt("Chest", CHEST_HEIGHT));
        Attacker attacker = attacker(helper, 4.5, 4.5, notify -> {});
        List<Hit> hits = new ArrayList<>();
        AutoCloseable told = taken(pig, attacker, hits);
        play(helper, attacker, KEY);
        ticks(attacker, 6); // 0.3 s: the window opened at 0.2
        Vec3 seen = chestFacing(pig);
        report(helper, attacker, pig, part(pig, "Chest"), seen);
        ticks(attacker, 14);

        assertEq(helper, "one hit, the report's", 1, hits.size());
        Hit hit = hits.get(0);
        assertTrue(helper, "reported", hit.reported());
        assertTrue(helper, "landed on the server, where damage is dealt from", hit.authority());
        assertEq(helper, "on the chest", "Chest", hit.targetPartName());
        assertEq(helper, "which is this side's collider", part(pig, "Chest"), hit.targetPart());
        assertTrue(
                helper,
                "at the point the client saw: " + hit.point(),
                hit.point().distanceTo(seen) < 1e-6);
        assertEq(
                helper,
                "swung by the hand",
                "Hand",
                hit.source() == null ? "?" : hit.source().owner().name());
        assertEq(helper, "named after the window", "Slash", hit.window());
        done(helper, attacker, told);
    }

    /**
     * The same report from a body set never to pose on the server — a player's own, by default — lands too: the window
     * holds the body posing while it is open, so the server measures the reach of a blade it can place. Before, the
     * server had no pose, measured a reach of nothing, and refused every hit the player's client reported (doc 93 §1).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aReportFromABodySetNeverToPoseLandsToo(GameTestHelper helper) {
        if (skip(helper)) {
            return;
        }
        Pig pig = target(helper, new BlockPos(6, 2, 4), hurt("Chest", CHEST_HEIGHT));
        Attacker attacker = attacker(helper, 4.5, 4.5, notify -> {});
        attacker.animation.setServerPoseEvaluation(ServerPoseEvaluation.NEVER);
        List<Hit> hits = new ArrayList<>();
        AutoCloseable told = taken(pig, attacker, hits);
        play(helper, attacker, KEY);
        ticks(attacker, 6);
        Vec3 seen = chestFacing(pig);
        report(helper, attacker, pig, part(pig, "Chest"), seen);
        ticks(attacker, 14);

        assertEq(helper, "⭐ one hit, the report's", 1, hits.size());
        assertTrue(helper, "reported", hits.get(0).reported());
        assertTrue(helper, "landed on the server", hits.get(0).authority());
        assertEq(
                helper,
                "the setting untouched",
                ServerPoseEvaluation.NEVER,
                attacker.animation.getServerPoseEvaluation());
        done(helper, attacker, told);
    }

    /** A report of a body that is not where it says — three blocks off the chest — finds nothing there. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aReportOfABodyThatIsNotThereIsRefused(GameTestHelper helper) {
        if (skip(helper)) {
            return;
        }
        Pig pig = target(helper, new BlockPos(6, 2, 4), hurt("Chest", CHEST_HEIGHT));
        Attacker attacker = attacker(helper, 4.5, 4.5, notify -> {});
        List<Hit> hits = new ArrayList<>();
        AutoCloseable told = taken(pig, attacker, hits);
        play(helper, attacker, KEY);
        ticks(attacker, 6);
        report(helper, attacker, pig, part(pig, "Chest"), chestFacing(pig).add(-0.5, 0, 3));
        ticks(attacker, 14);
        assertEq(helper, "nothing there, no hit", 0, hits.size());
        done(helper, attacker, told);
    }

    /**
     * A report of a body far beyond anything the window's volumes reach — nine blocks off, its chest really struck at
     * the point reported — is held for the reach to grow and the body to catch up, and never lands.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aReportBeyondTheBladesReachNeverLands(GameTestHelper helper) {
        if (skip(helper)) {
            return;
        }
        Pig far = target(helper, new BlockPos(4, 2, 0), hurt("Chest", CHEST_HEIGHT));
        Attacker attacker = attacker(helper, 4.5, 9.5, notify -> {});
        List<Hit> hits = new ArrayList<>();
        AutoCloseable told = taken(far, attacker, hits);
        play(helper, attacker, KEY);
        ticks(attacker, 6);
        Vec3 onIt = part(far, "Chest").worldPositionAbsolute().add(0, 0, HURT_RADIUS);
        report(helper, attacker, far, part(far, "Chest"), onIt);
        ticks(attacker, 30);
        assertEq(helper, "out of reach the whole time: no hit", 0, hits.size());
        done(helper, attacker, told);
    }

    /**
     * A report further out than the blade has reached yet is held, and lands once it has — the chest's near
     * side 3.5 blocks from the attacker's feet: at 0.3 s the hand has risen to 1.5 (reach 1.95, with the tolerance
     * 2.95), and by 0.55 s to 2.5 (3.95). Asked again every tick, it lands then — the retry, and the reach measured on
     * every tick of the window rather than only when it opened.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aReportOutOfReachIsHeldAndLandsWhenTheBladeReaches(GameTestHelper helper) {
        if (skip(helper)) {
            return;
        }
        Pig pig = target(helper, new BlockPos(8, 2, 4), hurt("Chest", CHEST_HEIGHT));
        Attacker attacker = attacker(helper, 4.5, 4.5, notify -> {});
        List<Hit> hits = new ArrayList<>();
        AutoCloseable told = taken(pig, attacker, hits);
        play(helper, attacker, KEY);
        ticks(attacker, 6);
        report(helper, attacker, pig, part(pig, "Chest"), chestFacing(pig));
        tick(attacker);
        assertEq(helper, "out of reach at 0.35 s: held, not landed", 0, hits.size());
        ticks(attacker, 6);
        assertEq(helper, "landed once the hand had risen far enough", 1, hits.size());
        assertTrue(helper, "reported", hits.get(0).reported());
        done(helper, attacker, told);
    }

    /**
     * A play a server-initiated run made, which its client mirrors under the server's key negated
     * ({@code AbilityActivation.montagePredictionKey}), takes reports — Unreal's ServerInitiated, whose client sends
     * target data under the key the server sent it ({@code AbilitySystemComponent_Abilities.cpp}).
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aMirroredServerInitiatedPlayTakesReports(GameTestHelper helper) {
        if (skip(helper)) {
            return;
        }
        Pig pig = target(helper, new BlockPos(6, 2, 4), hurt("Chest", CHEST_HEIGHT));
        Attacker attacker = attacker(helper, 4.5, 4.5, notify -> {});
        List<Hit> hits = new ArrayList<>();
        AutoCloseable told = taken(pig, attacker, hits);
        play(helper, attacker, -KEY);
        ticks(attacker, 6);
        assertEq(helper, "its window takes reports", Boolean.TRUE, takes(attacker));
        report(helper, attacker, pig, part(pig, "Chest"), chestFacing(pig));
        ticks(attacker, 2);
        assertEq(helper, "and the report lands", 1, hits.size());
        done(helper, attacker, told);
    }

    /**
     * A prefab that rides the body without driving it — a skin, as the built-in player is — takes its player's reports
     * as one that drives it does: its owner may call it, and the player steering the body is who the reports are from.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSkinsWindowTakesReportsToo(GameTestHelper helper) {
        if (skip(helper)) {
            return;
        }
        Pig pig = target(helper, new BlockPos(6, 2, 4), hurt("Chest", CHEST_HEIGHT));
        Attacker attacker = attacker(helper, 4.5, 4.5, notify -> {}, false);
        assertTrue(
                helper,
                "the prefab does not drive the boat",
                !attacker.animation.owner().tree().controlsHost());
        List<Hit> hits = new ArrayList<>();
        AutoCloseable told = taken(pig, attacker, hits);
        play(helper, attacker, KEY);
        ticks(attacker, 6);
        assertEq(helper, "⭐ its window takes reports", Boolean.TRUE, takes(attacker));
        report(helper, attacker, pig, part(pig, "Chest"), chestFacing(pig));
        ticks(attacker, 2);
        assertEq(helper, "and the report lands", 1, hits.size());
        assertTrue(helper, "as a report", hits.get(0).reported());
        done(helper, attacker, told);
    }

    /** A report that beats its window here is held, and lands the tick the window opens. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aReportBeforeItsWindowOpensLandsWhenItOpens(GameTestHelper helper) {
        if (skip(helper)) {
            return;
        }
        Pig pig = target(helper, new BlockPos(6, 2, 4), hurt("Chest", CHEST_HEIGHT));
        Attacker attacker = attacker(helper, 4.5, 4.5, notify -> {});
        List<Hit> hits = new ArrayList<>();
        AutoCloseable told = taken(pig, attacker, hits);
        play(helper, attacker, KEY);
        ticks(attacker, 2); // 0.1 s: the window opens at 0.2
        // the client opened it first: its name is the dispatcher's, the same on both sides
        attacker.source = attacker.montage.name();
        attacker.event = 1;
        report(helper, attacker, pig, part(pig, "Chest"), chestFacing(pig));
        assertEq(helper, "held: not yet", 0, hits.size());
        ticks(attacker, 3);
        assertEq(helper, "landed when the window opened", 1, hits.size());
        assertTrue(helper, "reported", hits.get(0).reported());
        done(helper, attacker, told);
    }

    /**
     * A report after its window closed here lands within the grace — the ordinary case, the server's copy of
     * the animation running ahead of the body.
     */
    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aReportAfterItsWindowClosedLandsWithinTheGrace(GameTestHelper helper) {
        if (skip(helper)) {
            return;
        }
        Pig pig = target(helper, new BlockPos(6, 2, 4), hurt("Chest", CHEST_HEIGHT));
        Attacker attacker = attacker(helper, 4.5, 4.5, notify -> {});
        List<Hit> hits = new ArrayList<>();
        AutoCloseable told = taken(pig, attacker, hits);
        play(helper, attacker, KEY);
        ticks(attacker, 14); // 0.7 s: the window closed at 0.6
        helper.runAfterDelay(AttackReports.GRACE_TICKS - 5, () -> {
            report(helper, attacker, pig, part(pig, "Chest"), chestFacing(pig));
            assertEq(helper, "fifteen ticks after its window closed, it lands", 1, hits.size());
            done(helper, attacker, told);
        });
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 100)
    @PrefixGameTestTemplate(false)
    public static void aReportPastTheGraceDoesNotLand(GameTestHelper helper) {
        if (skip(helper)) {
            return;
        }
        Pig pig = target(helper, new BlockPos(6, 2, 4), hurt("Chest", CHEST_HEIGHT));
        Attacker attacker = attacker(helper, 4.5, 4.5, notify -> {});
        List<Hit> hits = new ArrayList<>();
        AutoCloseable told = taken(pig, attacker, hits);
        play(helper, attacker, KEY);
        ticks(attacker, 14);
        helper.runAfterDelay(AttackReports.GRACE_TICKS + 2, () -> {
            report(helper, attacker, pig, part(pig, "Chest"), chestFacing(pig));
            tick(attacker);
            assertEq(helper, "past the grace, nothing takes it", 0, hits.size());
            done(helper, attacker, told);
        });
    }

    /** One ledger: the body the server's own sweep struck is not struck again by the report of the same blow. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aReportOfABodyTheServerStruckAlreadyIsNotASecondHit(GameTestHelper helper) {
        if (skip(helper)) {
            return;
        }
        Pig near = target(helper, new BlockPos(5, 2, 4), hurt("Chest", CHEST_HEIGHT));
        Attacker attacker = attacker(helper, 4.5, 4.5, notify -> {});
        List<Hit> hits = new ArrayList<>();
        AutoCloseable told = taken(near, attacker, hits);
        play(helper, attacker, KEY);
        ticks(attacker, 8);
        assertEq(helper, "the server's sweep struck the chest a block off", 1, hits.size());
        report(helper, attacker, near, part(near, "Chest"), chestFacing(near));
        ticks(attacker, 12);
        assertEq(helper, "and its report is not a second hit", 1, hits.size());
        assertTrue(helper, "the one there is the sweep's", !hits.get(0).reported());
        done(helper, attacker, told);
    }

    /**
     * The report names the part it met, and lands on it — not on whichever part this side happens to find there
     * first. Both parts, from one point between them, a re-hit interval apart: whichever order the query answers in,
     * one of the two would land on the other part if the name were not what decides.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aReportLandsOnThePartItNames(GameTestHelper helper) {
        if (skip(helper)) {
            return;
        }
        Pig pig = target(helper, new BlockPos(6, 2, 4), hurt("Chest", CHEST_HEIGHT), hurt("Head", CHEST_HEIGHT + 1f));
        Attacker attacker = attacker(helper, 4.5, 4.5, notify -> notify.rules().reHitSeconds(0.1f));
        List<Hit> hits = new ArrayList<>();
        AutoCloseable told = taken(pig, attacker, hits);
        play(helper, attacker, KEY);
        ticks(attacker, 6);
        // between the two, within a block of both
        Vec3 between = chestFacing(pig).add(0, 0.5, 0);
        report(helper, attacker, pig, part(pig, "Head"), between);
        ticks(attacker, 3);
        report(helper, attacker, pig, part(pig, "Chest"), between);
        ticks(attacker, 3);
        assertEq(helper, "two hits", 2, hits.size());
        assertEq(helper, "the first on the part it named", "Head", hits.get(0).targetPartName());
        assertEq(
                helper,
                "and the second on the part it named",
                "Chest",
                hits.get(1).targetPartName());
        done(helper, attacker, told);
    }

    /** The window's own rule of who it leaves out holds for a report: an ally is not struck. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aReportOfAnAllyIsRefused(GameTestHelper helper) {
        if (skip(helper)) {
            return;
        }
        Pig pig = target(helper, new BlockPos(6, 2, 4), hurt("Chest", CHEST_HEIGHT));
        Attacker attacker = attacker(helper, 4.5, 4.5, notify -> {});
        var scoreboard = helper.getLevel().getScoreboard();
        String name = "esreport" + Integer.toHexString(System.identityHashCode(pig));
        var team = scoreboard.addPlayerTeam(name);
        scoreboard.addPlayerToTeam(attacker.body.getScoreboardName(), team);
        scoreboard.addPlayerToTeam(pig.getStringUUID(), team);
        List<Hit> hits = new ArrayList<>();
        AutoCloseable told = taken(pig, attacker, hits);
        try {
            play(helper, attacker, KEY);
            ticks(attacker, 6);
            report(helper, attacker, pig, part(pig, "Chest"), chestFacing(pig));
            ticks(attacker, 14);
            assertEq(helper, "an ally: no hit", 0, hits.size());
        } finally {
            scoreboard.removePlayerTeam(team);
        }
        done(helper, attacker, told);
    }

    /** A wall between the attacker's eyes and what the report says it struck refuses it, as it stops a sweep. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aReportThroughAWallIsRefused(GameTestHelper helper) {
        if (skip(helper)) {
            return;
        }
        Pig pig = target(helper, new BlockPos(6, 2, 4), hurt("Chest", CHEST_HEIGHT));
        for (int y = 2; y <= 5; y++) {
            for (int z = 3; z <= 5; z++) {
                helper.setBlock(new BlockPos(5, y, z), Blocks.STONE);
            }
        }
        Attacker attacker = attacker(helper, 4.5, 4.5, notify -> {});
        List<Hit> hits = new ArrayList<>();
        AutoCloseable told = taken(pig, attacker, hits);
        play(helper, attacker, KEY);
        ticks(attacker, 6);
        report(helper, attacker, pig, part(pig, "Chest"), chestFacing(pig));
        ticks(attacker, 14);
        assertEq(helper, "behind a wall: no hit", 0, hits.size());
        done(helper, attacker, told);
    }

    /** Unreal's {@code OnReplicatedTargetDataReceived}: a listener that cancels the report refuses it. */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void aCancelledReportEventRefusesTheReport(GameTestHelper helper) {
        if (skip(helper)) {
            return;
        }
        Pig pig = target(helper, new BlockPos(6, 2, 4), hurt("Chest", CHEST_HEIGHT));
        Attacker attacker = attacker(helper, 4.5, 4.5, notify -> {});
        List<Hit> heard = new ArrayList<>();
        Consumer<AttackReportEvent> veto = event -> {
            if (event.hit().attacker() == attacker.body) {
                heard.add(event.hit());
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(veto);
        List<Hit> hits = new ArrayList<>();
        AutoCloseable told = taken(pig, attacker, hits);
        try {
            play(helper, attacker, KEY);
            ticks(attacker, 6);
            report(helper, attacker, pig, part(pig, "Chest"), chestFacing(pig));
            ticks(attacker, 14);
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
        }
        assertEq(helper, "the listener was asked once", 1, heard.size());
        assertTrue(
                helper,
                "about the hit the report would land",
                heard.get(0).reported() && heard.get(0).target() == pig);
        assertEq(helper, "and refused it: no hit", 0, hits.size());
        done(helper, attacker, told);
    }

    /**
     * Which windows take reports at all: a play the steering player's client predicted does; one the server made on
     * its own (no key) does not, nor one whose window says the server produces its hits, nor — whatever its key — one
     * on a body nobody steers, whose AI is on the server.
     */
    @GameTest(template = "empty", batch = BATCH)
    @PrefixGameTestTemplate(false)
    public static void onlyAPlayTheSteeringClientPredictedTakesReports(GameTestHelper helper) {
        if (skip(helper)) {
            return;
        }
        Attacker predicted = attacker(helper, 2.5, 2.5, notify -> {});
        Attacker serversOwn = attacker(helper, 6.5, 2.5, notify -> {});
        Attacker onServer = attacker(helper, 2.5, 6.5, notify -> notify.rules().produceHitsOnServer(true));
        Attacker mob = attacker(helper, pig(helper, new BlockPos(6, 2, 6)), notify -> {});
        play(helper, predicted, KEY);
        play(helper, serversOwn, 0);
        play(helper, onServer, KEY);
        play(helper, mob, KEY);
        for (Attacker each : List.of(predicted, serversOwn, onServer, mob)) {
            ticks(each, 6);
        }
        assertEq(helper, "a predicted play's window takes reports", Boolean.TRUE, takes(predicted));
        assertEq(helper, "a play the server made on its own does not", Boolean.FALSE, takes(serversOwn));
        assertEq(helper, "nor one whose window produces its hits on the server", Boolean.FALSE, takes(onServer));
        assertEq(helper, "nor one on a mob", Boolean.FALSE, takes(mob));
        assertTrue(
                helper,
                "and the server's own play cannot even be reported up",
                serversOwn.animation.attackReports().outbox(serversOwn.instanceId, "x", 1) == null);
        gone(helper, serversOwn);
        gone(helper, onServer);
        gone(helper, mob);
        done(helper, predicted);
    }

    /** Whether the attacker's open window takes reports — null when it has none open. */
    @Nullable
    private static Boolean takes(Attacker attacker) {
        for (AttackWindow window : OpenAttackWindows.view()) {
            if (window.info().attacker() == attacker.body) {
                return window.takesReports();
            }
        }
        return null;
    }
}
