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
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.runtime.notify.MontageNotifyWindow;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ServerPoseEvaluation;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A montage on a server that has <b>no graph and no frame</b> (doc 24 §4.5–4.6): the tick advances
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
     * A 1 s montage over {@code clip} with a hit window at 0.2–0.4 s on its own track, sections
     * A@0 → B@0.5. Not a wrapper of {@link ESGameTestHelpers#montageOf} but this suite's fixture
     * built on it — named apart from the shared helper so the two cannot be mistaken.
     *
     * <p>The montage is named after the clip it wraps: the fixture is used with the lunge and with
     * a swing, and calling both of them {@code lunge_montage} made a failure message name the wrong
     * asset.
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
        var pig = pig(helper, new net.minecraft.core.BlockPos(2, 2, 2));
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
    public static void withNoGraphAndNoFrameTheTickAdvancesAMontageFiresItsWindowAndMovesTheBody(
            GameTestHelper helper) {
        Clip lunge = lunge();
        Montage montage = montageWithWindow(lunge);
        var component = onAServerPig(helper, lunge, montage);
        var owner = component.owner();
        var pig = owner.tree().host();
        List<String> heard = new ArrayList<>();
        // ⚠️ Where each notify fired is collected as NUMBERS beside the record, rather than printed
        // into the record's strings. It used to be spliced in — {@code "begin:DamageWindow@" +
        // position(montage)} — and compared against the literal {@code "begin:DamageWindow@0.2"},
        // an exact decimal rendering of a value accumulated four ticks at a time and one ulp away
        // from red.
        // ⚠️ And the TICK, not only the position: the position the handler reads is the same float
        // the assertion below reads a line later, so pinning it twice is one claim, not two. Which
        // tick the handler ran on is the thing actually in doubt — a window that opened a tick late
        // would still report 0.2 by the time this test looked.
        List<Float> firedAt = new ArrayList<>();
        List<Integer> firedOnTick = new ArrayList<>();
        int[] ticks = {0};
        component.montages().addListener(new com.lowdragmc.entitystudio.core.montage.MontageListener() {
            @Override
            public void onMontageNotifyBegin(
                    int instanceId, String notifyName, com.lowdragmc.entitystudio.core.notify.NotifyFire fire) {
                heard.add("begin:" + notifyName);
                firedAt.add(component.montages().position(montage));
                firedOnTick.add(ticks[0]);
            }

            @Override
            public void onMontageNotifyEnd(
                    int instanceId, String notifyName, com.lowdragmc.entitystudio.core.notify.NotifyFire fire) {
                heard.add("end:" + notifyName);
                firedAt.add(component.montages().position(montage));
                firedOnTick.add(ticks[0]);
            }

            @Override
            public void onMontageSectionChanged(
                    com.lowdragmc.entitystudio.core.montage.MontageInstance instance, String section, boolean looped) {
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
                "meanwhile the body lunged: 0.4 s of four blocks a second, through the tree",
                1.6f,
                owner.transform().localPosition().x - x0,
                0.05f);
        for (int i = 0; i < 12; i++) {
            ticks[0]++; // kept counting: a notify firing in here must not be reported as tick 8
            tick(pig);
        }
        assertTrue(
                helper,
                "section B, then the blend-out ran the montage to its end: " + heard,
                heard.contains("section:B") && heard.getLast().equals("ended:false"));
        assertTrue(helper, "and it is gone", component.montages().instances().isEmpty());
        assertEq(helper, "the whole lunge", 4f, owner.transform().localPosition().x - x0, 0.05f);
        helper.succeed();
    }

    /**
     * <b>Server pose evaluation</b> (doc 24 §4.6): with the switch on, the server lays the playing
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
                pose.matrix(1).getTranslation(new org.joml.Vector3f()).x,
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
}
