package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram.OP_LOAD_CONST;
import static com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram.OP_LOAD_CTX;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.PlayerPrefabGameTest.base;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram;
import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.core.movement.graph.MoveGraphContext;
import com.lowdragmc.entitystudio.core.movement.graph.MoveGraphResult;
import com.lowdragmc.entitystudio.core.movement.layered.FinishVelocity;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.turn.ExactDampedTurnGenerator;
import com.lowdragmc.entitystudio.core.movement.turn.GraphTurnGenerator;
import com.lowdragmc.entitystudio.core.movement.turn.LeashedTurnGenerator;
import com.lowdragmc.entitystudio.core.movement.turn.TurnMode;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyEnvironment;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import com.lowdragmc.entitystudio.core.notify.NotifyRef;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.runtime.combat.EsDamage;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESLevelRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.ESStatePayload;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.movement.BodyFacing;
import com.lowdragmc.entitystudio.runtime.notify.SteeredBy;
import com.lowdragmc.entitystudio.runtime.notify.TurnWindowNotify;
import com.lowdragmc.entitystudio.runtime.player.PlayerFacing;
import com.lowdragmc.entitystudio.runtime.player.PlayerFacingComponent;
import com.lowdragmc.entitystudio.runtime.player.PlayerFacingComponent.Mode;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.player.VanillaPlayerAnimUpdate;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.payload.SyncAttachmentsPayload;
import net.neoforged.neoforge.network.registration.ChannelAttributes;

/**
 * Which way the body of a player vanilla moves faces (doc 89): the built-in player's facing settings, the turn they
 * give a tick, the server's copy holding the body where its client says and facing it so in play, the way back to the
 * view, a Turn Window on such a player, and the animation update reading the settings.
 *
 * <p>Nothing ticks a mock player, so each tick's end is played here: {@link PlayerFacing#endOfTick} and
 * {@link BodyFacing#afterTick}, where {@code LivingEntityMixin} calls them. The copy that turns the body is the
 * player's own client, which a mock player has not got: the turn of a tick is asked of {@link PlayerFacing#turn}
 * directly, as that client's {@code BodyFacing} asks it, and the rest of it — the keys, the angle sent on, knockback
 * and teleports leaving the body be — is the uitest's ({@code es_player_facing}) and the multiplayer one's.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PlayerFacingGameTest {

    private static final String MOUNT = "pfgt_body";
    private static final String MOUNT_AGAIN = "pfgt_body_again";
    private static final String TURN_RATE_GRAPH = "es:test/pfgt_turn_rate";
    /** A tick of the default rate: 500 degrees a second. */
    private static final float TICK_TURN = 25f;

    private PlayerFacingGameTest() {}

    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void theBuiltInPlayerFacesVanillasWayUntilToldOtherwise(GameTestHelper helper) {
        ServerPlayer player = wearing(helper);
        try {
            PlayerFacingComponent facing = PlayerFacing.of(player);
            assertTrue(helper, "the built-in player carries its facing settings", facing != null);
            assertTrue(helper, "a kind of component one can add", ESComponents.of(PlayerFacingComponent.TYPE) != null);
            assertEq(helper, "vanilla's way by default", Mode.VANILLA, facing.mode());
            assertEq(helper, "leash", 50f, facing.leash(), 0f);
            assertEq(helper, "behind a shield", 15f, facing.blockingLeash(), 0f);
            assertEq(helper, "back on", 115f, facing.backOn(), 0f);
            assertEq(helper, "back off", 65f, facing.backOff(), 0f);
            assertTrue(helper, "steps", facing.steps());
            assertEq(helper, "step start", 55f, facing.stepStart(), 0f);
            assertEq(helper, "step start using", 20f, facing.stepStartUsing(), 0f);
            assertEq(helper, "step limit", 75f, facing.stepLimit(), 0f);
            assertEq(helper, "head", 75f, facing.headYawLimit(), 0f);
            assertEq(helper, "rate", 500f, facing.turningRate(), 0f);
            assertTrue(helper, "no turn generator", facing.turnGenerator() == null);
            assertTrue(helper, "finish turns", facing.maintainLastInputOrientation());
            assertTrue(helper, "not in first person", !facing.orientToMovementFirstPerson());

            look(player, 90f);
            player.yBodyRot = 60f;
            endOfTick(player);
            assertTrue(helper, "⭐ vanilla's way leaves the body's angle to vanilla", !PlayerFacing.turnsBody(player));
            assertTrue(helper, "⭐ nothing kept for it", IESEntity.of(player).esBodyFacing() == null);
            assertEq(helper, "⭐ untouched", 60f, player.yBodyRot, 1e-4f);
            assertEq(helper, "⭐ in play it faces the view", 90f, BodyFacing.actorYaw(player), 1e-4f);
            assertTrue(helper, "and it follows the view", BodyFacing.followsView(player));
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    /**
     * Every setting goes to every client: the player's own turns the body by them, and every one draws Vanilla Style by
     * them. And all of them are kept with the prefab, the turn generator too.
     */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void everySettingIsSentAndKept(GameTestHelper helper) {
        PlayerFacingComponent from = new PlayerFacingComponent();
        from.setMode(Mode.MOVEMENT);
        from.setOrientToMovementFirstPerson(true);
        from.setMaintainLastInputOrientation(false);
        ExactDampedTurnGenerator damped = new ExactDampedTurnGenerator();
        damped.halfLifeSeconds = 0.4f;
        from.setTurnGenerator(damped);
        from.setTurningRate(-1f);
        from.setLeash(30f);
        from.setBlockingLeash(5f);
        from.setBackOn(100f);
        from.setBackOff(80f);
        from.setSteps(false);
        from.setStepStart(40f);
        from.setStepStartUsing(10f);
        from.setStepLimit(90f);
        from.setHeadYawLimit(60f);

        PlayerFacingComponent sent = new PlayerFacingComponent();
        ESStateBytes bytes = new ESStateBytes();
        from.stateSchema().write(from, from.stateSchema().netMask(), bytes);
        sent.stateSchema().read(sent, sent.stateSchema().netMask(), ESStateBytes.reading(bytes.toByteArray()));
        same(helper, "⭐ sent", from, sent);

        PlayerFacingComponent kept = new PlayerFacingComponent();
        kept.deserialize(from.serialize());
        same(helper, "⭐ kept", from, kept);

        from.setLeash(400f);
        assertEq(helper, "an angle is kept to half a turn", 180f, from.leash(), 0f);
        from.setLeash(-5f);
        assertEq(helper, "and to no less than none", 0f, from.leash(), 0f);
        from.setMode(null);
        assertEq(helper, "no mode is vanilla's", Mode.VANILLA, from.mode());
        helper.succeed();
    }

    /** A number that is not one (a script's 0 / 0, a broken save) leaves a setting as it was rather than zeroing it. */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aSettingThatIsNotANumberIsIgnored(GameTestHelper helper) {
        record Dial(
                String name,
                Function<PlayerFacingComponent, Float> get,
                BiConsumer<PlayerFacingComponent, Float> set) {}
        List<Dial> dials = List.of(
                new Dial("leash", PlayerFacingComponent::leash, PlayerFacingComponent::setLeash),
                new Dial(
                        "blocking leash",
                        PlayerFacingComponent::blockingLeash,
                        PlayerFacingComponent::setBlockingLeash),
                new Dial("back on", PlayerFacingComponent::backOn, PlayerFacingComponent::setBackOn),
                new Dial("back off", PlayerFacingComponent::backOff, PlayerFacingComponent::setBackOff),
                new Dial("step start", PlayerFacingComponent::stepStart, PlayerFacingComponent::setStepStart),
                new Dial(
                        "step start using",
                        PlayerFacingComponent::stepStartUsing,
                        PlayerFacingComponent::setStepStartUsing),
                new Dial("step limit", PlayerFacingComponent::stepLimit, PlayerFacingComponent::setStepLimit),
                new Dial("head", PlayerFacingComponent::headYawLimit, PlayerFacingComponent::setHeadYawLimit),
                new Dial("rate", PlayerFacingComponent::turningRate, PlayerFacingComponent::setTurningRate));
        PlayerFacingComponent facing = new PlayerFacingComponent();
        for (Dial dial : dials) {
            dial.set().accept(facing, 30f);
            for (float bad : new float[] {Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
                dial.set().accept(facing, bad);
                assertEq(
                        helper,
                        "⭐ " + dial.name() + " given " + bad + " stays",
                        30f,
                        dial.get().apply(facing),
                        0f);
            }
        }
        helper.succeed();
    }

    /**
     * A tick of the turn, as the player's own client asks it: toward where the keys push the body, and where they last
     * did once let go unless told not to; toward the view; at the rate, at once, or by the turn generator picked. The
     * body's position is not read at all, so nothing but the keys and the view turns it.
     */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aTickTurnsTowardTheKeysOrTheView(GameTestHelper helper) {
        ServerPlayer player = wearing(helper);
        try {
            PlayerFacingComponent facing = PlayerFacing.of(player);
            look(player, 0f);
            PlayerFacing.keys(player, 90f);
            assertEq(helper, "vanilla's way: the settings turn nothing", 0f, PlayerFacing.turn(player, 0f), 0f);

            facing.setMode(Mode.MOVEMENT);
            float yaw = PlayerFacing.turn(player, 0f);
            assertEq(
                    helper, "⭐ the keys push it west: a tick of 500 degrees a second toward it", TICK_TURN, yaw, 1e-3f);
            for (int i = 0; i < 3; i++) {
                yaw = PlayerFacing.turn(player, yaw);
            }
            assertEq(helper, "⭐ facing west", 90f, yaw, 1e-3f);

            look(player, 180f);
            assertEq(helper, "⭐ the camera turned round, the body stays", 90f, PlayerFacing.turn(player, yaw), 1e-3f);

            PlayerFacing.keys(player, 0f);
            yaw = PlayerFacing.turn(player, 90f);
            assertEq(helper, "⭐ toward the camera it turns round to walk", 90f - TICK_TURN, yaw, 1e-3f);
            PlayerFacing.keys(player, Float.NaN);
            assertEq(
                    helper,
                    "⭐ let go mid-turn, it finishes the turn",
                    90f - 2f * TICK_TURN,
                    PlayerFacing.turn(player, yaw),
                    1e-3f);
            facing.setMaintainLastInputOrientation(false);
            assertEq(helper, "⭐ unless told not to", yaw, PlayerFacing.turn(player, yaw), 1e-3f);

            facing.setMode(Mode.CAMERA);
            look(player, 60f);
            assertEq(
                    helper,
                    "⭐ facing the view: toward it, standing too",
                    TICK_TURN,
                    PlayerFacing.turn(player, 0f),
                    1e-3f);
            facing.setTurningRate(-1f);
            assertEq(helper, "⭐ a negative rate is at once", 60f, PlayerFacing.turn(player, 0f), 1e-3f);
            facing.setTurningRate(500f);
            facing.setTurnGenerator(new ExactDampedTurnGenerator());
            look(player, 120f);
            // 0.15 s half life: a twentieth of a second covers 1 - 2^(-1/3) of what is left
            float damped = 60f + 60f * (1f - (float) Math.pow(2.0, -1.0 / 3.0));
            assertEq(
                    helper,
                    "⭐ the turn generator picked turns it, not the rate",
                    damped,
                    PlayerFacing.turn(player, 60f),
                    0.05f);
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    /**
     * The other turn generators a walking mode picks from: one leashed to the look is told where the player looks, and
     * one drawn finds its graph in the body's own library and reads the settings' Turn Rate.
     */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aLeashedOrADrawnTurnGeneratorTurnsItToo(GameTestHelper helper) {
        // the side's library while the body is built is the one its tree keeps; put back at once, in this same call
        ESAssets installed = ESAssets.server();
        ESAssets.installServer(ESAssets.builder()
                .server()
                .put(ESAssetKinds.COMPILED_MOVE_GRAPH, TURN_RATE_GRAPH, answersItsTurnRate())
                .source(ESGameTestHelpers.asSource(installed))
                .build());
        ServerPlayer player;
        try {
            player = wearing(helper);
        } finally {
            ESAssets.installServer(installed);
        }
        try {
            PlayerFacingComponent facing = PlayerFacing.of(player);
            facing.setMode(Mode.MOVEMENT);
            facing.setTurnGenerator(new LeashedTurnGenerator());
            look(player, 0f);
            PlayerFacing.keys(player, 90f);
            float yaw = PlayerFacing.turn(player, 0f);
            assertEq(helper, "leashed: a tick at its own rate toward the keys", TICK_TURN, yaw, 1e-3f);
            for (int i = 0; i < 4; i++) {
                yaw = PlayerFacing.turn(player, yaw);
            }
            assertEq(helper, "⭐ the keys push it west, the leash keeps it 50 from the view", 50f, yaw, 1e-3f);
            look(player, 180f);
            assertEq(
                    helper,
                    "⭐ the view going on drags it along",
                    130f,
                    Mth.wrapDegrees(PlayerFacing.turn(player, yaw)),
                    1e-3f);

            GraphTurnGenerator drawn = new GraphTurnGenerator();
            drawn.graphRef = TURN_RATE_GRAPH;
            facing.setTurnGenerator(drawn);
            look(player, 0f);
            assertEq(
                    helper,
                    "⭐ a drawn one turns it by its answer, the Turn Rate it reads",
                    TICK_TURN,
                    PlayerFacing.turn(player, 0f),
                    1e-3f);
            facing.setTurningRate(200f);
            assertEq(helper, "⭐ which is the settings' own", 10f, PlayerFacing.turn(player, 0f), 1e-3f);
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    /**
     * The settings are looked up every tick and the answer kept: switched off they are not found, switched on again
     * they are at once, and a body worn afresh is asked of its own.
     */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void theSettingsFoundFollowTheirSwitchAndTheBody(GameTestHelper helper) {
        ServerPlayer player = wearing(helper);
        IESEntity body = IESEntity.of(player);
        try {
            PlayerFacingComponent facing = PlayerFacing.of(player);
            assertTrue(helper, "found and kept", facing != null && PlayerFacing.of(player) == facing);
            facing.setMode(Mode.MOVEMENT);
            assertTrue(helper, "turning the body", PlayerFacing.turnsBody(player));

            facing.setEnabled(false);
            assertTrue(helper, "⭐ switched off, not found", PlayerFacing.of(player) == null);
            assertTrue(helper, "so vanilla's way again", !PlayerFacing.turnsBody(player));
            facing.setEnabled(true);
            assertTrue(helper, "⭐ switched on, found at once", PlayerFacing.of(player) == facing);

            body.addESMount(new ESMount(MOUNT_AGAIN, PlayerPrefab.ID, ESMountFlags.SKIN));
            body.removeESMount(MOUNT);
            ESLevelRuntime.buildNow(player);
            PlayerFacingComponent again = PlayerFacing.of(player);
            assertTrue(helper, "the old body gone", !facing.isActive());
            assertTrue(
                    helper,
                    "⭐ worn afresh, the new body's settings",
                    again != null
                            && again
                                    == ESEntityRuntime.instance(player, MOUNT_AGAIN)
                                            .root()
                                            .getComponent(PlayerFacingComponent.class));
            assertEq(helper, "as it comes", Mode.VANILLA, again.mode());
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    /**
     * The server's copy of a body its settings turn: it keeps a facing of its own, held where the player's client says
     * (the hold its client sends), and faces it so in play — so a hit from where the body faces is from in front. The
     * server's half of an ability may turn it to the end of the tick, as with Use Controller Rotation Yaw off, and the
     * switch changes nothing of the settings' turning.
     */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void theServerHoldsTheBodyWhereItsClientSays(GameTestHelper helper) {
        ServerPlayer player = wearing(helper);
        IESEntity entity = IESEntity.of(player);
        try {
            PlayerFacing.of(player).setMode(Mode.MOVEMENT);
            look(player, 0f);
            player.yBodyRot = 0f;
            endOfTick(player);
            assertTrue(helper, "⭐ it keeps a facing of its own", entity.esBodyFacing() != null);
            assertTrue(helper, "⭐ and does not follow the view", !BodyFacing.followsView(player));
            assertEq(helper, "facing its body in play before its client has said", 0f, BodyFacing.actorYaw(player), 0f);

            // what its client sends, and the angle the tick's end sets from it
            entity.esSetRootMotionYaw(90f);
            player.yBodyRot = 90f;
            endOfTick(player);
            assertEq(
                    helper,
                    "⭐ in play it faces where its client holds it, not the view",
                    90f,
                    BodyFacing.actorYaw(player),
                    1e-3f);
            Pig west = helper.spawn(EntityType.PIG, new BlockPos(0, 2, 1));
            try {
                west.setNoAi(true);
                west.moveTo(player.getX() - 1, player.getY(), player.getZ());
                assertEq(
                        helper,
                        "⭐ a hit from the west is from in front",
                        0f,
                        EsDamage.angleFrom(player.damageSources().mobAttack(west), player),
                        0.5f);
            } finally {
                west.discard();
            }

            assertTrue(
                    helper,
                    "⭐ the server's half of an ability may turn it, no window open",
                    BodyFacing.setActorYaw(player, 30f));
            assertEq(helper, "facing that in play to the end of the tick", 30f, BodyFacing.actorYaw(player), 1e-3f);
            endOfTick(player);
            assertEq(helper, "then its client's again", 90f, BodyFacing.actorYaw(player), 1e-3f);

            BodyFacing.setFollowsView(player, false);
            BodyFacing.setFollowsView(player, true);
            endOfTick(player);
            assertTrue(helper, "⭐ the switch leaves the settings turning it", !BodyFacing.followsView(player));
            assertEq(helper, "facing the same way", 90f, BodyFacing.actorYaw(player), 1e-3f);
        } finally {
            entity.esSetRootMotionYaw(Float.NaN);
            entity.esSetBodyFacing(null);
            leave(helper, player);
        }
        helper.succeed();
    }

    /**
     * Back on vanilla's way, the body faces the view in play at once and is drawn coming round to it, as a body switched
     * back to the view is; then nothing is kept for it. Switched off the view meanwhile, it stays its own way instead.
     */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void backOnVanillasWayTheBodyComesRoundToTheView(GameTestHelper helper) {
        ServerPlayer player = wearing(helper);
        IESEntity entity = IESEntity.of(player);
        try {
            PlayerFacingComponent facing = PlayerFacing.of(player);
            facing.setMode(Mode.MOVEMENT);
            look(player, 0f);
            entity.esSetRootMotionYaw(90f);
            player.yBodyRot = 90f;
            endOfTick(player);

            facing.setMode(Mode.VANILLA);
            endOfTick(player);
            assertTrue(helper, "⭐ following the view again", BodyFacing.followsView(player));
            assertEq(helper, "⭐ in play at once", 0f, BodyFacing.actorYaw(player), 1e-3f);
            // its client lets go of the hold once the body is round; this copy's timing ends with it
            entity.esSetRootMotionYaw(Float.NaN);
            for (int i = 0; i < 6; i++) {
                endOfTick(player);
            }
            assertTrue(helper, "⭐ then nothing is kept for it", entity.esBodyFacing() == null);

            facing.setMode(Mode.CAMERA);
            endOfTick(player);
            BodyFacing.setFollowsView(player, false);
            facing.setMode(Mode.VANILLA);
            for (int i = 0; i < 6; i++) {
                endOfTick(player);
            }
            assertTrue(
                    helper, "⭐ switched off the view meanwhile, it keeps its own way", !BodyFacing.followsView(player));
            assertTrue(helper, "and what keeps it", entity.esBodyFacing() != null);
        } finally {
            entity.esSetRootMotionYaw(Float.NaN);
            entity.esSetBodyFacing(null);
            leave(helper, player);
        }
        helper.succeed();
    }

    /**
     * A Turn Window on a player vanilla moves: held by the body's own facing for its span (the server's half of an
     * ability may turn it, as with Use Controller Rotation Yaw off), nested as on a mover, and gone with the window. Over
     * a body its settings turn, the window turns it instead while open.
     */
    @GameTest(template = "empty", batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void aTurnWindowHoldsAPlayerVanillaMoves(GameTestHelper helper) {
        ServerPlayer player = wearing(helper);
        IESEntity entity = IESEntity.of(player);
        try {
            ESObject root = ESEntityRuntime.instance(player, MOUNT).root();
            TurnWindowNotify camera = new TurnWindowNotify(TurnMode.CONTROL_ROTATION, 90f);
            assertTrue(
                    helper,
                    "without a window nothing turns a player's body from the server",
                    !BodyFacing.setActorYaw(player, 10f));

            TurnWindowNotify.Open open = camera.begin(on(root, camera));
            assertTrue(
                    helper,
                    "⭐ opened on the player, with no mover",
                    open != null && open.mover() == null && open.body() == player);
            assertEq(
                    helper,
                    "⭐ in force",
                    TurnMode.CONTROL_ROTATION,
                    BodyFacing.turnOverride(player).mode());
            assertTrue(
                    helper,
                    "⭐ the server's half of an ability may turn it meanwhile",
                    BodyFacing.setActorYaw(player, 10f));
            assertEq(helper, "facing that in play to the end of the tick", 10f, BodyFacing.actorYaw(player), 1e-3f);

            TurnWindowNotify own = new TurnWindowNotify(TurnMode.DEFAULT, 0f);
            TurnWindowNotify.Open inner = own.begin(on(root, own));
            assertTrue(
                    helper,
                    "⭐ a default window inside it is the body's own rules",
                    BodyFacing.turnOverride(player) == null);
            own.end(on(root, own), inner);
            assertEq(
                    helper,
                    "⭐ closed, the outer one again",
                    TurnMode.CONTROL_ROTATION,
                    BodyFacing.turnOverride(player).mode());

            camera.end(on(root, camera), open);
            assertTrue(helper, "⭐ closed", BodyFacing.turnOverride(player) == null);
            BodyFacing.afterTick(player);
            assertTrue(helper, "⭐ and nothing is left on the body", entity.esBodyFacing() == null);

            PlayerFacing.of(player).setMode(Mode.MOVEMENT);
            endOfTick(player);
            assertTrue(helper, "facing its walk, the settings turn it", BodyFacing.ruleTurns(player));
            TurnWindowNotify.Open over = camera.begin(on(root, camera));
            assertTrue(helper, "⭐ a window open over the settings turns it instead", !BodyFacing.ruleTurns(player));
            camera.end(on(root, camera), over);
            assertTrue(helper, "⭐ closed, the settings again", BodyFacing.ruleTurns(player));
            PlayerFacing.of(player).setMode(Mode.VANILLA);
            endOfTick(player);

            TurnWindowNotify notMine = new TurnWindowNotify(TurnMode.LOCKED, 0f).setSteeredBy(SteeredBy.NOT_PLAYER);
            assertTrue(
                    helper,
                    "a window for bodies no player steers is not opened",
                    notMine.begin(on(root, notMine)) == null);
        } finally {
            entity.esSetBodyFacing(null);
            leave(helper, player);
        }
        helper.succeed();
    }

    /**
     * The animation update reads the body's settings: how far the head turns, when the back turns to the walk, and
     * nothing drawn over the body's angle once the body itself faces the walk.
     */
    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void theAnimationUpdateReadsTheSettings(GameTestHelper helper) {
        ServerPlayer player = wearing(helper);
        try {
            PrefabInstance tree = ESEntityRuntime.instance(player, MOUNT);
            AnimationBlueprintComponent animator = tree.root().getComponent(AnimationBlueprintComponent.class);
            animator.setBlueprintSource(PlayerPrefabGameTest.UPDATE_ONLY);
            animator.resolveNow();
            AnimGraphInstance instance = animator.instance();
            instance.setHost(tree.root());
            PlayerFacingComponent facing = PlayerFacing.of(player);
            player.setOnGround(true);
            look(player, 0f);
            player.yBodyRot = player.yBodyRotO = 0f;

            PlayerPrefabGameTest.headAt(player, 60f);
            PlayerPrefabGameTest.frames(instance, 6);
            assertEq(
                    helper,
                    "by default the head turns all of 60 degrees",
                    -60f,
                    PlayerPrefabGameTest.vector(instance, VanillaPlayerAnimUpdate.HEAD_YAW).y,
                    1e-3f);
            facing.setHeadYawLimit(30f);
            PlayerPrefabGameTest.frames(instance, 1);
            assertEq(
                    helper,
                    "⭐ no further than it is told",
                    -30f,
                    PlayerPrefabGameTest.vector(instance, VanillaPlayerAnimUpdate.HEAD_YAW).y,
                    1e-3f);
            facing.setHeadYawLimit(75f);
            PlayerPrefabGameTest.headAt(player, 0f);

            float[] vanilla = {0f};
            float drawn = 0f;
            for (int tick = 0; tick < 12; tick++) {
                drawn = PlayerPrefabGameTest.step(player, instance, 0f, 100f, vanilla);
            }
            assertTrue(
                    helper,
                    "by default a step 100 degrees off the view keeps the body turned to it (" + drawn + ")",
                    Mth.wrapDegrees(drawn) > 30f);
            float overVanilla = PlayerPrefabGameTest.bodyTurn(instance);
            assertTrue(
                    helper,
                    "drawn well off vanilla's angle, whose back is to it (" + overVanilla + ")",
                    Math.abs(overVanilla) > 30f);
            facing.setMode(Mode.MOVEMENT);
            PlayerPrefabGameTest.frames(instance, 4);
            assertEq(
                    helper,
                    "⭐ facing the walk, nothing is drawn over the body's own angle",
                    0f,
                    PlayerPrefabGameTest.bodyTurn(instance),
                    1e-3f);

            facing.setMode(Mode.VANILLA);
            facing.setBackOn(90f);
            for (int tick = 0; tick < 12; tick++) {
                drawn = PlayerPrefabGameTest.step(player, instance, 0f, 100f, vanilla);
            }
            assertTrue(
                    helper,
                    "⭐ told to turn its back past 90, it steps backward (" + drawn + ")",
                    Mth.wrapDegrees(drawn) < -30f);
            for (int tick = 0; tick < 12; tick++) {
                drawn = PlayerPrefabGameTest.step(player, instance, 0f, 80f, vanilla);
            }
            assertTrue(
                    helper,
                    "by default 80 degrees off the view it keeps its back to the step (" + drawn + ")",
                    Mth.wrapDegrees(drawn) < -30f);
            facing.setBackOff(85f);
            for (int tick = 0; tick < 12; tick++) {
                drawn = PlayerPrefabGameTest.step(player, instance, 0f, 80f, vanilla);
            }
            assertTrue(
                    helper, "⭐ told to face it again under 85, it does (" + drawn + ")", Mth.wrapDegrees(drawn) > 30f);

            facing.setBackOn(PlayerFacingComponent.BACK_ON);
            facing.setBackOff(PlayerFacingComponent.BACK_OFF);
            for (int tick = 0; tick < 12; tick++) {
                drawn = PlayerPrefabGameTest.step(player, instance, 0f, 90f, vanilla);
            }
            assertEq(
                    helper,
                    "by default a step to the side faces it no further than 50 from the view",
                    50f,
                    Mth.wrapDegrees(drawn),
                    0.5f);
            facing.setLeash(80f);
            for (int tick = 0; tick < 12; tick++) {
                drawn = PlayerPrefabGameTest.step(player, instance, 0f, 90f, vanilla);
            }
            assertEq(helper, "⭐ told 80, that far", 80f, Mth.wrapDegrees(drawn), 0.5f);
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    /**
     * Standing, the steps read the settings too: where a step starts, nearer with an item in use; how far behind the
     * view the body is carried from, the leash with an item in use; and no steps at all.
     */
    @GameTest(template = "empty", timeoutTicks = 100, batch = VanillaMovementGameTest.MOCK_PLAYER_BATCH)
    @PrefixGameTestTemplate(false)
    public static void standingTheStepsReadTheSettings(GameTestHelper helper) {
        ServerPlayer player = wearing(helper);
        try {
            AnimGraphInstance instance = PlayerPrefabGameTest.updateOnly(ESEntityRuntime.instance(player, MOUNT));
            // as a blueprint whose clips carry the turn's curves knows them, before its update first runs
            PlayerPrefabGameTest.turnCurves(instance, 0f, 0f, 0f);
            PlayerFacingComponent facing = PlayerFacing.of(player);
            int stand = VanillaPlayerAnimUpdate.BaseState.STAND.ordinal();
            int turn = VanillaPlayerAnimUpdate.BaseState.TURN.ordinal();
            player.setOnGround(true);
            look(player, 0f);
            player.yBodyRot = player.yBodyRotO = 0f;
            for (int i = 0; i < 4; i++) {
                base(instance);
            }

            look(player, 40f);
            assertEq(helper, "by default the view 40 degrees round leaves the feet be", stand, base(instance));
            facing.setStepStart(30f);
            assertEq(helper, "⭐ told to step from 30, it steps round", turn, base(instance));
            facing.setSteps(false);
            assertEq(helper, "⭐ steps off, the step is given up", stand, base(instance));
            look(player, 70f);
            assertEq(helper, "⭐ and none is taken past where one would start", stand, base(instance));
            PlayerPrefabGameTest.turnedTo(helper, "the feet where they were", 0f, instance);

            look(player, 100f);
            base(instance);
            PlayerPrefabGameTest.turnedTo(helper, "by default carried round from 75 behind", 25f, instance);
            facing.setStepLimit(40f);
            base(instance);
            PlayerPrefabGameTest.turnedTo(helper, "⭐ from 40 when told", 60f, instance);

            facing.setSteps(true);
            look(player, 75f);
            assertEq(helper, "15 round it stands", stand, base(instance));
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
            player.startUsingItem(InteractionHand.MAIN_HAND);
            assertEq(helper, "a bow drawn, by default still (it steps from 20)", stand, base(instance));
            facing.setStepStartUsing(10f);
            assertEq(helper, "⭐ told to step from 10 with an item in use, it steps", turn, base(instance));
            facing.setSteps(false);
            base(instance);
            look(player, 130f);
            base(instance);
            PlayerPrefabGameTest.turnedTo(helper, "with an item in use carried from the leash, 50", 80f, instance);
            facing.setLeash(30f);
            base(instance);
            PlayerPrefabGameTest.turnedTo(helper, "⭐ from 30 when told", 100f, instance);
            player.stopUsingItem();
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        } finally {
            leave(helper, player);
        }
        helper.succeed();
    }

    // ---- helpers ----

    /** A mock player wearing the built-in player, as the mount a game puts on: what finds its settings. */
    private static ServerPlayer wearing(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.moveTo(helper.absoluteVec(new Vec3(1.5, 2, 1.5)));
        // the mount and the settings' state are sent to every player tracking this one, mock players included, whose
        // connections take neither until told they do (as DefaultPlayerBodyGameTest)
        for (ServerPlayer each : helper.getLevel().getServer().getPlayerList().getPlayers()) {
            var channels = ChannelAttributes.getOrCreateCommonChannels(
                    each.connection.getConnection(), ConnectionProtocol.PLAY);
            channels.add(SyncAttachmentsPayload.TYPE.id());
            channels.add(ESStatePayload.TYPE.id());
        }
        IESEntity.of(player).addESMount(new ESMount(MOUNT, PlayerPrefab.ID, ESMountFlags.SKIN));
        // a mock player is not ticked, and the tick is what builds a mount
        ESLevelRuntime.buildNow(player);
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        IESEntity body = IESEntity.of(player);
        for (ESMount mount : List.copyOf(body.esMounts())) {
            body.removeESMount(mount.id());
        }
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    /** The view at {@code yaw}, the head with it, as a player's tick leaves them. */
    private static void look(ServerPlayer player, float yaw) {
        player.setYRot(yaw);
        player.yRotO = yaw;
        player.yHeadRot = yaw;
        player.yHeadRotO = yaw;
    }

    /** The end of a server tick of the body, as {@code LivingEntityMixin} runs it. */
    private static void endOfTick(ServerPlayer player) {
        PlayerFacing.endOfTick(player);
        if (IESEntity.of(player).esBodyFacing() != null) {
            BodyFacing.afterTick(player);
        }
    }

    /** A drawn turn whose answer, degrees a second, is its Turn Rate input. */
    private static CompiledMoveGraph answersItsTurnRate() {
        return new CompiledMoveGraph(
                TURN_RATE_GRAPH,
                new ExprProgram(
                        new short[] {
                            OP_LOAD_CONST, 0, 0, MoveGraphResult.VELOCITY_X,
                            OP_LOAD_CONST, 0, 0, MoveGraphResult.VELOCITY_Y,
                            OP_LOAD_CONST, 0, 0, MoveGraphResult.VELOCITY_Z,
                            OP_LOAD_CTX, MoveGraphContext.TURN_RATE, 0, MoveGraphResult.ANGULAR_YAW,
                            OP_LOAD_CONST, 0, 0, MoveGraphResult.ANGULAR_PITCH,
                            OP_LOAD_CONST, 0, 0, MoveGraphResult.ANGULAR_ROLL,
                            OP_LOAD_CONST, 1, 0, MoveGraphResult.CONTRIBUTED,
                            OP_LOAD_CONST, 2, 0, MoveGraphResult.MODE,
                        },
                        new float[] {0f, 1f, -1f},
                        MoveGraphResult.SIZE,
                        0,
                        MoveGraphResult.SIZE),
                null,
                null,
                new String[0],
                new float[0],
                new float[0],
                MoveMixMode.OVERRIDE_VELOCITY,
                0,
                0.5f,
                new FinishVelocity(),
                List.of());
    }

    private static NotifyContext on(ESObject root, TurnWindowNotify window) {
        NotifyEvent event = NotifyEvent.state(1, 0f, 1f, 0, window);
        NotifyRef ref = new NotifyRef(event, "montage", "pfgt", 1f, event.time(), false, 1);
        return new NotifyContext(
                new NotifyFire(ref, NotifyPhase.BEGIN, 1f, 0f, false, 1), root, null, null, new NotifyEnvironment());
    }

    private static void same(GameTestHelper helper, String how, PlayerFacingComponent want, PlayerFacingComponent got) {
        assertEq(helper, how + ": mode", want.mode(), got.mode());
        assertEq(helper, how + ": first person", want.orientToMovementFirstPerson(), got.orientToMovementFirstPerson());
        assertEq(
                helper,
                how + ": finish turns",
                want.maintainLastInputOrientation(),
                got.maintainLastInputOrientation());
        assertTrue(
                helper,
                how + ": turn generator",
                got.turnGenerator() instanceof ExactDampedTurnGenerator damped && damped.halfLifeSeconds == 0.4f);
        assertEq(helper, how + ": rate", want.turningRate(), got.turningRate(), 0f);
        assertEq(helper, how + ": leash", want.leash(), got.leash(), 0f);
        assertEq(helper, how + ": blocking", want.blockingLeash(), got.blockingLeash(), 0f);
        assertEq(helper, how + ": back on", want.backOn(), got.backOn(), 0f);
        assertEq(helper, how + ": back off", want.backOff(), got.backOff(), 0f);
        assertEq(helper, how + ": steps", want.steps(), got.steps());
        assertEq(helper, how + ": step start", want.stepStart(), got.stepStart(), 0f);
        assertEq(helper, how + ": using", want.stepStartUsing(), got.stepStartUsing(), 0f);
        assertEq(helper, how + ": step limit", want.stepLimit(), got.stepLimit(), 0f);
        assertEq(helper, how + ": head", want.headYawLimit(), got.headYawLimit(), 0f);
    }
}
