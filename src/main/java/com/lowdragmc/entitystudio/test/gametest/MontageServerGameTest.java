package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.buildFloor;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.pig;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.tick;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.montage.*;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.notify.AttackNotify;
import com.lowdragmc.entitystudio.runtime.notify.MontageNotifyWindow;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ServerPoseEvaluation;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

/**
 * A montage on a server that has no graph and no frame (doc 24 §4.5–4.6): the tick advances
 * it, its notify window opens and closes on the tick through its handler, its root motion moves
 * the tree, and it ends. Nothing here calls the frame driver — the shape a dedicated server has.
 */
@GameTestHolder(EntityStudio.MODID)
public class MontageServerGameTest {

    private static final String MONTAGE_REF = "lunge_m";

    /** A 1 s clip whose root travels four blocks along the model's +x. */
    private static Clip lunge() {
        return ESGameTestHelpers.rootMotionClip("lunge", 4f);
    }

    /**
     * A 1 s montage over {@code clip} with a hit window at 0.2–0.4 s on its own track, sections A@0 → B@0.5. Built on
     * {@link ESGameTestHelpers#montageOf}, named apart from it so the two cannot be mistaken. The montage is named
     * after the clip it wraps, so a failure message names the right one of the lunge and the swing.
     */
    private static Montage montageWithWindow(Clip clip) {
        return ESGameTestHelpers.montageOf(
                clip.name() + "_montage",
                clip,
                List.of(new MontageSection("A", 0f, "B"), new MontageSection("B", 0.5f)),
                new MontageBlend(0.25f, AlphaBlendOption.LINEAR, ""),
                true,
                NotifyEvent.state(1, 0.2f, 0.2f, 0, new MontageNotifyWindow("DamageWindow")));
    }

    /** A pig whose body carries a graph-less animation component: the server's shape. */
    private static AnimationBlueprintComponent onAServerPig(GameTestHelper helper, Clip lunge, Montage montage) {
        buildFloor(helper);
        var pig = pig(helper, new BlockPos(2, 2, 2));
        var instance = MoverPrefabs.giveBody(pig, () -> {
            ESObject root = new ESObject();
            root.addComponent(new AnimationBlueprintComponent());
            return root;
        });
        var component = instance.root().getComponent(AnimationBlueprintComponent.class);
        PrefabInstance.in(clipLibrary(
                        ref -> lunge.name().equals(ref) ? lunge : null,
                        ref -> null,
                        ref -> MONTAGE_REF.equals(ref) ? montage : null))
                .host(pig)
                .controlledBy(() -> true)
                .adopt(instance.root());
        assertTrue(helper, "no blueprint, so no graph: the server's shape", component.instance() == null);
        return component;
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void withNoGraphAndNoFrameTheTickAdvancesAMontageAndFiresItsWindow(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = montageWithWindow(lunge);
        var component = onAServerPig(helper, lunge, montage);
        var owner = component.owner();
        var pig = owner.tree().host();
        List<String> heard = new ArrayList<>();
        // Where each notify fired is collected as numbers beside the record, not printed into its strings: an exact
        // decimal rendering of a position accumulated four ticks at a time is one ulp away from red.
        // And the tick, not only the position: the position the handler reads is the same float the assertion below
        // reads, so pinning it twice is one claim. Which tick the handler ran on is what is in doubt; a window that
        // opened a tick late would still report 0.2 by the time this test looked.
        List<Float> firedAt = new ArrayList<>();
        List<Integer> firedOnTick = new ArrayList<>();
        int[] ticks = {0};
        component.montages().addListener(new MontageListener() {
            @Override
            public void onMontageNotifyBegin(int instanceId, String notifyName, NotifyFire fire) {
                heard.add("begin:" + notifyName);
                firedAt.add(component.montages().position(montage));
                firedOnTick.add(ticks[0]);
            }

            @Override
            public void onMontageNotifyEnd(int instanceId, String notifyName, NotifyFire fire) {
                heard.add("end:" + notifyName);
                firedAt.add(component.montages().position(montage));
                firedOnTick.add(ticks[0]);
            }

            @Override
            public void onMontageSectionChanged(MontageInstance instance, String section, boolean looped) {
                heard.add("section:" + section);
            }

            @Override
            public void onMontageEnded(Montage ended, String assetRef, int instanceId, boolean interrupted) {
                heard.add("ended:" + interrupted);
            }
        });
        float x0 = owner.transform().localPosition().x;

        int id = component.montages().play(montage, MONTAGE_REF, 1f, 0f, true);
        assertTrue(helper, "the montage started", id > 0);
        for (int i = 0; i < 4; i++) {
            ticks[0]++;
            tick(pig);
        }
        assertEq(
                helper,
                "four ticks: a fifth of a second",
                0.2f,
                component.montages().position(montage),
                1e-4f);
        assertEq(
                helper,
                "the window opened on the tick that reached it, through its handler, with no graph anywhere",
                List.of("begin:DamageWindow"),
                heard);
        assertEq(
                helper,
                "and on the fourth tick — the one that reached 0.2 s — not a later one: " + firedOnTick,
                4,
                firedOnTick.getFirst());
        for (int i = 0; i < 4; i++) {
            ticks[0]++;
            tick(pig);
        }
        assertEq(
                helper,
                "and closed on the tick that reached its end",
                List.of("begin:DamageWindow", "end:DamageWindow"),
                heard);
        assertEq(
                helper,
                "at the far side of the 0.2 s window it was authored with: " + firedAt,
                0.4f,
                firedAt.get(1),
                1e-4f);
        assertEq(helper, "on the eighth tick: " + firedOnTick, 8, firedOnTick.get(1));
        assertEq(
                helper,
                "meanwhile the lunge, with no mover to carry it, was consumed on the spot",
                0f,
                owner.transform().localPosition().x - x0,
                1e-4f);
        for (int i = 0; i < 12; i++) {
            ticks[0]++; // kept counting: a notify firing in here must not be reported as tick 8
            tick(pig);
        }
        assertTrue(
                helper,
                "section B, then the blend-out ran the montage to its end: " + heard,
                heard.contains("section:B") && heard.getLast().equals("ended:false"));
        assertTrue(helper, "and it is gone", component.montages().instances().isEmpty());
        assertEq(
                helper,
                "and the owner never left the body",
                0f,
                owner.transform().localPosition().x - x0,
                1e-4f);
        helper.succeed();
    }

    /**
     * A 1 s montage that blends out over its last quarter second by itself, with an attack window "Late" over 0.6–0.9 s
     * and a Montage Notify Window "Branch" over the same stretch — what doc 93 §5 pins against Unreal. The attack window
     * is queued, as every state notify is unless told otherwise; the notify window is a branching point by its type, as
     * Unreal's {@code UAnimNotify_PlayMontageNotifyWindow} is. The attack window says its name to the montage's
     * listeners as it opens and closes, so one listener hears both.
     */
    private static Montage lateWindows(Clip clip) {
        return ESGameTestHelpers.montageOf(
                clip.name() + "_late",
                clip,
                Montage.defaultSections(),
                new MontageBlend(0.25f, AlphaBlendOption.LINEAR, ""),
                true,
                NotifyEvent.state(1, 0.6f, 0.3f, 0, new AttackNotify("Late")),
                NotifyEvent.state(2, 0.6f, 0.3f, 0, new MontageNotifyWindow("Branch")));
    }

    private static int heardAt(List<String> heard, String prefix) {
        for (String line : heard) {
            if (line.startsWith(prefix + "@")) {
                return Integer.parseInt(line.substring(prefix.length() + 1));
            }
        }
        return -1;
    }

    /** What the windows of {@code montage} said, each as {@code begin:Name@tick} / {@code end:Name@tick}. */
    private static List<String> listen(AnimationBlueprintComponent component, int[] tick) {
        List<String> heard = new ArrayList<>();
        component.montages().addListener(new MontageListener() {
            @Override
            public void onMontageNotifyBegin(int instanceId, String notifyName, NotifyFire fire) {
                heard.add("begin:" + notifyName + "@" + tick[0]);
            }

            @Override
            public void onMontageNotifyEnd(int instanceId, String notifyName, NotifyFire fire) {
                heard.add("end:" + notifyName + "@" + tick[0]);
            }

            @Override
            public void onMontageEnded(Montage ended, String assetRef, int instanceId, boolean interrupted) {
                heard.add("ended:" + interrupted + "@" + tick[0]);
            }
        });
        return heard;
    }

    /**
     * Blending out at its own end is still the montage's time: a window on it stays open after the montage stops
     * counting as playing, and closes where it was authored to — Unreal's auto blend-out is {@code Stop(…, false)},
     * which leaves {@code HandleEvents} queueing the montage's notifies through the blend (doc 93 §5).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWindowStaysOpenThroughTheMontagesOwnBlendOutToItsAuthoredEnd(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = lateWindows(lunge);
        var component = onAServerPig(helper, lunge, montage);
        var pig = component.owner().tree().host();
        int[] tick = {0};
        List<String> heard = listen(component, tick);
        component.montages().play(montage, MONTAGE_REF, 1f, 0f, true);
        int blendingOutFrom = -1;
        boolean openWhileBlendingOut = false;
        for (int i = 0; i < 24; i++) {
            tick[0]++;
            tick(pig);
            boolean blendingOut = !component.montages().instances().isEmpty()
                    && !component.montages().isPlaying(montage);
            if (blendingOut && blendingOutFrom < 0) {
                blendingOutFrom = tick[0];
            }
            openWhileBlendingOut |= blendingOut && component.montages().isWindowOpen("Late");
        }
        assertTrue(
                helper,
                "the montage began blending out by itself around 0.75 s, tick 15: " + blendingOutFrom,
                blendingOutFrom >= 15 && blendingOutFrom <= 16);
        assertTrue(helper, "⭐ the window was open while the montage blended out: " + heard, openWhileBlendingOut);
        int lateEnd = heardAt(heard, "end:Late");
        int ended = heardAt(heard, "ended:false");
        assertTrue(
                helper,
                "⭐ and closed at its authored end, 0.9 s (tick 18, a tick of rounding either way), not at the blend-out: "
                        + heard,
                lateEnd >= 17 && lateEnd <= 19 && lateEnd > blendingOutFrom);
        int branchEnd = heardAt(heard, "end:Branch");
        assertTrue(
                helper,
                "the branching-point window too, the montage being only blended out, not cut: " + heard,
                branchEnd >= 17 && branchEnd <= 19 && branchEnd > blendingOutFrom);
        assertTrue(helper, "and the montage ended on its own afterwards, not interrupted: " + heard, ended > lateEnd);
        helper.succeed();
    }

    /**
     * Cut short, the same window closes on the next update though the montage is still fading out — Unreal's
     * {@code HandleEvents} returns at once for an interrupted instance, so nothing re-queues the window and
     * {@code TriggerAnimNotifies} ends it. A branching-point window closes at the cut itself: ours, not Unreal's (which
     * ends it at {@code Terminate}), for the reason {@code MontageInstance.stop} gives.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCutMontagesWindowClosesOnTheNextUpdateWhileItStillFadesOut(GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = lateWindows(lunge);
        var component = onAServerPig(helper, lunge, montage);
        var pig = component.owner().tree().host();
        int[] tick = {0};
        List<String> heard = listen(component, tick);
        component.montages().play(montage, MONTAGE_REF, 1f, 0f, true);
        for (int i = 0; i < 14; i++) {
            tick[0]++;
            tick(pig);
        }
        assertTrue(
                helper,
                "both windows open at 0.7 s, the montage not yet blending out by itself: " + heard,
                component.montages().isWindowOpen("Late")
                        && component.montages().isWindowOpen("Branch")
                        && component.montages().isPlaying(montage));
        component.montages().stop(0.25f, montage);
        assertEq(helper, "⭐ the branching-point window closed at the cut: " + heard, 14, heardAt(heard, "end:Branch"));
        assertTrue(
                helper, "the queued one not yet: " + heard, component.montages().isWindowOpen("Late"));
        tick[0]++;
        tick(pig);
        assertEq(helper, "⭐ the queued one closed on the next update: " + heard, 15, heardAt(heard, "end:Late"));
        assertTrue(
                helper,
                "⭐ while the montage was still fading out, short of the window's authored end",
                !component.montages().instances().isEmpty()
                        && component.montages().instances().getFirst().position() < 0.85f);
        for (int i = 0; i < 8; i++) {
            tick[0]++;
            tick(pig);
        }
        assertTrue(helper, "and it ended interrupted: " + heard, heardAt(heard, "ended:true") > 15);
        assertEq(helper, "and neither window opened again: " + heard, 5, heard.size());
        helper.succeed();
    }

    /**
     * Server pose evaluation (doc 24 §4.6): with the switch on, the server lays the playing
     * montage over the bind pose each tick and an object bound to a joint gets a real matrix from
     * it — Unreal's {@code OnlyTickMontagesAndRefreshBonesWhenPlayingMontages}. Off, or once the
     * montage is over, the bones are handed back to their own transforms.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void withThePoseSwitchOnTheServerPosesAMontageOverTheBindPoseWhileItPlays(GameTestHelper helper) {
        // a 1 s clip holding the spine at x = 2: where the spine is, is whether the server posed it
        Clip swing = ESGameTestHelpers.constX("swing", "spine", 2f, 1f, false);
        Montage montage = montageWithWindow(swing);
        var component = onAServerPig(helper, swing, montage);
        var owner = component.owner();
        var pig = owner.tree().host();
        component.setSkeletonRef("rig"); // the test library answers every skeleton reference
        ESObject hand = new ESObject("hand");
        owner.addChild(hand);
        component.setBones(new ESObject[] {null, hand, null}); // joint 1 is the spine
        float restX = hand.transform().worldPosition().x - owner.transform().worldPosition().x;

        // the default: montages advance, nothing is posed
        int id = component.montages().play(montage, MONTAGE_REF, 1f, 0f, true);
        assertTrue(helper, "the montage started", id > 0);
        for (int i = 0; i < 4; i++) {
            tick(pig);
        }
        assertTrue(
                helper,
                "Never: the server advanced the montage but posed nothing",
                component.modelPose() == null && component.serverPoseJointCount() == -1);
        assertEq(
                helper,
                "and the hand is where its own transform puts it",
                restX,
                hand.transform().worldPosition().x - owner.transform().worldPosition().x,
                1e-4f);

        // the switch: from the next tick on, the montage's pose is real on the server
        component.setServerPoseEvaluation(ServerPoseEvaluation.WHILE_MONTAGE_PLAYING);
        tick(pig);
        assertEq(
                helper,
                "While Montage Playing: a pose over the test rig's three joints",
                3,
                component.serverPoseJointCount());
        var pose = component.modelPose();
        assertTrue(helper, "the model pose is there", pose != null);
        assertEq(
                helper,
                "and the spine is where the clip holds it, in model space",
                2f,
                pose.matrix(1).getTranslation(new Vector3f()).x,
                1e-4f);
        assertTrue(
                helper,
                "so the hand bound to it moved with it: "
                        + (hand.transform().worldPosition().x
                                - owner.transform().worldPosition().x),
                hand.transform().worldPosition().x - owner.transform().worldPosition().x > restX + 0.5f);

        // over: the bones are handed back
        for (int i = 0; i < 30; i++) {
            tick(pig);
        }
        assertTrue(
                helper, "the montage is gone", component.montages().instances().isEmpty());
        assertTrue(
                helper,
                "and with it the pose",
                component.modelPose() == null && component.serverPoseJointCount() == -1);
        assertEq(
                helper,
                "the hand is back on its own transform",
                restX,
                hand.transform().worldPosition().x - owner.transform().worldPosition().x,
                1e-4f);
        helper.succeed();
    }

    /**
     * Holds on the server pose (doc 93 §1): a body set never to pose is posed the moment one is asked for, mid-tick, and
     * for as long as any is open; they count rather than overwrite, so letting one go leaves the other's, and the last
     * let go hands the body back to its setting — which nothing wrote to, so an author's While Montage Playing outlives
     * every hold.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void serverPoseHoldsStackAndTheLastLetGoHandsTheBodyBackToItsSetting(GameTestHelper helper) {
        Clip swing = ESGameTestHelpers.constX("swing", "spine", 2f, 1f, false);
        Montage montage = montageWithWindow(swing);
        var component = onAServerPig(helper, swing, montage);
        var owner = component.owner();
        var pig = owner.tree().host();
        component.setSkeletonRef("rig");
        ESObject hand = new ESObject("hand");
        owner.addChild(hand);
        component.setBones(new ESObject[] {null, hand, null});
        component.montages().play(montage, MONTAGE_REF, 1f, 0f, true);
        tick(pig);
        tick(pig);
        assertEq(helper, "Never and nothing held: no pose", -1, component.serverPoseJointCount());

        Subscription first = component.requestServerPose();
        assertEq(helper, "⭐ posed the moment it was asked, not on the next tick", 3, component.serverPoseJointCount());
        var pose = component.modelPose();
        assertTrue(helper, "a model pose", pose != null);
        assertEq(
                helper,
                "the spine where the clip holds it",
                2f,
                pose.matrix(1).getTranslation(new Vector3f()).x,
                1e-4f);
        Subscription second = component.requestServerPose();
        assertEq(
                helper,
                "held: posed as While Montage Playing",
                ServerPoseEvaluation.WHILE_MONTAGE_PLAYING,
                component.effectiveServerPoseEvaluation());

        first.close();
        tick(pig);
        assertEq(helper, "⭐ one let go, the other still holds", 3, component.serverPoseJointCount());
        first.close();
        tick(pig);
        assertEq(
                helper,
                "letting go twice takes nothing more: the other still holds",
                3,
                component.serverPoseJointCount());

        second.close();
        tick(pig);
        assertEq(helper, "⭐ the last let go: no pose from the next tick", -1, component.serverPoseJointCount());
        assertEq(helper, "back to the setting", ServerPoseEvaluation.NEVER, component.effectiveServerPoseEvaluation());
        assertEq(
                helper,
                "and the setting is what it was",
                ServerPoseEvaluation.NEVER,
                component.getServerPoseEvaluation());
        assertTrue(helper, "the hand still bound to its joint", hand.transform().isBoundToJoint());

        Subscription again = component.requestServerPose();
        assertEq(helper, "held again: posed at once", 3, component.serverPoseJointCount());
        assertTrue(
                helper,
                "⭐ on the rig it kept: the same pose, not the skeleton read and its poses made again",
                component.modelPose() == pose);
        again.close();
        tick(pig);

        component.setServerPoseEvaluation(ServerPoseEvaluation.WHILE_MONTAGE_PLAYING);
        component.requestServerPose().close();
        tick(pig);
        assertEq(
                helper,
                "⭐ an author's While Montage Playing outlives a hold let go",
                3,
                component.serverPoseJointCount());
        helper.succeed();
    }
}
