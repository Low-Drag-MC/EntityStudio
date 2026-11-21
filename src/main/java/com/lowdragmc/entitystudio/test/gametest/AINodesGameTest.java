package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.navigation.NavAreas;
import com.lowdragmc.entitystudio.core.navigation.NavCapabilities;
import com.lowdragmc.entitystudio.core.navigation.NavFilterName;
import com.lowdragmc.entitystudio.core.navigation.NavQueryFilter;
import com.lowdragmc.entitystudio.core.navigation.NavQueryFilters;
import com.lowdragmc.entitystudio.core.navigation.NavSection;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollower;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingResult;
import com.lowdragmc.entitystudio.core.navigation.follow.PathFollowingStatus;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.ai.AIHelperLibrary;
import com.lowdragmc.entitystudio.runtime.ai.AIMoveToTask;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.navigation.MoveRequestResult;
import com.lowdragmc.entitystudio.runtime.navigation.NavInvokerComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavMoverComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavPathEvent;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationLibrary;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationOptionFlag;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationPath;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationSystem;
import com.lowdragmc.entitystudio.runtime.navigation.PathFollowingComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.scene.PlaceSceneTask;
import com.lowdragmc.entitystudio.runtime.scene.SceneAnchor;
import com.lowdragmc.entitystudio.runtime.scene.SceneFile;
import com.lowdragmc.entitystudio.runtime.scene.SceneLoader;
import com.lowdragmc.entitystudio.runtime.scene.SceneObjects;
import com.lowdragmc.entitystudio.runtime.scene.ScenePlacement;
import com.lowdragmc.entitystudio.runtime.scene.ScenePlacementLibrary;
import com.lowdragmc.entitystudio.runtime.scene.ScenePlacements;
import com.lowdragmc.entitystudio.runtime.scene.ScenePlacing;
import com.lowdragmc.entitystudio.runtime.scene.SceneSettings;
import com.lowdragmc.entitystudio.runtime.scene.SceneTerrain;
import com.lowdragmc.entitystudio.runtime.script.EsDelegateNodes;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.NotNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * <b>The AI and navigation nodes, run in a script</b> (doc 50 §5.11): AI MoveTo and its three ways of not getting
 * there, the controller's Move To with its Move Completed, focus, the navigation library's queries, a path a script
 * holds found again — told through Bind Event — and the inspector's default filter, the nav mover's script face, the
 * nav invoker, the path being followed.
 *
 * <p>Each body is a {@code studio_living} with a mover, an {@code ai_controller}, {@code path_following},
 * {@code nav_mover} and a script, standing on a stone deck {@link #DECK} up. A script's move is asked for from a custom
 * event the test calls once navigation round the body is built — what a script would do on Begin Play, minus the
 * ticks the ground takes to build.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AINodesGameTest {

    private static final String BATCH = "ai_nodes";
    /** The deck's blocks; a body on it stands at {@code DECK + 1}. */
    private static final int DECK = 8;

    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final String SCRIPT_REF = "estest:ai_nodes";
    /** The custom event every test's script moves from. */
    private static final String GO = "go";

    private AINodesGameTest() {}

    // ---- AI MoveTo ----

    /** <b>AI MoveTo gets there</b>, and says On Success with Success — after Then, not before. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void anAIMoveToGetsThereAndSaysSuccess(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 8);
        Vec3 goal = at(helper, 18.5, DECK + 1, 5.5);
        Body body = Body.at(helper, 4, 5, aiMoveToScript(goal, null), true);
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> {
                    helper.assertTrue(body.script.callCustomScriptEvent(GO), "the script has its go event");
                    helper.assertTrue(
                            body.var("then") instanceof Long id && id > 0,
                            "Then went on at once, the move made: " + body.var("then"));
                    helper.assertTrue(
                            body.var("success") == null && body.var("fail") == null,
                            "and nothing was said yet: " + body.var("success") + " / " + body.var("fail"));
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        body.var("success") != null || body.var("fail") != null, "the move has not ended"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            "SUCCESS".equals(String.valueOf(body.var("success"))),
                            "On Success with Success: " + body.var("success") + ", On Fail " + body.var("fail"));
                    // near enough, of a goal a script's float vector put within half a block of here
                    helper.assertTrue(
                            body.entity.position().distanceTo(goal) < 1.5,
                            "and it is there: " + body.entity.position());
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>A body no AI controller steers fails</b>, Invalid — a tenth of a second on, as Unreal's says what it knew at
     * once: Then goes on first, no move made. Unreal's says nothing at all there, and the script waits for ever (doc 50
     * §5.11 deviation 1).
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void anAIMoveToForABodyNoAIControllerSteersFailsATenthOfASecondOn(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 8);
        Body body = Body.at(helper, 4, 5, aiMoveToScript(at(helper, 18.5, DECK + 1, 5.5), null), false);
        helper.startSequence()
                .thenWaitUntil(() ->
                        helper.assertTrue(body.entity.onGround() && body.script.runner() != null, "not standing yet"))
                .thenExecute(() -> {
                    body.script.callCustomScriptEvent(GO);
                    helper.assertTrue(
                            Long.valueOf(PathFollower.INVALID_REQUEST).equals(body.var("then")),
                            "Then went on, no move made: " + body.var("then"));
                    helper.assertTrue(
                            body.var("fail") == null && body.var("success") == null,
                            "and nothing said in the same run: " + body.var("fail") + " / " + body.var("success"));
                })
                .thenWaitUntil(() ->
                        helper.assertTrue(body.var("fail") != null || body.var("success") != null, "nothing said yet"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            "INVALID".equals(String.valueOf(body.var("fail"))),
                            "On Fail with Invalid: " + body.var("fail"));
                    helper.assertTrue(body.var("success") == null, "and no On Success");
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>A body already there succeeds a tenth of a second on</b>, as Unreal's: the move ended at once, and Then first.
     * Sent to its own body: a place is a script's float vector, and where tests stand, millions of blocks out, half a
     * block off any place.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void anAIMoveToAlreadyThereSucceedsATenthOfASecondOn(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 8);
        Body body = Body.at(helper, 4, 5, aiMoveToScript(at(helper, 18.5, DECK + 1, 5.5), "actor"), true);
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> {
                    body.script.callCustomScriptEvent(GO, body.entity);
                    helper.assertTrue(
                            body.var("then") instanceof Long id && id > 0,
                            "Then went on, the move made: " + body.var("then"));
                    helper.assertTrue(
                            body.var("success") == null && body.var("fail") == null,
                            "and nothing said in the same run: " + body.var("success") + " / " + body.var("fail"));
                    helper.assertTrue(body.following.status() == PathFollowingStatus.IDLE, "nothing left moving");
                })
                .thenWaitUntil(() ->
                        helper.assertTrue(body.var("success") != null || body.var("fail") != null, "nothing said yet"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            "SUCCESS".equals(String.valueOf(body.var("success"))),
                            "On Success with Success: " + body.var("success") + " / " + body.var("fail") + " at "
                                    + body.entity.position());
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>A move that cannot be made fails Invalid</b>, a tenth of a second on — a place three blocks over the deck,
     * no ground within reach of it. Unreal's says Aborted there (doc 50 §5.11 deviation 1).
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void anAIMoveToThatCannotBeMadeFailsInvalid(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 8);
        Body body = Body.at(helper, 4, 5, aiMoveToScript(at(helper, 14.5, DECK + 4, 5.5), null), true);
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> {
                    body.script.callCustomScriptEvent(GO);
                    helper.assertTrue(
                            Long.valueOf(PathFollower.INVALID_REQUEST).equals(body.var("then")),
                            "Then went on, no move made: " + body.var("then"));
                    helper.assertTrue(body.var("fail") == null, "and nothing said in the same run");
                })
                .thenWaitUntil(() ->
                        helper.assertTrue(body.var("fail") != null || body.var("success") != null, "nothing said yet"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            "INVALID".equals(String.valueOf(body.var("fail"))),
                            "On Fail with Invalid: " + body.var("fail") + " / " + body.var("success"));
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>A move whose AI controller is switched off fails, Aborted</b> — the controller lets go of the body, and the
     * move with it. Unreal's says nothing there (doc 50 §5.11 deviation 1).
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void anAIMoveToWhoseControllerIsSwitchedOffFailsAborted(GameTestHelper helper) {
        deck(helper, 2, 2, 28, 8);
        Body body = Body.at(helper, 4, 5, aiMoveToScript(at(helper, 26.5, DECK + 1, 5.5), null), true);
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> body.script.callCustomScriptEvent(GO))
                .thenWaitUntil(() ->
                        helper.assertTrue(body.following.status() == PathFollowingStatus.MOVING, "not under way yet"))
                .thenExecute(() -> {
                    body.ai.setEnabled(false);
                    helper.assertTrue(
                            "ABORTED".equals(String.valueOf(body.var("fail"))),
                            "On Fail with Aborted: " + body.var("fail") + " / " + body.var("success"));
                    helper.assertTrue(body.following.status() == PathFollowingStatus.IDLE, "and the move is over");
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>A move whose body dies fails, Aborted, and the controller asks for no more</b> — the controller lets go of a dead
     * body as Unreal's of a dead pawn (doc 52 §4.18.7): switched off, it refuses a move as Unreal's with no pawn does.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void anAIMoveToWhoseBodyDiesFailsAbortedAndTheControllerLetsGo(GameTestHelper helper) {
        deck(helper, 2, 2, 28, 8);
        Body body = Body.at(helper, 4, 5, aiMoveToScript(at(helper, 26.5, DECK + 1, 5.5), null), true);
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> body.script.callCustomScriptEvent(GO))
                .thenWaitUntil(() ->
                        helper.assertTrue(body.following.status() == PathFollowingStatus.MOVING, "not under way yet"))
                .thenExecute(() -> {
                    body.entity.hurt(body.entity.damageSources().generic(), 1000f);
                    helper.assertTrue(body.entity.isDeadOrDying(), "the body is dead");
                    helper.assertTrue(
                            "ABORTED".equals(String.valueOf(body.var("fail"))),
                            "On Fail with Aborted: " + body.var("fail") + " / " + body.var("success"));
                    helper.assertTrue(body.following.status() == PathFollowingStatus.IDLE, "and the move is over");
                    helper.assertFalse(body.ai.isEnabled(), "the controller let the body go");
                    helper.assertTrue(
                            body.ai.moveToLocation(at(helper, 10.5, DECK + 1, 5.5)) == MoveRequestResult.FAILED,
                            "and asks for no move");
                    helper.assertTrue(body.following.status() == PathFollowingStatus.IDLE, "nothing moving");
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /** <b>A move cut short fails, Aborted</b> — here by Stop Movement, as by any move asked for after it. */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void anAIMoveToCutShortFailsAborted(GameTestHelper helper) {
        deck(helper, 2, 2, 28, 8);
        Body body = Body.at(helper, 4, 5, aiMoveToScript(at(helper, 26.5, DECK + 1, 5.5), null), true);
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> body.script.callCustomScriptEvent(GO))
                .thenWaitUntil(() -> helper.assertTrue(
                        body.following.status() == PathFollowingStatus.MOVING
                                && body.entity.getX()
                                        > helper.absolutePos(BlockPos.ZERO).getX() + 6,
                        "not under way yet"))
                .thenExecute(() -> {
                    body.ai.stopMovement();
                    helper.assertTrue(
                            "ABORTED".equals(String.valueOf(body.var("fail"))),
                            "On Fail with Aborted: " + body.var("fail") + " / " + body.var("success"));
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>A second AI MoveTo ends the first, Aborted, and gets there</b> — as Unreal's AI MoveTo replaces the move under
     * way. The first's end is heard inside the second's request, before the second has an id: what its id check is for.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 500)
    @PrefixGameTestTemplate(false)
    public static void aSecondAIMoveToEndsTheFirstAbortedAndGetsThere(GameTestHelper helper) {
        deck(helper, 2, 2, 26, 8);
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        moveTo(model, GO, at(helper, 24.5, DECK + 1, 5.5), "1", 0);
        moveTo(model, "go2", at(helper, 12.5, DECK + 1, 3.5), "2", 600);
        Body body = Body.at(helper, 4, 5, model.serializeNBT(Platform.getFrozenRegistry()), true);
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> body.script.callCustomScriptEvent(GO))
                .thenWaitUntil(() -> helper.assertTrue(
                        body.following.status() == PathFollowingStatus.MOVING, "the first is not under way yet"))
                .thenExecute(() -> {
                    body.script.callCustomScriptEvent("go2");
                    helper.assertTrue(
                            "ABORTED".equals(String.valueOf(body.var("fail1"))),
                            "the first ended Aborted: " + body.var("fail1") + " / " + body.var("success1"));
                    helper.assertTrue(
                            body.var("fail2") == null && body.var("success2") == null,
                            "and the second goes on: " + body.var("fail2") + " / " + body.var("success2"));
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        body.var("success2") != null || body.var("fail2") != null, "the second has not ended"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            "SUCCESS".equals(String.valueOf(body.var("success2"))),
                            "the second got there: " + body.var("success2") + " / " + body.var("fail2"));
                    helper.assertTrue(body.var("success1") == null, "and the first never said it did");
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * {@code event → AI MoveTo(goal) → On Success → success<suffix>; On Fail → fail<suffix>}, at height {@code y} on the
     * canvas.
     */
    private static void moveTo(CustomGraphModelImpl model, String event, Vec3 goal, String suffix, float y) {
        NodeModel go = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, y));
        GraphAuthoring.setOption(go, "name", event);
        NodeModel move = GraphAuthoring.addFunction(model, AIMoveToTask.class, "aiMoveTo", new Vector2f(300, y));
        GraphAuthoring.setInputConstant(move, "destination", vec(goal));
        GraphAuthoring.wire(model, go, "next", move, "trigger");
        GraphAuthoring.wire(
                model,
                move,
                "onSuccess",
                ESGameTestHelpers.setFrom(model, "success" + suffix, move, "movementResult", 700, y),
                "trigger");
        GraphAuthoring.wire(
                model,
                move,
                "onFail",
                ESGameTestHelpers.setFrom(model, "fail" + suffix, move, "movementResult", 700, y + 200),
                "trigger");
    }

    /** {@code go → AI MoveTo(goal or target) → then = true; On Success → success; On Fail → fail}. */
    private static CompoundTag aiMoveToScript(Vec3 goal, @Nullable String targetParam) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel go = go(model, targetParam);
        NodeModel move = GraphAuthoring.addFunction(model, AIMoveToTask.class, "aiMoveTo", new Vector2f(300, 0));
        GraphAuthoring.setInputConstant(
                move, "destination", new Vector3f((float) goal.x, (float) goal.y, (float) goal.z));
        if (targetParam != null) {
            GraphAuthoring.wire(model, go, EventParams.portId(0), move, "targetActor");
        }
        GraphAuthoring.wire(model, go, "next", move, "trigger");
        // Then: the move's id, read off the task — what the controller's Move Completed would name it by
        NodeModel id = GraphAuthoring.addGetter(model, AIMoveToTask.class, "requestId", new Vector2f(500, 200));
        GraphAuthoring.wire(model, move, MemberNodes.RESULT, id, ScriptTargets.PORT);
        NodeModel then = ESGameTestHelpers.setFrom(model, "then", id, MemberNodes.VALUE, 700, 0);
        GraphAuthoring.wire(model, move, "next", then, "trigger");
        GraphAuthoring.wire(
                model,
                move,
                "onSuccess",
                ESGameTestHelpers.setFrom(model, "success", move, "movementResult", 700, 200),
                "trigger");
        GraphAuthoring.wire(
                model,
                move,
                "onFail",
                ESGameTestHelpers.setFrom(model, "fail", move, "movementResult", 700, 400),
                "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- the controller ----

    /**
     * <b>Move To Location hands back an id, and Move Completed says it</b> — so a script tells its own move's end from
     * another's, which Unreal's Blueprint cannot (its id is opaque there).
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aMoveToLocationIsHeardByItsIdOnMoveCompleted(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 8);
        Vec3 goal = at(helper, 16.5, DECK + 1, 5.5);
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel go = go(model, null);
        NodeModel move =
                GraphAuthoring.addFunction(model, AIControllerComponent.class, "moveToLocation", new Vector2f(300, 0));
        GraphAuthoring.setInputConstant(move, "dest", new Vector3f((float) goal.x, (float) goal.y, (float) goal.z));
        GraphAuthoring.wire(model, go, "next", move, "trigger");
        NodeModel asked = ESGameTestHelpers.setFrom(model, "asked", move, "result", 600, 0);
        GraphAuthoring.wire(model, move, "next", asked, "trigger");
        NodeModel askedId = ESGameTestHelpers.setFrom(model, "askedId", move, "requestId", 900, 0);
        GraphAuthoring.wire(model, asked, "next", askedId, "trigger");
        NodeModel completed =
                GraphAuthoring.addEvent(model, AIControllerComponent.ON_MOVE_COMPLETED, new Vector2f(0, 300));
        NodeModel doneId = ESGameTestHelpers.setFrom(model, "doneId", completed, "requestId", 300, 300);
        GraphAuthoring.wire(model, completed, "next", doneId, "trigger");
        NodeModel doneResult = ESGameTestHelpers.setFrom(model, "doneResult", completed, "result", 600, 300);
        GraphAuthoring.wire(model, doneId, "next", doneResult, "trigger");
        NodeModel partial = ESGameTestHelpers.setFrom(model, "partial", completed, "partialPath", 900, 300);
        GraphAuthoring.wire(model, doneResult, "next", partial, "trigger");
        Body body = Body.at(helper, 4, 5, model.serializeNBT(Platform.getFrozenRegistry()), true);
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> {
                    body.script.callCustomScriptEvent(GO);
                    helper.assertTrue(
                            "REQUEST_SUCCESSFUL".equals(String.valueOf(body.var("asked"))),
                            "a move was made: " + body.var("asked"));
                    helper.assertTrue(
                            body.var("askedId") instanceof Long id && id > 0, "with an id: " + body.var("askedId"));
                })
                .thenWaitUntil(() -> helper.assertTrue(body.var("doneId") != null, "the move has not ended"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            body.var("doneId").equals(body.var("askedId")),
                            "Move Completed names it by " + "its id: " + body.var("doneId") + " for "
                                    + body.var("askedId"));
                    helper.assertTrue(
                            "SUCCESS".equals(String.valueOf(body.var("doneResult"))),
                            "Success: " + body.var("doneResult"));
                    helper.assertTrue(Boolean.FALSE.equals(body.var("partial")), "all the way, not partly");
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>Get AI Controller, unwired, is the script's own body's — and Simple Move To Location sends it, Simple Move To
     * Actor after a body</b>: Unreal's pair a Blueprint clicks together, nothing handed back, each move heard of as the
     * controller's. The place is a block and more over the deck, and put on it (Unreal's Simple Move never projects:
     * §5.11 deviation 7).
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void simpleMovesOnGetAIControllerSendTheScriptsOwnBody(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 8);
        Vec3 goal = at(helper, 17.5, DECK + 2.2, 5.5);
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel go = go(model, null);
        NodeModel controller =
                GraphAuthoring.addFunction(model, AIHelperLibrary.class, "getAIController", new Vector2f(300, 200));
        NodeModel setController =
                ESGameTestHelpers.setFrom(model, "controller", controller, MemberNodes.RESULT, 300, 0);
        GraphAuthoring.wire(model, go, "next", setController, "trigger");
        NodeModel move =
                GraphAuthoring.addFunction(model, AIHelperLibrary.class, "simpleMoveToLocation", new Vector2f(600, 0));
        GraphAuthoring.wire(model, controller, MemberNodes.RESULT, move, "controller");
        GraphAuthoring.setInputConstant(move, "goal", vec(goal));
        GraphAuthoring.wire(model, setController, "next", move, "trigger");
        // "chase", handed a body: Simple Move To Actor after it
        NodeModel chase = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 800));
        GraphAuthoring.setOption(chase, "name", "chase");
        GraphAuthoring.setOption(
                chase,
                EventParams.OPTION,
                EventParams.write(List.of(new EventParams.Param("actor", TypeHandleHelpers.fromType(Entity.class)))));
        NodeModel chaser =
                GraphAuthoring.addFunction(model, AIHelperLibrary.class, "getAIController", new Vector2f(300, 1000));
        NodeModel moveToActor =
                GraphAuthoring.addFunction(model, AIHelperLibrary.class, "simpleMoveToActor", new Vector2f(600, 800));
        GraphAuthoring.wire(model, chaser, MemberNodes.RESULT, moveToActor, "controller");
        GraphAuthoring.wire(model, chase, EventParams.portId(0), moveToActor, "goal");
        GraphAuthoring.wire(model, chase, "next", moveToActor, "trigger");
        NodeModel completed =
                GraphAuthoring.addEvent(model, AIControllerComponent.ON_MOVE_COMPLETED, new Vector2f(0, 400));
        GraphAuthoring.wire(
                model,
                completed,
                "next",
                ESGameTestHelpers.setFrom(model, "done", completed, "result", 300, 400),
                "trigger");
        Body body = Body.at(helper, 4, 5, model.serializeNBT(Platform.getFrozenRegistry()), true);
        Pig pig = helper.spawnWithNoFreeWill(EntityType.PIG, 8.5f, DECK + 1, 3.5f);
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> {
                    body.script.callCustomScriptEvent(GO);
                    helper.assertTrue(
                            body.var("controller") == body.ai,
                            "Get AI Controller, unwired, is its own: " + body.var("controller"));
                    helper.assertTrue(body.following.status() != PathFollowingStatus.IDLE, "a move was made");
                })
                .thenWaitUntil(() -> helper.assertTrue(body.var("done") != null, "the move has not ended"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            "SUCCESS".equals(String.valueOf(body.var("done"))), "it got there: " + body.var("done"));
                    // on the deck under the place asked for
                    helper.assertTrue(
                            Math.hypot(body.entity.getX() - goal.x, body.entity.getZ() - goal.z) < 1.5
                                    && Math.abs(body.entity.getY() - (goal.y - 1.2)) < 0.1,
                            "there: " + body.entity.position());
                    body.script.runner().setVariable("done", null);
                    body.script.callCustomScriptEvent("chase", pig);
                    helper.assertTrue(body.following.goalActor() == pig, "after the pig");
                })
                .thenWaitUntil(() -> helper.assertTrue(body.var("done") != null, "the chase has not ended"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            "SUCCESS".equals(String.valueOf(body.var("done"))),
                            "it got to the pig: " + body.var("done"));
                    helper.assertTrue(body.entity.distanceTo(pig) < 2.0, "beside it: " + body.entity.distanceTo(pig));
                    pig.discard();
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>Set Focus is the gameplay focus</b>: Get Focus Actor says it and Get Focal Point is on it; Clear Focus takes it
     * away, and Get Focal Point is then no place — Is Valid AI Location says no.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void focusFromAScriptIsTheGameplayFocus(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 8);
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel go = go(model, "actor");
        NodeModel focus =
                GraphAuthoring.addFunction(model, AIControllerComponent.class, "setFocus", new Vector2f(300, 0));
        GraphAuthoring.wire(model, go, EventParams.portId(0), focus, "newFocus");
        GraphAuthoring.wire(model, go, "next", focus, "trigger");
        NodeModel actor =
                GraphAuthoring.addFunction(model, AIControllerComponent.class, "getFocusActor", new Vector2f(300, 200));
        NodeModel setActor = ESGameTestHelpers.setFrom(model, "focusActor", actor, MemberNodes.RESULT, 600, 0);
        GraphAuthoring.wire(model, focus, "next", setActor, "trigger");
        NodeModel point =
                GraphAuthoring.addFunction(model, AIControllerComponent.class, "getFocalPoint", new Vector2f(600, 200));
        NodeModel setPoint = ESGameTestHelpers.setFrom(model, "focalPoint", point, MemberNodes.RESULT, 900, 0);
        GraphAuthoring.wire(model, setActor, "next", setPoint, "trigger");
        NodeModel clear =
                GraphAuthoring.addFunction(model, AIControllerComponent.class, "clearFocus", new Vector2f(1200, 0));
        GraphAuthoring.wire(model, setPoint, "next", clear, "trigger");
        NodeModel after = GraphAuthoring.addFunction(
                model, AIControllerComponent.class, "getFocalPoint", new Vector2f(1200, 200));
        NodeModel valid =
                GraphAuthoring.addFunction(model, AIHelperLibrary.class, "isValidAILocation", new Vector2f(1400, 200));
        GraphAuthoring.wire(model, after, MemberNodes.RESULT, valid, "location");
        NodeModel setValid = ESGameTestHelpers.setFrom(model, "validAfter", valid, MemberNodes.RESULT, 1500, 0);
        GraphAuthoring.wire(model, clear, "next", setValid, "trigger");
        Body body = Body.at(helper, 4, 5, model.serializeNBT(Platform.getFrozenRegistry()), true);
        Pig pig = helper.spawnWithNoFreeWill(EntityType.PIG, 10.5f, DECK + 1, 5.5f);
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> {
                    body.script.callCustomScriptEvent(GO, pig);
                    helper.assertTrue(body.var("focusActor") == pig, "Get Focus Actor: " + body.var("focusActor"));
                    // a script's vectors are floats: millions of blocks out, where tests stand, half a block apart
                    helper.assertTrue(
                            body.var("focalPoint") instanceof Vector3f p
                                    && new Vec3(p.x, p.y, p.z).distanceTo(pig.getEyePosition()) < 0.75,
                            "Get Focal Point is the pig's eyes: " + body.var("focalPoint"));
                    helper.assertTrue(
                            Boolean.FALSE.equals(body.var("validAfter")),
                            "after Clear Focus, no focal point: " + body.var("validAfter"));
                    pig.discard();
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>The inspector's default filter keeps moves off what it excludes</b> — Unreal's
     * {@code DefaultNavigationFilterClass}: rails across the straight way, a filter registered without them, and the
     * body goes round where the default one would take it straight across.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 500)
    @PrefixGameTestTemplate(false)
    public static void theDefaultNavigationFilterKeepsMovesOffWhatItExcludes(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 12);
        railsAcross(helper);
        Vec3 goal = at(helper, 19.5, DECK + 1, 5.5);
        Body body = Body.at(helper, 4, 5, aiMoveToScript(goal, null), true);
        body.ai.setDefaultNavigationFilter(NavFilterName.of(noRails()));
        List<Double> farthest = new ArrayList<>();
        farthest.add(0.0);
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> body.script.callCustomScriptEvent(GO))
                .thenWaitUntil(() -> {
                    farthest.set(
                            0,
                            Math.max(
                                    farthest.get(0),
                                    body.entity.getZ()
                                            - helper.absolutePos(BlockPos.ZERO).getZ()));
                    helper.assertTrue(
                            body.var("success") != null || body.var("fail") != null, "the move has not ended");
                })
                .thenExecute(() -> {
                    helper.assertTrue(
                            "SUCCESS".equals(String.valueOf(body.var("success"))),
                            "it got there: " + body.var("success") + " / " + body.var("fail"));
                    helper.assertTrue(
                            farthest.get(0) > 8.9,
                            "round the rails' end, not across them: as far as z " + farthest.get(0));
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>Move To Location's Filter Class keeps the move off what it excludes</b>, the controller's default filter being
     * navigation's own: the pin, a registered filter's name, is the move's filter.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 500)
    @PrefixGameTestTemplate(false)
    public static void aMoveToLocationsFilterPinKeepsItOffWhatTheFilterExcludes(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 12);
        railsAcross(helper);
        Vec3 goal = at(helper, 19.5, DECK + 1, 5.5);
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel go = go(model, null);
        NodeModel move =
                GraphAuthoring.addFunction(model, AIControllerComponent.class, "moveToLocation", new Vector2f(300, 0));
        GraphAuthoring.setInputConstant(move, "dest", vec(goal));
        GraphAuthoring.setInputConstant(move, "filterClass", noRails());
        GraphAuthoring.wire(model, go, "next", move, "trigger");
        NodeModel completed =
                GraphAuthoring.addEvent(model, AIControllerComponent.ON_MOVE_COMPLETED, new Vector2f(0, 300));
        GraphAuthoring.wire(
                model,
                completed,
                "next",
                ESGameTestHelpers.setFrom(model, "done", completed, "result", 300, 300),
                "trigger");
        Body body = Body.at(helper, 4, 5, model.serializeNBT(Platform.getFrozenRegistry()), true);
        double[] farthest = new double[1];
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> {
                    helper.assertTrue(
                            body.ai.defaultNavigationFilterName().isBlank(),
                            "the controller's default is" + " navigation's own");
                    body.script.callCustomScriptEvent(GO);
                })
                .thenWaitUntil(() -> {
                    farthest[0] = Math.max(
                            farthest[0],
                            body.entity.getZ()
                                    - helper.absolutePos(BlockPos.ZERO).getZ());
                    helper.assertTrue(body.var("done") != null, "the move has not ended");
                })
                .thenExecute(() -> {
                    helper.assertTrue(
                            "SUCCESS".equals(String.valueOf(body.var("done"))), "it got there: " + body.var("done"));
                    helper.assertTrue(
                            farthest[0] > 8.9, "round the rails' end, not across them: as far as z " + farthest[0]);
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /** A filter without rails, registered once for the run. */
    private static String noRails() {
        String id = "es:gametest_no_rails";
        return NavQueryFilters.byId(id) != null
                ? id
                : NavQueryFilters.register(
                        id,
                        NavQueryFilter.defaults().toBuilder()
                                .exclude(NavAreas.RAIL)
                                .build());
    }

    /** Rails across the way from z 2 to z 8, at x 12; round their end at z 9 and beyond. */
    private static void railsAcross(GameTestHelper helper) {
        for (int z = 2; z <= 8; z++) {
            put(helper, 12, DECK + 1, z, Blocks.RAIL.defaultBlockState());
        }
    }

    /**
     * <b>With nothing to look at, the look is the body's — or, Set Control Rotation From Pawn Orientation off, the
     * last one</b>: Unreal's {@code bSetControlRotationFromPawnOrientation}.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void theLookWithNothingToLookAtIsTheBodysOrTheLastOne(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 8);
        Body body = Body.at(helper, 4, 5, emptyScript(), true);
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> {
                    Vec3 east = body.entity.getEyePosition().add(5, 0, 0);
                    body.ai.setFocalPoint(east, AIControllerComponent.FOCUS_GAMEPLAY);
                    float[] look = body.ai.updateControlRotation();
                    helper.assertTrue(
                            look != null && Math.abs(look[0] + 90f) < 1.0E-3f,
                            "looking east: " + (look == null ? "nothing" : look[0]));
                    body.ai.clearFocus(AIControllerComponent.FOCUS_GAMEPLAY);
                    helper.assertTrue(
                            body.ai.updateControlRotation() == null,
                            "nothing to look at: the body's facing, which nobody writes");
                    body.ai.setControlRotationFromPawn(false);
                    body.ai.setFocalPoint(east, AIControllerComponent.FOCUS_GAMEPLAY);
                    body.ai.updateControlRotation();
                    body.ai.clearFocus(AIControllerComponent.FOCUS_GAMEPLAY);
                    float[] kept = body.ai.updateControlRotation();
                    helper.assertTrue(
                            kept != null && Math.abs(kept[0] + 90f) < 1.0E-3f,
                            "switched off, it keeps looking east: " + (kept == null ? "nothing" : kept[0]));
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>Nothing to look at, the mover's look is let go</b> — Unreal's control rotation set to the pawn's every tick with
     * no focal point ({@code AAIController::UpdateControlRotation}). The mover holds the look of the last request that carried one;
     * only left out, it kept the last focus for ever, and a body turned away by something else was turned back to it
     * (the boss's step left before a turn right). Switched off, the last look stays — Unreal's control rotation is not
     * touched then either.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void withNothingToLookAtTheMoversLookIsLetGo(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 8);
        Body body = Body.at(helper, 4, 5, emptyScript(), true);
        CharacterMovementComponent[] mover = new CharacterMovementComponent[1];
        Vec3[] east = new Vec3[1];
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> {
                    mover[0] = body.following.owner().getComponent(CharacterMovementComponent.class);
                    helper.assertTrue(mover[0] != null, "the body's mover");
                    east[0] = body.entity.getEyePosition().add(5, 0, 0);
                    body.ai.setFocalPoint(east[0], AIControllerComponent.FOCUS_GAMEPLAY);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        mover[0].hasControlRotation() && Math.abs(mover[0].controlYaw() + 90f) < 1f,
                        "the mover looks east: " + mover[0].hasControlRotation() + " " + mover[0].controlYaw()))
                .thenExecute(() -> body.ai.clearFocus(AIControllerComponent.FOCUS_GAMEPLAY))
                .thenWaitUntil(() -> helper.assertTrue(
                        !mover[0].hasControlRotation(),
                        "nothing to look at: the look let go, the body's facing again — not still east at "
                                + mover[0].controlYaw()))
                .thenExecute(() -> {
                    body.ai.setControlRotationFromPawn(false);
                    body.ai.setFocalPoint(east[0], AIControllerComponent.FOCUS_GAMEPLAY);
                })
                .thenWaitUntil(() -> helper.assertTrue(mover[0].hasControlRotation(), "looking east again"))
                .thenExecute(() -> body.ai.clearFocus(AIControllerComponent.FOCUS_GAMEPLAY))
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(
                            mover[0].hasControlRotation() && Math.abs(mover[0].controlYaw() + 90f) < 1f,
                            "switched off, the last look stays: " + mover[0].hasControlRotation() + " "
                                    + mover[0].controlYaw());
                    body.entity.discard();
                })
                .thenSucceed();
    }

    // ---- the navigation library ----

    /**
     * <b>The queries answer as Unreal's do</b>: a point above the deck put on it; a way's length and cost, Success; a
     * ray along the ground stopped by a wall, with where; a random reachable point within its radius; nothing being
     * built once it has settled.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void theNavigationQueriesAnswerAsUnrealsDo(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 8);
        // a wall across x 15, z 2..5: the ray along z 3.5 meets it, the way from (4, 5.5) goes past its end
        for (int z = 2; z <= 5; z++) {
            put(helper, 15, DECK + 1, z, STONE);
            put(helper, 15, DECK + 2, z, STONE);
        }
        Vec3 from = at(helper, 4.5, DECK + 1, 5.5);
        Vec3 to = at(helper, 18.5, DECK + 1, 5.5);
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel go = go(model, null);
        NodeModel project = GraphAuthoring.addFunction(
                model, NavigationLibrary.class, "projectPointToNavigation", new Vector2f(300, 200));
        GraphAuthoring.setInputConstant(project, "point", vec(at(helper, 8.3, DECK + 2.2, 5.7)));
        NodeModel setFound = ESGameTestHelpers.setFrom(model, "projectedFound", project, "found", 300, 0);
        GraphAuthoring.wire(model, go, "next", setFound, "trigger");
        NodeModel setProjected = ESGameTestHelpers.setFrom(model, "projected", project, "projectedLocation", 600, 0);
        GraphAuthoring.wire(model, setFound, "next", setProjected, "trigger");
        NodeModel length =
                GraphAuthoring.addFunction(model, NavigationLibrary.class, "getPathLength", new Vector2f(900, 200));
        GraphAuthoring.setInputConstant(length, "pathStart", vec(from));
        GraphAuthoring.setInputConstant(length, "pathEnd", vec(to));
        NodeModel setLength = ESGameTestHelpers.setFrom(model, "length", length, "pathLength", 900, 0);
        GraphAuthoring.wire(model, setProjected, "next", setLength, "trigger");
        NodeModel setLengthResult = ESGameTestHelpers.setFrom(model, "lengthResult", length, "result", 1200, 0);
        GraphAuthoring.wire(model, setLength, "next", setLengthResult, "trigger");
        NodeModel cost =
                GraphAuthoring.addFunction(model, NavigationLibrary.class, "getPathCost", new Vector2f(1500, 200));
        GraphAuthoring.setInputConstant(cost, "pathStart", vec(from));
        GraphAuthoring.setInputConstant(cost, "pathEnd", vec(to));
        NodeModel setCost = ESGameTestHelpers.setFrom(model, "cost", cost, "pathCost", 1500, 0);
        GraphAuthoring.wire(model, setLengthResult, "next", setCost, "trigger");
        NodeModel ray =
                GraphAuthoring.addFunction(model, NavigationLibrary.class, "navigationRaycast", new Vector2f(1800, 0));
        GraphAuthoring.setInputConstant(ray, "rayStart", vec(at(helper, 4.5, DECK + 1, 3.5)));
        GraphAuthoring.setInputConstant(ray, "rayEnd", vec(at(helper, 20.5, DECK + 1, 3.5)));
        GraphAuthoring.wire(model, setCost, "next", ray, "trigger");
        NodeModel setRayHit = ESGameTestHelpers.setFrom(model, "rayHit", ray, "hit", 2100, 0);
        GraphAuthoring.wire(model, ray, "next", setRayHit, "trigger");
        NodeModel setRayAt = ESGameTestHelpers.setFrom(model, "rayAt", ray, "hitLocation", 2400, 0);
        GraphAuthoring.wire(model, setRayHit, "next", setRayAt, "trigger");
        NodeModel random = GraphAuthoring.addFunction(
                model, NavigationLibrary.class, "getRandomReachablePointInRadius", new Vector2f(2700, 0));
        GraphAuthoring.setInputConstant(random, "origin", vec(from));
        GraphAuthoring.setInputConstant(random, "radius", 4f);
        GraphAuthoring.wire(model, setRayAt, "next", random, "trigger");
        NodeModel setRandomFound = ESGameTestHelpers.setFrom(model, "randomFound", random, "found", 3000, 0);
        GraphAuthoring.wire(model, random, "next", setRandomFound, "trigger");
        NodeModel setRandom = ESGameTestHelpers.setFrom(model, "random", random, "randomLocation", 3300, 0);
        GraphAuthoring.wire(model, setRandomFound, "next", setRandom, "trigger");
        NodeModel building = GraphAuthoring.addFunction(
                model, NavigationLibrary.class, "isNavigationBeingBuilt", new Vector2f(3600, 200));
        NodeModel setBuilding = ESGameTestHelpers.setFrom(model, "building", building, MemberNodes.RESULT, 3600, 0);
        GraphAuthoring.wire(model, setRandom, "next", setBuilding, "trigger");
        // high in the air: no ground within the default extent
        Vec3 nowhere = at(helper, 8.5, DECK + 30, 5.5);
        NodeModel miss = GraphAuthoring.addFunction(
                model, NavigationLibrary.class, "projectPointToNavigation", new Vector2f(3900, 200));
        GraphAuthoring.setInputConstant(miss, "point", vec(nowhere));
        NodeModel setMissFound = ESGameTestHelpers.setFrom(model, "missFound", miss, "found", 3900, 0);
        GraphAuthoring.wire(model, setBuilding, "next", setMissFound, "trigger");
        NodeModel setMissAt = ESGameTestHelpers.setFrom(model, "missAt", miss, "projectedLocation", 4200, 0);
        GraphAuthoring.wire(model, setMissFound, "next", setMissAt, "trigger");
        Body body = Body.at(helper, 4, 5, model.serializeNBT(Platform.getFrozenRegistry()), true);
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                // what the node waits for: the coarser levels made too
                .thenWaitUntil(() -> helper.assertTrue(system.isHierarchySettled(), "still making the coarser levels"))
                .thenExecute(() -> {
                    body.script.callCustomScriptEvent(GO);
                    helper.assertTrue(
                            Boolean.TRUE.equals(body.var("projectedFound")),
                            "a point above the deck is put" + " on it");
                    helper.assertTrue(
                            body.var("projected") instanceof Vector3f p
                                    && Math.abs(p.y
                                                    - (helper.absolutePos(BlockPos.ZERO)
                                                                    .getY()
                                                            + DECK
                                                            + 1))
                                            < 1.0E-3,
                            "on the deck's top: " + body.var("projected"));
                    helper.assertTrue(
                            "SUCCESS".equals(String.valueOf(body.var("lengthResult"))),
                            "a way all the way: " + body.var("lengthResult"));
                    // the two ends are a script's float vectors: half a block off, each, where tests stand
                    double straight = from.distanceTo(to);
                    helper.assertTrue(
                            body.var("length") instanceof Double l && l > straight - 1.5 && l < straight + 4,
                            "as long as the straight line, near enough: " + body.var("length"));
                    helper.assertTrue(
                            body.var("cost") instanceof Double c && c > 0,
                            "and it costs something: " + body.var("cost"));
                    helper.assertTrue(Boolean.TRUE.equals(body.var("rayHit")), "the ray is stopped by the wall");
                    // where it stopped, measured from here in doubles: the float a script holds is whole blocks out
                    // there, half a block off at most — the last place before the wall's face at 15 is 14.5, the
                    // ray's end 20.5 (compared in floats, it failed about one run in five)
                    helper.assertTrue(
                            body.var("rayAt") instanceof Vector3f r
                                    && (double) r.x
                                                    - helper.absolutePos(BlockPos.ZERO)
                                                            .getX()
                                            <= 15.0,
                            "before it: " + body.var("rayAt"));
                    helper.assertTrue(Boolean.TRUE.equals(body.var("randomFound")), "a random point is found");
                    // a script's vectors are floats: millions of blocks out, half a block off each way, the origin
                    // handed in and the point handed back both
                    helper.assertTrue(
                            body.var("random") instanceof Vector3f r
                                    && Math.hypot(r.x - from.x, r.z - from.z) <= 4.0 + 1.5,
                            "within its radius: " + body.var("random"));
                    helper.assertTrue(
                            Boolean.FALSE.equals(body.var("building")),
                            "nothing is being built: " + body.var("building"));
                    helper.assertTrue(
                            Boolean.FALSE.equals(body.var("missFound")),
                            "nothing to stand on near a point high in the air");
                    // the point given, as a script's float vector: half a block off at most this far out
                    helper.assertTrue(
                            body.var("missAt") instanceof Vector3f m
                                    && Math.abs(m.x - nowhere.x) <= 1.0
                                    && Math.abs(m.y - nowhere.y) <= 1.0
                                    && Math.abs(m.z - nowhere.z) <= 1.0,
                            "and the point given is handed back, not zero: " + body.var("missAt"));
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>A path a script holds is found again when the ground changes</b> — Unreal's recalculation on invalidation:
     * Find Path to Location Synchronously, a Bind Event on its Path Updated, a wall put across it; the path says
     * Invalidated, then Updated Due To Navigation Changed with the way round — the script told the second through the
     * binding, after the path has changed (Unreal's tells it before).
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aPathAScriptHoldsIsFoundAgainWhenTheGroundChanges(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 12);
        Vec3 from = at(helper, 4.5, DECK + 1, 5.5);
        Vec3 to = at(helper, 19.5, DECK + 1, 5.5);
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel go = go(model, null);
        NodeModel find = GraphAuthoring.addFunction(
                model, NavigationLibrary.class, "findPathToLocationSynchronously", new Vector2f(300, 0));
        GraphAuthoring.setInputConstant(find, "pathStart", vec(from));
        GraphAuthoring.setInputConstant(find, "pathEnd", vec(to));
        GraphAuthoring.wire(model, go, "next", find, "trigger");
        NodeModel setPath = ESGameTestHelpers.setFrom(model, "path", find, MemberNodes.RESULT, 600, 0);
        GraphAuthoring.wire(model, find, "next", setPath, "trigger");
        NodeModel bind = GraphAuthoring.addNode(model, EsDelegateNodes.BindEvent.class, new Vector2f(900, 0));
        GraphAuthoring.setOption(bind, EsDelegateNodes.EVENT_OPTION, NavigationPath.ON_PATH_UPDATED.id());
        GraphAuthoring.wire(model, find, MemberNodes.RESULT, bind, "target");
        GraphAuthoring.wire(model, setPath, "next", bind, "trigger");
        NodeModel setBound = ESGameTestHelpers.setFrom(model, "bound", bind, "bound", 1200, 0);
        GraphAuthoring.wire(model, bind, "next", setBound, "trigger");
        NodeModel setEvent = ESGameTestHelpers.setFrom(model, "lastEvent", bind, "pathEvent", 1200, 200);
        GraphAuthoring.wire(model, bind, EsDelegateNodes.ON_FIRED, setEvent, "trigger");
        // and what the handler reads off the path, through the path's own nodes
        NodeModel valid = GraphAuthoring.addFunction(model, NavigationPath.class, "isValid", new Vector2f(1500, 400));
        GraphAuthoring.wire(model, find, MemberNodes.RESULT, valid, ScriptTargets.PORT);
        NodeModel setValid = ESGameTestHelpers.setFrom(model, "validWhenTold", valid, MemberNodes.RESULT, 1500, 200);
        GraphAuthoring.wire(model, setEvent, "next", setValid, "trigger");
        NodeModel length =
                GraphAuthoring.addFunction(model, NavigationPath.class, "getPathLength", new Vector2f(1800, 400));
        GraphAuthoring.wire(model, find, MemberNodes.RESULT, length, ScriptTargets.PORT);
        NodeModel setLength = ESGameTestHelpers.setFrom(model, "lengthWhenTold", length, MemberNodes.RESULT, 1800, 200);
        GraphAuthoring.wire(model, setValid, "next", setLength, "trigger");
        Body body = Body.at(helper, 4, 3, model.serializeNBT(Platform.getFrozenRegistry()), true);
        List<NavPathEvent> heard = new ArrayList<>();
        // what a handler reads when told it was found again: the new way, not the old (Unreal's tells it first)
        boolean[] validWhenTold = new boolean[1];
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> {
                    body.script.callCustomScriptEvent(GO);
                    helper.assertTrue(body.var("path") instanceof NavigationPath, "a path: " + body.var("path"));
                    NavigationPath path = (NavigationPath) body.var("path");
                    helper.assertTrue(
                            path.isValid() && !path.isPartial(), "a way all the way: " + path.getDebugString());
                    helper.assertTrue(Boolean.TRUE.equals(body.var("bound")), "Bind Event took the path as its target");
                    path.onPathUpdated().add(update -> {
                        heard.add(update.pathEvent());
                        if (update.pathEvent() == NavPathEvent.UPDATED_DUE_TO_NAVIGATION_CHANGED) {
                            validWhenTold[0] = update.affectedPath().isValid();
                        }
                    });
                    // across the straight way from z 2 to z 8: round its end at z 9 and beyond
                    for (int z = 2; z <= 8; z++) {
                        put(helper, 12, DECK + 1, z, STONE);
                        put(helper, 12, DECK + 2, z, STONE);
                    }
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        heard.contains(NavPathEvent.UPDATED_DUE_TO_NAVIGATION_CHANGED),
                        "not found again yet: " + heard))
                .thenExecute(() -> {
                    NavigationPath path = (NavigationPath) body.var("path");
                    helper.assertTrue(
                            heard.equals(
                                    List.of(NavPathEvent.INVALIDATED, NavPathEvent.UPDATED_DUE_TO_NAVIGATION_CHANGED)),
                            "invalidated, then found again: " + heard);
                    helper.assertTrue(
                            "UPDATED_DUE_TO_NAVIGATION_CHANGED".equals(String.valueOf(body.var("lastEvent"))),
                            "the script was told through its binding: " + body.var("lastEvent"));
                    helper.assertTrue(path.isValid(), "valid again: " + path.getDebugString());
                    helper.assertTrue(validWhenTold[0], "and already so when the handler was told");
                    // the script's handler, last told Updated: read the new way through Is Valid and Get Path Length
                    helper.assertTrue(
                            Boolean.TRUE.equals(body.var("validWhenTold")),
                            "the script's Is Valid said so" + " too: " + body.var("validWhenTold"));
                    helper.assertTrue(
                            body.var("lengthWhenTold") instanceof Double l
                                    && Math.abs(l - path.getPathLength()) < 1.0E-6,
                            "and Get Path Length the new way's: " + body.var("lengthWhenTold") + " for "
                                    + path.getPathLength());
                    // the way itself, not its points as a script's float vectors: where tests stand, those are whole
                    // blocks apart
                    var way = path.path();
                    boolean round = false;
                    for (int i = 0; way != null && i < way.size(); i++) {
                        round |= way.z(i) > helper.absolutePos(BlockPos.ZERO).getZ() + 8.9;
                    }
                    helper.assertTrue(round, "the new way goes round the wall: " + path.pathPoints());
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>A path found to a body is found again when the body moves</b> past its tether — Unreal's goal observation on
     * Find Path to Actor Synchronously: Updated Due To Goal Moved, the new way ending where the body is now.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aPathFoundToABodyIsFoundAgainWhenTheBodyMoves(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 12);
        Body body = Body.at(helper, 4, 5, emptyScript(), true);
        Pig pig = helper.spawnWithNoFreeWill(EntityType.PIG, 16.5f, DECK + 1, 5.5f);
        List<NavPathEvent> heard = new ArrayList<>();
        NavigationPath[] path = new NavigationPath[1];
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> {
                    path[0] = NavigationLibrary.findPathToActorSynchronously(
                            ScriptContext.of(body.script.owner(), body.script, 0f, null),
                            vec(body.entity.position()),
                            pig,
                            0.5f,
                            body.entity,
                            "");
                    helper.assertTrue(path[0] != null && path[0].isValid(), "a path to the pig");
                    path[0].onPathUpdated().add(update -> heard.add(update.pathEvent()));
                    pig.teleportTo(pig.getX(), pig.getY(), pig.getZ() + 4.0);
                })
                .thenWaitUntil(() -> helper.assertTrue(!heard.isEmpty(), "not found again yet"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard.equals(List.of(NavPathEvent.UPDATED_DUE_TO_GOAL_MOVED)),
                            "found again because the goal moved: " + heard);
                    List<Vector3f> points = path[0].pathPoints();
                    Vector3f end = points.get(points.size() - 1);
                    helper.assertTrue(
                            Math.hypot(end.x - pig.getX(), end.z - pig.getZ()) < 1.0,
                            "ending where the pig is now: " + end + " for " + pig.position());
                    pig.discard();
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>Recalculation switched off, a path whose ground changed stays not valid</b> — Invalidated, and nothing more
     * however long it waits; switched on again, it is found again at once.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aPathWithRecalculationOffStaysNotValidWhenTheGroundChanges(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 12);
        Body body = Body.at(helper, 4, 3, emptyScript(), true);
        NavigationPath[] path = new NavigationPath[1];
        List<NavPathEvent> heard = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> {
                    path[0] = NavigationLibrary.findPathToLocationSynchronously(
                            ScriptContext.of(body.script.owner(), body.script, 0f, null),
                            vec(at(helper, 4.5, DECK + 1, 5.5)),
                            vec(at(helper, 19.5, DECK + 1, 5.5)),
                            null,
                            "");
                    helper.assertTrue(path[0].isValid(), "a way all the way: " + path[0].getDebugString());
                    path[0].onPathUpdated().add(update -> heard.add(update.pathEvent()));
                    path[0].enableRecalculationOnInvalidation(NavigationOptionFlag.DISABLE);
                    for (int z = 2; z <= 8; z++) {
                        put(helper, 12, DECK + 1, z, STONE);
                        put(helper, 12, DECK + 2, z, STONE);
                    }
                })
                .thenWaitUntil(() -> helper.assertTrue(!heard.isEmpty(), "not invalidated yet"))
                .thenIdle(30)
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard.equals(List.of(NavPathEvent.INVALIDATED)), "invalidated, and no more: " + heard);
                    helper.assertTrue(
                            !path[0].isValid() && path[0].getDebugString().contains("OUT OF DATE"),
                            "not valid: " + path[0].getDebugString());
                    helper.assertTrue(
                            path[0].recalculateOnInvalidation() == NavigationOptionFlag.DISABLE,
                            "and it says what it was told");
                    path[0].enableRecalculationOnInvalidation(NavigationOptionFlag.ENABLE);
                })
                .thenWaitUntil(() -> helper.assertTrue(heard.size() > 1, "not found again yet"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard.equals(
                                    List.of(NavPathEvent.INVALIDATED, NavPathEvent.UPDATED_DUE_TO_NAVIGATION_CHANGED)),
                            "switched on, found again: " + heard);
                    helper.assertTrue(path[0].isValid(), "valid again: " + path[0].getDebugString());
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>A path found again with no way left says RePath Failed</b>, and stays not valid: the ground at its start dug
     * out from under it — found again from where it started, there is nowhere to start from.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aPathFoundAgainWithNoWayLeftSaysRePathFailed(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 12);
        Body body = Body.at(helper, 4, 10, emptyScript(), true);
        NavigationPath[] path = new NavigationPath[1];
        List<NavPathEvent> heard = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> {
                    path[0] = NavigationLibrary.findPathToLocationSynchronously(
                            ScriptContext.of(body.script.owner(), body.script, 0f, null),
                            vec(at(helper, 10.5, DECK + 1, 4.5)),
                            vec(at(helper, 19.5, DECK + 1, 4.5)),
                            null,
                            "");
                    helper.assertTrue(path[0].isValid(), "a way all the way: " + path[0].getDebugString());
                    path[0].onPathUpdated().add(update -> heard.add(update.pathEvent()));
                    // the deck round where it starts, gone: nothing to stand on there
                    for (int x = 8; x <= 13; x++) {
                        for (int z = 2; z <= 7; z++) {
                            put(helper, x, DECK, z, Blocks.AIR.defaultBlockState());
                        }
                    }
                })
                .thenWaitUntil(() -> helper.assertTrue(heard.size() > 1, "not found again yet: " + heard))
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard.equals(List.of(NavPathEvent.INVALIDATED, NavPathEvent.RE_PATH_FAILED)),
                            "invalidated, then no way: " + heard);
                    helper.assertTrue(!path[0].isValid(), "not valid: " + path[0].getDebugString());
                    body.entity.discard();
                })
                .thenSucceed();
    }

    // ---- the nav mover, the invoker, the path being followed ----

    /**
     * <b>A script sets what the nav mover can do, and steers it</b>: Set Capability takes swimming away and Has
     * Capability says so; Request Direct Move, asked every tick, walks the body with no path to follow, at the speed
     * asked; Request Path Move pushes it at full speed however short the push, as Unreal's Mover takes only its way.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aScriptSetsWhatTheNavMoverCanDoAndSteersIt(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 8);
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel go = go(model, null);
        NodeModel set =
                GraphAuthoring.addFunction(model, NavMoverComponent.class, "setCapability", new Vector2f(300, 0));
        GraphAuthoring.setInputConstant(set, "capability", NavCapabilities.SWIM.id());
        GraphAuthoring.setInputConstant(set, "can", false);
        GraphAuthoring.wire(model, go, "next", set, "trigger");
        NodeModel has =
                GraphAuthoring.addFunction(model, NavMoverComponent.class, "hasCapability", new Vector2f(600, 200));
        GraphAuthoring.setInputConstant(has, "capability", NavCapabilities.SWIM.id());
        NodeModel setHas = ESGameTestHelpers.setFrom(model, "swims", has, MemberNodes.RESULT, 600, 0);
        GraphAuthoring.wire(model, set, "next", setHas, "trigger");
        // asked by the test every tick it steers: along +x at 3 blocks a second, or pushed a tenth of the way along +x
        NodeModel direct = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 400));
        GraphAuthoring.setOption(direct, "name", "direct");
        NodeModel steer =
                GraphAuthoring.addFunction(model, NavMoverComponent.class, "requestDirectMove", new Vector2f(300, 400));
        GraphAuthoring.setInputConstant(steer, "moveVelocity", new Vector3f(3f, 0f, 0f));
        GraphAuthoring.wire(model, direct, "next", steer, "trigger");
        NodeModel pathMove = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 600));
        GraphAuthoring.setOption(pathMove, "name", "path");
        NodeModel push =
                GraphAuthoring.addFunction(model, NavMoverComponent.class, "requestPathMove", new Vector2f(300, 600));
        GraphAuthoring.setInputConstant(push, "moveInput", new Vector3f(0.1f, 0f, 0f));
        GraphAuthoring.wire(model, pathMove, "next", push, "trigger");
        Body body = Body.at(helper, 4, 5, model.serializeNBT(Platform.getFrozenRegistry()), true);
        double[] startX = new double[1];
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> {
                    helper.assertTrue(body.mover.hasCapability(NavCapabilities.SWIM), "it swims to begin with");
                    body.script.callCustomScriptEvent(GO);
                    helper.assertTrue(
                            Boolean.FALSE.equals(body.var("swims")), "Has Capability: no more: " + body.var("swims"));
                    helper.assertTrue(!body.mover.hasCapability(NavCapabilities.SWIM), "and the nav mover agrees");
                    startX[0] = body.entity.getX();
                })
                .thenExecuteFor(20, () -> body.script.callCustomScriptEvent("direct"))
                .thenExecute(() -> {
                    double went = body.entity.getX() - startX[0];
                    helper.assertTrue(
                            went > 1.5 && went < 3.5,
                            "steered along x at 3 a second by its script: " + went + " in a second");
                    startX[0] = body.entity.getX();
                })
                .thenExecuteFor(20, () -> body.script.callCustomScriptEvent("path"))
                .thenExecute(() -> {
                    // a tenth of full speed would be under half a block
                    double went = body.entity.getX() - startX[0];
                    helper.assertTrue(went > 2.0, "pushed at full speed: " + went + " in a second");
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>Stop Active Movement from a script ends the move</b> — Unreal's, on the nav movement: Aborted, with Movement
     * Stop — and the body stops.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void stopActiveMovementFromAScriptEndsTheMove(GameTestHelper helper) {
        deck(helper, 2, 2, 28, 8);
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        moveTo(model, GO, at(helper, 26.5, DECK + 1, 5.5), "", 0);
        NodeModel stop = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 600));
        GraphAuthoring.setOption(stop, "name", "stop");
        NodeModel stopMoving = GraphAuthoring.addFunction(
                model, NavMoverComponent.class, "stopActiveMovement", new Vector2f(300, 600));
        GraphAuthoring.wire(model, stop, "next", stopMoving, "trigger");
        Body body = Body.at(helper, 4, 5, model.serializeNBT(Platform.getFrozenRegistry()), true);
        double[] stoppedAt = new double[1];
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> body.script.callCustomScriptEvent(GO))
                .thenWaitUntil(() -> helper.assertTrue(
                        body.following.status() == PathFollowingStatus.MOVING
                                && body.entity.getX()
                                        > helper.absolutePos(BlockPos.ZERO).getX() + 6,
                        "not under way yet"))
                .thenExecute(() -> {
                    body.script.callCustomScriptEvent("stop");
                    helper.assertTrue(
                            "ABORTED".equals(String.valueOf(body.var("fail"))),
                            "On Fail with Aborted: " + body.var("fail") + " / " + body.var("success"));
                    PathFollowingResult result = body.following.lastResult();
                    helper.assertTrue(
                            result != null && result.has(PathFollowingResult.MOVEMENT_STOP),
                            "with Movement Stop: " + result);
                    helper.assertTrue(body.following.status() == PathFollowingStatus.IDLE, "the move is over");
                    stoppedAt[0] = body.entity.getX();
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    // walking on, it would be two blocks further by now
                    helper.assertTrue(
                            Math.abs(body.entity.getX() - stoppedAt[0]) < 0.3,
                            "and the body stopped: from " + stoppedAt[0] + " to " + body.entity.getX());
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>Get Current Path is the way being followed</b>, as it is now: its points, which stretch is walked, and the
     * point the next jump starts from.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void getCurrentPathIsTheWayBeingFollowed(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 8);
        // a row a block high across the whole deck at x 14: jumped onto, and dropped off
        for (int z = 2; z <= 8; z++) {
            put(helper, 14, DECK + 1, z, STONE);
        }
        Body body = Body.at(helper, 4, 5, aiMoveToScript(at(helper, 18.5, DECK + 1, 5.5), null), true);
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> {
                    body.script.callCustomScriptEvent(GO);
                    // its path found on a worker, a tick on at the soonest
                    helper.assertTrue(
                            body.following.status() == PathFollowingStatus.WAITING,
                            "waiting for its path: " + body.following.status());
                    helper.assertTrue(
                            AIHelperLibrary.getCurrentPath(body.ai) == null
                                    && AIHelperLibrary.getCurrentPathPoints(body.ai)
                                            .isEmpty()
                                    && AIHelperLibrary.getCurrentPathIndex(body.ai) == -1,
                            "none while it waits");
                })
                .thenWaitUntil(() ->
                        helper.assertTrue(body.following.status() == PathFollowingStatus.MOVING, "not moving yet"))
                .thenExecute(() -> {
                    NavigationPath current = AIHelperLibrary.getCurrentPath(body.ai);
                    helper.assertTrue(current != null && current.isValid(), "the way being followed");
                    // every way here is straightened: Unreal's stub says false (§5.11 deviation 4)
                    helper.assertTrue(current.isStringPulled(), "and says it is string-pulled");
                    List<Vector3f> points = AIHelperLibrary.getCurrentPathPoints(body.ai);
                    helper.assertTrue(
                            points.size() >= 2 && points.equals(current.pathPoints()),
                            "its points, the same: " + points);
                    int index = AIHelperLibrary.getCurrentPathIndex(body.ai);
                    helper.assertTrue(index >= 0 && index < points.size() - 1, "the stretch walked: " + index);
                    int jump = AIHelperLibrary.getNextNavLinkIndex(body.ai);
                    helper.assertTrue(
                            jump >= index
                                    && jump < points.size() - 1
                                    && points.get(jump + 1).y > points.get(jump).y + 0.5f,
                            "the next jump starts there: " + jump + " of " + points);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        body.var("success") != null || body.var("fail") != null, "the move has not ended"))
                .thenExecute(() -> {
                    helper.assertTrue(AIHelperLibrary.getCurrentPath(body.ai) == null, "none once it has ended");
                    helper.assertTrue(AIHelperLibrary.getCurrentPathIndex(body.ai) == -1, "and its index is -1, not 0");
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>Get Current Path shares the move's path</b>, as Unreal's: a wall put across it, the move finds its way
     * again and the path held is told — Invalidated, then Updated Due To Navigation Changed — and is that way; once the
     * move is over it is the script's own, the way it last was, still valid (a copy once went stale).
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 500)
    @PrefixGameTestTemplate(false)
    public static void getCurrentPathIsFoundAgainAsTheMoveFindsItsWayAgain(GameTestHelper helper) {
        deck(helper, 2, 2, 24, 12);
        Body body = Body.at(helper, 4, 5, aiMoveToScript(at(helper, 21.5, DECK + 1, 5.5), null), true);
        NavigationPath[] current = new NavigationPath[1];
        List<NavPathEvent> heard = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> body.script.callCustomScriptEvent(GO))
                .thenWaitUntil(() -> helper.assertTrue(
                        body.following.status() == PathFollowingStatus.MOVING && body.following.isFollowingOwnPath(),
                        "not under way yet"))
                .thenExecute(() -> {
                    current[0] = AIHelperLibrary.getCurrentPath(body.ai);
                    helper.assertTrue(
                            current[0] != null && current[0].isShared() && current[0].path() == body.following.path(),
                            "the move's own path");
                    current[0].onPathUpdated().add(update -> heard.add(update.pathEvent()));
                    // across the straight way ahead, from z 2 to z 8: round its end at z 9 and beyond
                    for (int z = 2; z <= 8; z++) {
                        put(helper, 15, DECK + 1, z, STONE);
                        put(helper, 15, DECK + 2, z, STONE);
                    }
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        heard.contains(NavPathEvent.UPDATED_DUE_TO_NAVIGATION_CHANGED),
                        "not found again yet: " + heard))
                .thenExecute(() -> {
                    helper.assertTrue(heard.indexOf(NavPathEvent.INVALIDATED) == 0, "invalidated first: " + heard);
                    helper.assertTrue(
                            current[0].path() == body.following.path() && current[0].isValid(),
                            "the way found again is the one held, and valid");
                    var way = current[0].path();
                    boolean round = false;
                    for (int i = 0; way != null && i < way.size(); i++) {
                        round |= way.z(i) > helper.absolutePos(BlockPos.ZERO).getZ() + 8.9;
                    }
                    helper.assertTrue(round, "round the wall: " + current[0].pathPoints());
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        body.var("success") != null || body.var("fail") != null, "the move has not ended"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            "SUCCESS".equals(String.valueOf(body.var("success"))),
                            "it got there: " + body.var("success") + " / " + body.var("fail"));
                    helper.assertTrue(
                            !current[0].isShared() && current[0].path() != null && current[0].isValid(),
                            "the path held is its own now, the way it last was: " + current[0].getDebugString());
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>Recalculation switched off on Get Current Path's path is switched off for the move</b>, as Unreal's shares it:
     * the ground under the way changed, the path says Invalidated and the move ends Aborted, its path not valid — as
     * Unreal's path following ends a move whose path is not valid and not to be found again.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void recalculationSwitchedOffOnTheCurrentPathEndsTheMoveWhenItsGroundChanges(GameTestHelper helper) {
        deck(helper, 2, 2, 24, 12);
        Body body = Body.at(helper, 4, 5, aiMoveToScript(at(helper, 21.5, DECK + 1, 5.5), null), true);
        NavigationPath[] current = new NavigationPath[1];
        List<NavPathEvent> heard = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> body.script.callCustomScriptEvent(GO))
                .thenWaitUntil(() -> helper.assertTrue(
                        body.following.status() == PathFollowingStatus.MOVING && body.following.isFollowingOwnPath(),
                        "not under way yet"))
                .thenExecute(() -> {
                    current[0] = AIHelperLibrary.getCurrentPath(body.ai);
                    helper.assertTrue(current[0] != null, "the move's path");
                    current[0].onPathUpdated().add(update -> heard.add(update.pathEvent()));
                    current[0].enableRecalculationOnInvalidation(NavigationOptionFlag.DISABLE);
                    helper.assertTrue(!body.following.recalculatesOnInvalidation(), "the move's switched off too");
                    for (int z = 2; z <= 8; z++) {
                        put(helper, 15, DECK + 1, z, STONE);
                        put(helper, 15, DECK + 2, z, STONE);
                    }
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        body.var("fail") != null || body.var("success") != null, "the move has not ended"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            "ABORTED".equals(String.valueOf(body.var("fail"))),
                            "On Fail with Aborted: " + body.var("fail") + " / " + body.var("success"));
                    PathFollowingResult result = body.following.lastResult();
                    helper.assertTrue(
                            result != null && result.has(PathFollowingResult.INVALID_PATH),
                            "its path not valid: " + result);
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard.equals(List.of(NavPathEvent.INVALIDATED)),
                            "told it was invalidated, " + "and no more: " + heard);
                    helper.assertTrue(
                            !current[0].isValid() && !current[0].isShared(),
                            "not valid, and its own: " + current[0].getDebugString());
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>A nav invoker has navigation built round its body</b>, a body that follows no path. Switching it off is not
     * covered here.
     *
     * <p>Its own batch: what is tracked is the level's, and another test's walker builds round itself too.
     */
    @GameTest(template = "nav_area", batch = "ai_nodes_invoker", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aNavInvokerHasNavigationBuiltRoundItsBody(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 8);
        StudioLivingEntity entity = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(4, DECK + 1, 5));
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        long key = sectionKey(entity.blockPosition());
        helper.assertTrue(!system.isTracked(key), "nothing builds here before");
        MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("Invoker");
            root.addComponent(new CharacterMovementComponent());
            NavInvokerComponent invoker = new NavInvokerComponent();
            invoker.setGenerationRadii(16f, 24f);
            root.addComponent(invoker);
            return root;
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(system.section(key) != null, "not built round it yet"))
                .thenExecute(entity::discard)
                .thenSucceed();
    }

    /**
     * <b>Register Navigation Invoker has navigation built round a body</b> — a pig, nothing of its own that builds —
     * and Unregister lets it go again; registered again and then gone without a word, it is forgotten at the next look
     * at the range, and let go of (forgetting it once threw, and took the server down).
     *
     * <p>Its own batch, as the one above.
     */
    @GameTest(template = "nav_area", batch = "ai_nodes_invoker_script", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aRegisteredInvokerHasNavigationBuiltRoundTheBodyUntilUnregisteredOrGone(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 8);
        Pig pig = helper.spawnWithNoFreeWill(EntityType.PIG, 4.5f, DECK + 1, 5.5f);
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        long key = sectionKey(pig.blockPosition());
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(!system.isTracked(key), "nothing builds here before");
                    NavigationLibrary.registerNavigationInvoker(pig, 16f, 24f);
                })
                .thenWaitUntil(() -> helper.assertTrue(system.section(key) != null, "not built round it yet"))
                .thenExecute(() -> NavigationLibrary.unregisterNavigationInvoker(pig))
                .thenWaitUntil(() -> helper.assertTrue(!system.isTracked(key), "still kept round it"))
                .thenExecute(() -> NavigationLibrary.registerNavigationInvoker(pig, 16f, 24f))
                .thenWaitUntil(() -> helper.assertTrue(system.section(key) != null, "not built round it again"))
                .thenExecute(pig::discard)
                .thenWaitUntil(() -> helper.assertTrue(!system.isTracked(key), "still kept round a body gone"))
                .thenSucceed();
    }

    /**
     * <b>A body's own nav invoker and a script's registration of it are kept apart</b>: unregistering the script's
     * leaves the component's building round it (Unreal keys both by the actor, and one would take the other away —
     * doc 50 §5.11 deviation 11).
     *
     * <p>Its own batch, as the ones above.
     */
    @GameTest(template = "nav_area", batch = "ai_nodes_invoker_both", timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void unregisteringABodyLeavesItsOwnNavInvokerBuilding(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 8);
        StudioLivingEntity entity = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(4, DECK + 1, 5));
        NavigationSystem system = NavigationSystem.of(helper.getLevel());
        long key = sectionKey(entity.blockPosition());
        MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("Invoker");
            root.addComponent(new CharacterMovementComponent());
            NavInvokerComponent invoker = new NavInvokerComponent();
            invoker.setGenerationRadii(16f, 24f);
            root.addComponent(invoker);
            return root;
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(system.section(key) != null, "not built round it yet"))
                .thenExecute(() -> {
                    NavigationLibrary.registerNavigationInvoker(entity, 16f, 24f);
                    NavigationLibrary.unregisterNavigationInvoker(entity);
                })
                // two looks at the range, a second apart: had the component's gone with the script's, it would be
                .thenIdle(50)
                .thenExecute(() -> {
                    helper.assertTrue(
                            system.isTracked(key) && system.section(key) != null,
                            "its own nav invoker still builds round it");
                    entity.discard();
                })
                .thenSucceed();
    }

    // ---- the path being followed: edge cases ----

    /**
     * <b>Get Current Path's path, out of date when its move ends, is found again by itself</b> — as Unreal's, whose
     * finding again is the path's: the move stopped the tick it was told its ground changed, before its follower's
     * search could answer (it once stayed not valid for good). And one asked for after it was told (it never hears
     * that it was) the same.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void getCurrentPathOutOfDateWhenItsMoveEndsIsFoundAgainByItself(GameTestHelper helper) {
        deck(helper, 2, 2, 24, 12);
        Body body = Body.at(helper, 4, 5, emptyScript(), true);
        NavigationPath[] current = new NavigationPath[1];
        NavigationPath[] late = new NavigationPath[1];
        List<NavPathEvent> heard = new ArrayList<>();
        List<NavPathEvent> heardLate = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> helper.assertTrue(
                        body.ai.moveToLocation(at(helper, 21.5, DECK + 1, 5.5)).isSuccessful(), "a move made"))
                .thenWaitUntil(() -> helper.assertTrue(
                        body.following.status() == PathFollowingStatus.MOVING && body.following.isFollowingOwnPath(),
                        "not under way yet"))
                .thenExecute(() -> {
                    current[0] = AIHelperLibrary.getCurrentPath(body.ai);
                    helper.assertTrue(current[0] != null && current[0].isValid(), "the move's path");
                    current[0].onPathUpdated().add(update -> heard.add(update.pathEvent()));
                    for (int z = 2; z <= 8; z++) {
                        put(helper, 15, DECK + 1, z, STONE);
                        put(helper, 15, DECK + 2, z, STONE);
                    }
                })
                .thenWaitUntil(() -> helper.assertTrue(!current[0].isValid(), "not told its ground changed yet"))
                .thenExecute(() -> {
                    // told, and its follower's search out: one more asked for now, then the move ends
                    late[0] = AIHelperLibrary.getCurrentPath(body.ai);
                    helper.assertTrue(late[0] != null && !late[0].isValid(), "the same way, out of date");
                    late[0].onPathUpdated().add(update -> heardLate.add(update.pathEvent()));
                    body.ai.stopMovement();
                    helper.assertTrue(!current[0].isShared() && !late[0].isShared(), "their own now");
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        heard.contains(NavPathEvent.UPDATED_DUE_TO_NAVIGATION_CHANGED)
                                && heardLate.contains(NavPathEvent.UPDATED_DUE_TO_NAVIGATION_CHANGED),
                        "not both found again yet: " + heard + " / " + heardLate))
                .thenExecute(() -> {
                    helper.assertTrue(
                            current[0].isValid() && late[0].isValid(),
                            "valid again: " + current[0].getDebugString() + " / " + late[0].getDebugString());
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>Request Direct Move asking next to nothing is no request</b> — Unreal's, under a hundredth of a centimetre a
     * second: asked every tick of a move, path following steers on and the body gets there.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void requestDirectMoveOfNextToNothingTakesNothingFromPathFollowing(GameTestHelper helper) {
        deck(helper, 2, 2, 24, 8);
        Body body = Body.at(helper, 4, 5, emptyScript(), true);
        Vec3 goal = at(helper, 20.5, DECK + 1, 5.5);
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(
                        () -> helper.assertTrue(body.ai.moveToLocation(goal).isSuccessful(), "a move made"))
                .thenWaitUntil(() -> {
                    body.mover.requestDirectMove(new Vector3f(5.0E-5f, 0f, 0f));
                    helper.assertTrue(body.following.status() == PathFollowingStatus.IDLE, "still on its way");
                })
                .thenExecute(() -> {
                    PathFollowingResult result = body.following.lastResult();
                    helper.assertTrue(result != null && result.isSuccess(), "it got there: " + result);
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>A path to a body that is gone is still found again when the ground changes</b> — to where that body was when
     * it was last found, as Unreal's query keeps its end (it once was not found again at all).
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 300)
    @PrefixGameTestTemplate(false)
    public static void aPathToABodyThatIsGoneIsStillFoundAgainWhenTheGroundChanges(GameTestHelper helper) {
        deck(helper, 2, 2, 22, 12);
        Body body = Body.at(helper, 4, 5, emptyScript(), true);
        Pig pig = helper.spawnWithNoFreeWill(EntityType.PIG, 18.5f, DECK + 1, 5.5f);
        List<NavPathEvent> heard = new ArrayList<>();
        NavigationPath[] path = new NavigationPath[1];
        Vec3[] was = new Vec3[1];
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> {
                    path[0] = NavigationLibrary.findPathToActorSynchronously(
                            ScriptContext.of(body.script.owner(), body.script, 0f, null),
                            vec(body.entity.position()),
                            pig,
                            0.5f,
                            body.entity,
                            "");
                    helper.assertTrue(path[0] != null && path[0].isValid(), "a path to the pig");
                    path[0].onPathUpdated().add(update -> heard.add(update.pathEvent()));
                    was[0] = pig.position();
                    pig.discard();
                    for (int z = 2; z <= 8; z++) {
                        put(helper, 12, DECK + 1, z, STONE);
                        put(helper, 12, DECK + 2, z, STONE);
                    }
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        heard.contains(NavPathEvent.UPDATED_DUE_TO_NAVIGATION_CHANGED)
                                || heard.contains(NavPathEvent.RE_PATH_FAILED),
                        "not found again yet: " + heard))
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard.contains(NavPathEvent.UPDATED_DUE_TO_NAVIGATION_CHANGED), "found again: " + heard);
                    var way = path[0].path();
                    int last = way.size() - 1;
                    helper.assertTrue(
                            Math.hypot(way.x(last) - was[0].x, way.z(last) - was[0].z) < 1.0,
                            "to where the pig was: " + way.x(last) + ", " + way.z(last) + " for " + was[0]);
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>Set Move Block Detection takes hold of the move under way</b> — Unreal's {@code SetBlockDetectionState}: a body
     * held still (a script asks it for next to no speed every tick) is not ended Blocked with detection switched off,
     * however long; switched on again, it is, from fresh samples. Through the controller and the move under way: only
     * the follower's half was once tested.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void setMoveBlockDetectionTakesHoldOfTheMoveUnderWay(GameTestHelper helper) {
        deck(helper, 2, 2, 24, 8);
        Body body = Body.at(helper, 4, 5, emptyScript(), true);
        Runnable hold = () -> body.mover.requestDirectMove(new Vector3f(0.001f, 0f, 0f));
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> {
                    helper.assertTrue(
                            body.ai
                                    .moveToLocation(at(helper, 21.5, DECK + 1, 5.5))
                                    .isSuccessful(),
                            "a move made");
                    body.ai.setMoveBlockDetection(false);
                })
                // held still, detection off: twice the time it would take to be judged stuck
                .thenExecuteFor(200, hold)
                .thenExecute(() -> helper.assertTrue(
                        body.following.status() != PathFollowingStatus.IDLE,
                        "not ended while detection was off: " + body.following.lastResult()))
                .thenExecute(() -> body.ai.setMoveBlockDetection(true))
                .thenWaitUntil(() -> {
                    hold.run();
                    helper.assertTrue(body.following.status() == PathFollowingStatus.IDLE, "not judged stuck yet");
                })
                .thenExecute(() -> {
                    PathFollowingResult result = body.following.lastResult();
                    helper.assertTrue(
                            result != null && result.code() == PathFollowingResult.Code.BLOCKED,
                            "ended Blocked: " + result);
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>Get Current Path's path is told Custom when the body is found a way again for having left it</b> — knocked a
     * few blocks aside part way (doc 50 §5.11 deviation 10).
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void getCurrentPathIsToldCustomWhenTheBodyIsKnockedOffItsWay(GameTestHelper helper) {
        deck(helper, 2, 2, 24, 12);
        Body body = Body.at(helper, 4, 5, emptyScript(), true);
        NavigationPath[] current = new NavigationPath[1];
        List<NavPathEvent> heard = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> helper.assertTrue(
                        body.ai.moveToLocation(at(helper, 21.5, DECK + 1, 5.5)).isSuccessful(), "a move made"))
                .thenWaitUntil(() -> helper.assertTrue(
                        body.following.status() == PathFollowingStatus.MOVING
                                && body.following.isFollowingOwnPath()
                                && body.entity.getX()
                                        > helper.absolutePos(BlockPos.ZERO).getX() + 7,
                        "not under way yet"))
                .thenExecute(() -> {
                    current[0] = AIHelperLibrary.getCurrentPath(body.ai);
                    helper.assertTrue(current[0] != null, "the move's path");
                    current[0].onPathUpdated().add(update -> heard.add(update.pathEvent()));
                    body.entity.teleportTo(body.entity.getX(), body.entity.getY(), body.entity.getZ() + 4.0);
                })
                .thenWaitUntil(() -> helper.assertTrue(!heard.isEmpty(), "not found a way again yet"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            heard.getFirst() == NavPathEvent.CUSTOM, "Custom, for a reason of its own: " + heard);
                    helper.assertTrue(current[0].path() == body.following.path(), "the new way, shared");
                    body.entity.discard();
                })
                .thenSucceed();
    }

    /**
     * <b>Request Path Move is a push, not a velocity</b>: while path following steers, a push every tick — back the
     * way it came, and nothing at all — is not taken, as Unreal's Mover takes a velocity over an intent; the body goes
     * on and gets there (a push once took over the move, and nothing stopped the body dead).
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void requestPathMoveTakesNothingFromPathFollowing(GameTestHelper helper) {
        deck(helper, 2, 2, 24, 8);
        Body body = Body.at(helper, 4, 5, emptyScript(), true);
        Vec3 goal = at(helper, 20.5, DECK + 1, 5.5);
        int[] ticks = new int[1];
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(
                        () -> helper.assertTrue(body.ai.moveToLocation(goal).isSuccessful(), "a move made"))
                .thenWaitUntil(() -> {
                    ticks[0]++;
                    body.mover.requestPathMove(ticks[0] % 2 == 0 ? new Vector3f(-1f, 0f, 0f) : new Vector3f());
                    helper.assertTrue(body.following.status() == PathFollowingStatus.IDLE, "still on its way");
                })
                .thenExecute(() -> {
                    PathFollowingResult result = body.following.lastResult();
                    helper.assertTrue(result != null && result.isSuccess(), "it got there: " + result);
                    helper.assertTrue(
                            Math.hypot(body.entity.getX() - goal.x, body.entity.getZ() - goal.z) < 0.6,
                            "there: " + body.entity.position());
                    body.entity.discard();
                })
                .thenSucceed();
    }

    // ---- a placed scene's anchors ----

    /**
     * <b>A script puts a scene in, walks to its anchor, brings in what it kept, and lets the record go</b> (doc 65
     * §10.26): Place Scene, all but its air, over the deck → On Placed → Spawn Scene Objects tagged {@code wave} → AI
     * MoveTo where Get Scene Anchor finds {@code goal} → On Success; then, handed the placement, Release Scene
     * Placement. The anchor faces west, and its Rotation is the level's turn that faces west — as Get World Rotation
     * gives an entity's, which is Minecraft's yaw the other way round. A scene that is not there says On Failed.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aScriptWalksToAPlacedScenesAnchor(GameTestHelper helper) {
        deck(helper, 2, 2, 26, 8);
        ResourceLocation scene = anchorScene(helper);
        BlockPos corner = helper.absolutePos(new BlockPos(20, DECK + 1, 2));
        Vec3 goal = at(helper, 21.5, DECK + 1, 3.5);
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel go = go(model, null);
        NodeModel missing = GraphAuthoring.addFunction(model, PlaceSceneTask.class, "placeScene", new Vector2f(300, 0));
        GraphAuthoring.setInputConstant(missing, "scene", "estest:no_such_scene");
        GraphAuthoring.wire(model, go, "next", missing, "trigger");
        // true written as Not(false): Set Var's value takes no constant of its own
        NodeModel yes = GraphAuthoring.addNode(model, NotNode.class, new Vector2f(600, -400));
        GraphAuthoring.setInputConstant(yes, "in", false);
        NodeModel failed = GraphAuthoring.addNode(model, SetVarNode.class, new Vector2f(600, -200));
        GraphAuthoring.setOption(failed, "varName", "failed");
        GraphAuthoring.wire(model, yes, "out", failed, "value");
        GraphAuthoring.wire(model, missing, "onFailed", failed, "trigger");
        NodeModel place = GraphAuthoring.addFunction(model, PlaceSceneTask.class, "placeScene", new Vector2f(600, 0));
        GraphAuthoring.setInputConstant(place, "scene", scene.toString());
        GraphAuthoring.setInputConstant(place, "location", new Vector3f(corner.getX(), corner.getY(), corner.getZ()));
        GraphAuthoring.setInputConstant(place, "blocks", ScenePlacing.BlockMode.SKIP_AIR);
        GraphAuthoring.wire(model, missing, "next", place, "trigger");
        NodeModel placed = ESGameTestHelpers.setFrom(model, "placement", place, "placement", 900, 0);
        GraphAuthoring.wire(model, place, "onPlaced", placed, "trigger");
        NodeModel spawn = GraphAuthoring.addFunction(
                model, ScenePlacementLibrary.class, "spawnSceneObjects", new Vector2f(1200, 0));
        GraphAuthoring.wire(model, place, "placement", spawn, "placement");
        GraphAuthoring.setInputConstant(spawn, "tag", "wave");
        GraphAuthoring.wire(model, placed, "next", spawn, "trigger");
        NodeModel spawned = ESGameTestHelpers.setFrom(model, "spawned", spawn, MemberNodes.RESULT, 1500, 0);
        GraphAuthoring.wire(model, spawn, "next", spawned, "trigger");
        NodeModel anchor = GraphAuthoring.addFunction(
                model, ScenePlacementLibrary.class, "getSceneAnchor", new Vector2f(1500, 300));
        GraphAuthoring.wire(model, place, "placement", anchor, "placement");
        GraphAuthoring.setInputConstant(anchor, "name", "goal");
        NodeModel facing = ESGameTestHelpers.setFrom(model, "anchorRotation", anchor, "rotation", 1800, 300);
        GraphAuthoring.wire(model, spawned, "next", facing, "trigger");
        NodeModel move = GraphAuthoring.addFunction(model, AIMoveToTask.class, "aiMoveTo", new Vector2f(1800, 0));
        GraphAuthoring.wire(model, anchor, "location", move, "destination");
        GraphAuthoring.wire(model, facing, "next", move, "trigger");
        GraphAuthoring.wire(
                model,
                move,
                "onSuccess",
                ESGameTestHelpers.setFrom(model, "success", move, "movementResult", 2100, 0),
                "trigger");
        GraphAuthoring.wire(
                model,
                move,
                "onFail",
                ESGameTestHelpers.setFrom(model, "fail", move, "movementResult", 2100, 200),
                "trigger");
        // done(placement) → Release Scene Placement → released: the placement carried as a script carries it
        NodeModel done = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 800));
        GraphAuthoring.setOption(done, "name", "done");
        GraphAuthoring.setOption(
                done,
                EventParams.OPTION,
                EventParams.write(List.of(new EventParams.Param("placement", EsScriptTypeHandles.SCENE_PLACEMENT))));
        NodeModel release = GraphAuthoring.addFunction(
                model, ScenePlacementLibrary.class, "releaseScenePlacement", new Vector2f(300, 800));
        GraphAuthoring.wire(model, done, EventParams.portId(0), release, "placement");
        GraphAuthoring.wire(model, done, "next", release, "trigger");
        NodeModel released = ESGameTestHelpers.setFrom(model, "released", release, MemberNodes.RESULT, 600, 800);
        GraphAuthoring.wire(model, release, "next", released, "trigger");
        Body body = Body.at(helper, 4, 5, model.serializeNBT(Platform.getFrozenRegistry()), true);
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> {
                    body.script.callCustomScriptEvent(GO);
                    helper.assertTrue(Boolean.TRUE.equals(body.var("failed")), "no such scene: On Failed");
                })
                .thenWaitUntil(() ->
                        helper.assertTrue(body.var("success") != null || body.var("fail") != null, "not there yet"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            "SUCCESS".equals(String.valueOf(body.var("success"))),
                            "it walked to the anchor: " + body.var("success") + " / " + body.var("fail"));
                    // near enough as AI MoveTo has it: Stop On Overlap counts the body's own radius in
                    helper.assertTrue(
                            body.entity.position().distanceTo(goal) < 1.5,
                            "at the anchor: " + body.entity.position() + ", not " + goal);
                    helper.assertTrue(
                            body.var("anchorRotation") instanceof Vector3f rotation
                                    && Math.abs(rotation.y() + 90f) < 1e-3f
                                    && Math.abs(rotation.x()) < 1e-3f,
                            "the anchor's rotation, the level's turn: " + body.var("anchorRotation"));
                    Vector3f forward = ESTransform.fromDegrees((Vector3f) body.var("anchorRotation"))
                            .transform(new Vector3f(0f, 0f, 1f));
                    helper.assertTrue(
                            forward.distance(new Vector3f(-1f, 0f, 0f)) < 1e-3f,
                            "turned by it, forward faces west, as the anchor does: " + forward);
                    ScenePlacement placement = body.var("placement") instanceof ScenePlacement handed ? handed : null;
                    helper.assertTrue(
                            placement != null
                                    && placement.recorded()
                                    && ScenePlacements.of(helper.getLevel())
                                                    .get(placement.id())
                                                    .orElse(null)
                                            == placement,
                            "the placement handed over, kept: " + body.var("placement"));
                    helper.assertTrue(
                            body.var("spawned") instanceof List<?> list
                                    && list.size() == 1
                                    && list.getFirst() instanceof Pig pig
                                    && ScenePlacements.of(helper.getLevel())
                                                    .placementOf(pig)
                                                    .orElse(null)
                                            == placement,
                            "the pig kept for later brought in, one of the placement's: " + body.var("spawned"));
                    helper.assertTrue(placement.later().isEmpty(), "and kept no more");
                    body.script.callCustomScriptEvent("done", placement);
                    helper.assertTrue(Boolean.TRUE.equals(body.var("released")), "released");
                    helper.assertTrue(
                            !placement.recorded()
                                    && ScenePlacements.of(helper.getLevel())
                                            .get(placement.id())
                                            .isEmpty(),
                            "the record let go of");
                    body.entity.discard();
                    if (body.var("spawned") instanceof List<?> list) {
                        list.forEach(entity -> ((Entity) entity).discard());
                    }
                    deleteScene(scene);
                })
                .thenSucceed();
    }

    /**
     * <b>A script puts a scene in keeping no record, over what it clears, standing in it itself</b> (doc 65 §10.27,
     * §10.28): Place Scene, Clear Entities on and Keep Record off, where a cow stands and the script's own body does →
     * On Placed with the placement all the same — its info says it keeps no record, its anchor is read, the pig it kept
     * for later is brought in from it — and Release Scene Placement has nothing to let go of. The cow is gone, the body
     * stays: cleared, it would have taken the wait with it, and On Placed with it. The placement is in no lookup of the
     * level's.
     */
    @GameTest(template = "nav_area", batch = BATCH, timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aScriptPlacesASceneKeepingNoRecord(GameTestHelper helper) {
        deck(helper, 2, 2, 26, 8);
        ResourceLocation scene = anchorScene(helper);
        BlockPos corner = helper.absolutePos(new BlockPos(20, DECK + 1, 2));
        Vec3 goal = at(helper, 21.5, DECK + 1, 3.5);
        Cow cow = helper.spawn(EntityType.COW, new Vec3(20.5, DECK + 1, 2.5));
        cow.setNoAi(true);
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel go = go(model, null);
        NodeModel place = GraphAuthoring.addFunction(model, PlaceSceneTask.class, "placeScene", new Vector2f(300, 0));
        GraphAuthoring.setInputConstant(place, "scene", scene.toString());
        GraphAuthoring.setInputConstant(place, "location", new Vector3f(corner.getX(), corner.getY(), corner.getZ()));
        GraphAuthoring.setInputConstant(place, "blocks", ScenePlacing.BlockMode.SKIP_AIR);
        GraphAuthoring.setInputConstant(place, "clearEntities", true);
        GraphAuthoring.setInputConstant(place, "keepRecord", false);
        GraphAuthoring.wire(model, go, "next", place, "trigger");
        NodeModel placed = ESGameTestHelpers.setFrom(model, "placement", place, "placement", 600, 0);
        GraphAuthoring.wire(model, place, "onPlaced", placed, "trigger");
        NodeModel info = GraphAuthoring.addFunction(
                model, ScenePlacementLibrary.class, "getScenePlacementInfo", new Vector2f(600, 300));
        GraphAuthoring.wire(model, place, "placement", info, "placement");
        NodeModel recorded = ESGameTestHelpers.setFrom(model, "recorded", info, "recorded", 900, 0);
        GraphAuthoring.wire(model, placed, "next", recorded, "trigger");
        NodeModel anchor = GraphAuthoring.addFunction(
                model, ScenePlacementLibrary.class, "getSceneAnchor", new Vector2f(900, 300));
        GraphAuthoring.wire(model, place, "placement", anchor, "placement");
        GraphAuthoring.setInputConstant(anchor, "name", "goal");
        NodeModel spot = ESGameTestHelpers.setFrom(model, "goal", anchor, "location", 1200, 0);
        GraphAuthoring.wire(model, recorded, "next", spot, "trigger");
        NodeModel spawn = GraphAuthoring.addFunction(
                model, ScenePlacementLibrary.class, "spawnSceneObjects", new Vector2f(1500, 0));
        GraphAuthoring.wire(model, place, "placement", spawn, "placement");
        GraphAuthoring.setInputConstant(spawn, "tag", "wave");
        GraphAuthoring.wire(model, spot, "next", spawn, "trigger");
        NodeModel spawned = ESGameTestHelpers.setFrom(model, "spawned", spawn, MemberNodes.RESULT, 1800, 0);
        GraphAuthoring.wire(model, spawn, "next", spawned, "trigger");
        NodeModel release = GraphAuthoring.addFunction(
                model, ScenePlacementLibrary.class, "releaseScenePlacement", new Vector2f(2100, 0));
        GraphAuthoring.wire(model, place, "placement", release, "placement");
        GraphAuthoring.wire(model, spawned, "next", release, "trigger");
        NodeModel released = ESGameTestHelpers.setFrom(model, "released", release, MemberNodes.RESULT, 2400, 0);
        GraphAuthoring.wire(model, release, "next", released, "trigger");
        // in the scene's box, by the cow
        Body body = Body.at(helper, 21, 3, model.serializeNBT(Platform.getFrozenRegistry()), false);
        helper.startSequence()
                .thenWaitUntil(() -> body.ready(helper))
                .thenExecute(() -> body.script.callCustomScriptEvent(GO))
                .thenWaitUntil(() -> helper.assertTrue(body.var("released") != null, "not placed yet"))
                .thenExecute(() -> {
                    helper.assertTrue(!body.entity.isRemoved(), "the script's own body in its box stays");
                    ScenePlacement placement = body.var("placement") instanceof ScenePlacement handed ? handed : null;
                    helper.assertTrue(
                            placement != null && !placement.recorded() && placement.id() == 0,
                            "handed over, keeping no record: " + body.var("placement"));
                    helper.assertTrue(
                            ScenePlacements.of(helper.getLevel()).all().stream().noneMatch(kept -> kept == placement),
                            "in no lookup");
                    helper.assertTrue(
                            Boolean.FALSE.equals(body.var("recorded")), "its info says so: " + body.var("recorded"));
                    helper.assertTrue(
                            body.var("goal") instanceof Vector3f at && at.distance(vec(goal)) < 1e-3f,
                            "its anchor read: " + body.var("goal"));
                    helper.assertTrue(
                            body.var("spawned") instanceof List<?> list
                                    && list.size() == 1
                                    && list.getFirst() instanceof Pig,
                            "its pig brought in from it: " + body.var("spawned"));
                    helper.assertTrue(Boolean.FALSE.equals(body.var("released")), "nothing to let go of");
                    helper.assertTrue(cow.isRemoved(), "the cow in its box cleared");
                    body.entity.discard();
                    if (body.var("spawned") instanceof List<?> list) {
                        list.forEach(entity -> ((Entity) entity).discard());
                    }
                    deleteScene(scene);
                })
                .thenSucceed();
    }

    /**
     * A scene of the air over the deck from (20, 2) to (22, 4): an anchor {@code goal} at (21.5, 3.5) facing west, and a
     * pig kept for later, tagged {@code wave}, still — it would wander into the walker's way — written as a scene file.
     */
    private static ResourceLocation anchorScene(GameTestHelper helper) {
        BlockPos min = helper.absolutePos(new BlockPos(20, DECK + 1, 2));
        BoundingBox bounds = BoundingBox.fromCorners(min, min.offset(2, 1, 2));
        SceneAnchor anchor = ESEntities.SCENE_ANCHOR.get().create(helper.getLevel());
        Vec3 goal = at(helper, 21.5, DECK + 1, 3.5);
        anchor.moveTo(goal.x, goal.y, goal.z, 90f, 0f);
        anchor.setCustomName(Component.literal("goal"));
        Pig pig = EntityType.PIG.create(helper.getLevel());
        Vec3 pen = at(helper, 22.5, DECK + 1, 2.5);
        pig.moveTo(pen.x, pen.y, pen.z, 0f, 0f);
        pig.setNoAi(true);
        pig.addTag(SceneObjects.SPAWN_LATER);
        pig.addTag("wave");
        ListTag objects = new ListTag();
        objects.add(SceneObjects.save(anchor));
        objects.add(SceneObjects.save(pig));
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                EntityStudio.MODID,
                "gametest/ai_anchor_" + UUID.randomUUID().toString().substring(0, 8));
        helper.assertTrue(
                SceneFile.write(
                        SceneLoader.fileFor(id),
                        SceneFile.compose(
                                SceneSettings.DEFAULT.withBounds(bounds),
                                SceneTerrain.capture(helper.getLevel(), bounds)
                                        .write(helper.getLevel().registryAccess()),
                                objects)),
                "the scene written");
        return id;
    }

    private static void deleteScene(ResourceLocation id) {
        try {
            Files.deleteIfExists(SceneLoader.fileFor(id).toPath());
        } catch (IOException e) {
            EntityStudio.LOGGER.warn("[es] a test's scene was left behind: {}", id, e);
        }
    }

    // ---- the fixture ----

    /** A body with its script, its AI controller (or none) and what moves it. */
    private record Body(
            StudioLivingEntity entity,
            @Nullable AIControllerComponent ai,
            PathFollowingComponent following,
            NavMoverComponent mover,
            ScriptComponent script) {

        /** {@code script} on a body standing at ({@code x}, {@code z}); an AI controller beside it when {@code withAi}. */
        static Body at(GameTestHelper helper, int x, int z, CompoundTag script, boolean withAi) {
            StudioLivingEntity entity = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(x, DECK + 1, z));
            var tree = MoverPrefabs.giveBody(
                    entity,
                    ESMountFlags.CONTROL_ONLY,
                    ESAssets.builder()
                            .source(AssetSource.of(ESAssetKinds.SCRIPT, ref -> SCRIPT_REF.equals(ref) ? script : null))
                            .build(),
                    () -> {
                        ESObject root = new ESObject("Walker");
                        root.addComponent(new CharacterMovementComponent());
                        if (withAi) {
                            root.addComponent(new AIControllerComponent());
                        }
                        root.addComponent(new PathFollowingComponent());
                        root.addComponent(new NavMoverComponent());
                        ScriptComponent component = new ScriptComponent();
                        component.setScriptRef(SCRIPT_REF);
                        root.addComponent(component);
                        return root;
                    });
            helper.assertTrue(tree != null, "the body's tree built");
            return new Body(
                    entity,
                    tree.root().getComponent(AIControllerComponent.class),
                    tree.root().getComponent(PathFollowingComponent.class),
                    tree.root().getComponent(NavMoverComponent.class),
                    tree.root().getComponent(ScriptComponent.class));
        }

        /** Navigation built round it, the body standing, and its script running. */
        void ready(GameTestHelper helper) {
            NavigationSystem system = NavigationSystem.of(helper.getLevel());
            helper.assertTrue(entity.onGround(), "not standing yet");
            helper.assertTrue(script.runner() != null, "its script not running yet");
            helper.assertTrue(system.isSettled(), "still building: " + system.stats());
            helper.assertTrue(system.section(sectionKey(entity.blockPosition())) != null, "its own section not built");
        }

        @Nullable
        Object var(String name) {
            return script.runner() == null ? null : script.runner().variable(name);
        }
    }

    /** {@code Custom Script Event "go"}, with one Entity parameter named {@code param} when there is one. */
    private static NodeModel go(CustomGraphModelImpl model, @Nullable String param) {
        NodeModel go = GraphAuthoring.addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 0));
        GraphAuthoring.setOption(go, "name", GO);
        if (param != null) {
            GraphAuthoring.setOption(
                    go,
                    EventParams.OPTION,
                    EventParams.write(List.of(new EventParams.Param(param, TypeHandleHelpers.fromType(Entity.class)))));
        }
        return go;
    }

    /** A script with a go event that does nothing — for a test that asks from Java. */
    private static CompoundTag emptyScript() {
        EsScriptGraph graph = new EsScriptGraph();
        go(graph.graphModel, null);
        return graph.graphModel.serializeNBT(Platform.getFrozenRegistry());
    }

    private static long sectionKey(BlockPos pos) {
        return NavSection.key(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
    }

    private static Vec3 at(GameTestHelper helper, double x, double y, double z) {
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        return new Vec3(origin.getX() + x, origin.getY() + y, origin.getZ() + z);
    }

    private static Vector3f vec(Vec3 v) {
        return new Vector3f((float) v.x, (float) v.y, (float) v.z);
    }

    /** The deck: stone at {@link #DECK} from ({@code x0}, {@code z0}) to ({@code x1}, {@code z1}). */
    private static void deck(GameTestHelper helper, int x0, int z0, int x1, int z1) {
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                put(helper, x, DECK, z, STONE);
            }
        }
    }

    private static void put(GameTestHelper helper, int x, int y, int z, BlockState state) {
        helper.setBlock(new BlockPos(x, y, z), state);
    }
}
