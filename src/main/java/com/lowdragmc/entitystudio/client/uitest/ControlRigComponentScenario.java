package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.gui.editor.controlrig.RigElementRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.example.RigArmExample;
import com.lowdragmc.entitystudio.gui.editor.prefab.ESObjectInspector;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigComponent;
import com.lowdragmc.entitystudio.runtime.controlrig.RigMapping;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.List;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>A Control Rig run by its component, in a client's world and in the editor's Inspector.</b> {@link RigArmExample}
 * is built and spawned: an arm of blocks whose rig a component runs with no blueprint, reaching for a target its
 * script moves.
 *
 * <p>The world half catches each link the GameTests cannot, being a server's: the client's copy makes and solves the
 * rig on its frame pass, the script's tick moves the target and sets the rig's control on this side, the input
 * carries the target into the rig, the outputs put the arm's blocks where the rig's bones are (the base faces the
 * target, the hand reaches it). The editor half: a component's mapping rows pick their elements from the rig it names,
 * as it builds itself.
 *
 * <p>What it cannot say is whether it looks like an arm: the screenshots are for that.
 */
@LDLRegisterClient(
        name = "es_control_rig_component",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ControlRigComponentScenario implements UIScenario {

    private static final String NAME = "RigArmTest";
    private static final String PREFAB = "es.rig_component.prefab";
    private static final String TARGET_BEFORE = "es.rig_component.target_before";
    private static final String REACH_SEEN = "es.rig_component.reach_seen";
    private static final String EDITED = "es.rig_component.edited";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "world", "runtime", "animation", "control_rig")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        s.step(
                "build the arm",
                ctx -> ctx.put(PREFAB, RigArmExample.install(NAME).toString()));
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        s.server("stand the player on open ground", sc -> {
            var player = sc.player();
            double x = player.getX() + 200, z = player.getZ() + 200;
            int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
            sc.level().getChunk(bx >> 4, bz >> 4);
            int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
            player.connection.teleport(x, y, z, 0f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SPECTATOR).server("spawn the arm", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es spawn " + sc.<String>get(PREFAB)));
        s.timeoutMs(20_000).waitUntil("the arm reaches the client", ctx -> rig(ctx) != null);
        s.server("step back to look at it", sc -> {
            var player = sc.player();
            player.connection.teleport(player.getX(), player.getY() + 1.2, player.getZ() - 5, 0f, 10f);
        });

        s.timeoutMs(10_000).waitUntil("the client's copy made the rig and solves it", ctx -> {
            ControlRigComponent rig = rig(ctx);
            return rig != null && rig.currentRig() != null && rig.hasSolved();
        });
        s.step("note where the target is", ctx -> ctx.put(TARGET_BEFORE, inTree(object(ctx, "Target"))));
        s.timeoutMs(5_000).waitUntil("the script moves the target round", ctx -> {
            Vector3f before = ctx.get(TARGET_BEFORE);
            return inTree(object(ctx, "Target")).distance(before) > 0.3f;
        });
        s.timeoutMs(30_000).waitUntil("and sets Reach on the rig, which takes it out and back", ctx -> {
            float reach = rig(ctx).getControlFloat(RigArmExample.REACH);
            float[] seen = ctx.get(REACH_SEEN, new float[] {2f, -1f});
            seen[0] = Math.min(seen[0], reach);
            seen[1] = Math.max(seen[1], reach);
            ctx.put(REACH_SEEN, seen);
            return seen[0] < 0.2f && seen[1] > 0.9f;
        });
        s.step("the base faces the target", ctx -> {
            ESObject base = object(ctx, "Base");
            Vector3f facing = base.transform().localToWorld().transformDirection(new Vector3f(0f, 0f, 1f));
            Vector3f toward = inTree(object(ctx, "Target")).sub(inTree(base));
            facing.y = 0f;
            toward.y = 0f;
            float dot = facing.normalize().dot(toward.normalize());
            ctx.log("base facing · toward the target = " + dot);
            ctx.require("the base turns to face the target, not " + dot, dot > 0.95f);
            ctx.require(
                    "an output object is the rig's to place", base.transform().isDrivenByPose());
        });
        s.timeoutMs(30_000).waitUntil("with Reach out, the hand is at the target", ctx -> {
            if (rig(ctx).getControlFloat(RigArmExample.REACH) < 0.97f) {
                return false;
            }
            float off = inTree(object(ctx, "Hand")).distance(inTree(object(ctx, "Target")));
            ctx.log("Reach " + rig(ctx).getControlFloat(RigArmExample.REACH) + ", hand off the target by " + off);
            return off < 0.25f;
        });
        s.step("each segment is drawn along the arm, from its joint to the next", ctx -> {
            for (String[] pair : new String[][] {{"Upper", "Lower"}, {"Lower", "Hand"}}) {
                ESObject segment = object(ctx, pair[0]);
                Vector3f up = segment.transform().localToWorld().transformDirection(new Vector3f(0f, 1f, 0f));
                Vector3f toward = inTree(object(ctx, pair[1])).sub(inTree(segment));
                float dot = up.normalize().dot(toward.normalize());
                ctx.log(pair[0] + "'s up · toward " + pair[1] + " = " + dot);
                ctx.require(pair[0] + " points at " + pair[1] + ", not " + dot, dot > 0.99f);
            }
        });
        s.settleMs(300).screenshot("es_control_rig_component_reaching");
        s.timeoutMs(30_000).waitUntil("and drawn back, it is not", ctx -> {
            if (rig(ctx).getControlFloat(RigArmExample.REACH) > 0.1f) {
                return false;
            }
            float off = inTree(object(ctx, "Hand")).distance(inTree(object(ctx, "Target")));
            return off > 0.5f;
        });
        s.settleMs(300).screenshot("es_control_rig_component_drawn_back");

        // ---- the editor half: a mapping row picks its element from the rig
        EsUiTest.openEditorWithProject(s);
        s.step("a component naming the arm's rig, with a row for its hand", ctx -> {
            var editor = EsUiTest.editor(ctx);
            ESObject root = editor.prefabRoot();
            ctx.require("the project has a root", root != null);
            ESObject holder = new ESObject("RigComponentHolder");
            ESObject held = new ESObject("Held");
            holder.addChild(held);
            ControlRigComponent component = holder.addComponent(new ControlRigComponent());
            component.setControlRigRef(AssetRef.of(RigArmExample.RIG.toString()));
            root.addChild(holder);
            component.addMapping(new RigMapping(held, RigElementKey.bone("hand"), RigMapping.Direction.OUTPUT));
            // and one the rig has not got: told apart only if the rows really read the rig
            component.addMapping(new RigMapping(held, RigElementKey.bone("no_such_bone"), RigMapping.Direction.INPUT));
            ESObjectInspector.unfold(component);
            EsUiTest.prefab(ctx).select(holder);
            ctx.put(EDITED, holder);
        });
        s.timeoutMs(5_000)
                .waitUntil("the rows read the rig: its hand is there, a bone it has not got is marked", ctx -> {
                    List<RigElementRefConfigurator> rows = ctx
                            .query()
                            .type(RigElementRefConfigurator.class)
                            .visible()
                            // laid out and drawn, not only in the tree: a row inside a folded list is still visible
                            .where(row -> row.isDisplayed() && row.getSizeHeight() > 0)
                            .list()
                            .stream()
                            .map(ref -> ref.as(RigElementRefConfigurator.class))
                            .toList();
                    if (rows.size() < 2) {
                        return false;
                    }
                    RigElementRefConfigurator hand = rows.get(0);
                    RigElementRefConfigurator bogus = rows.get(1);
                    ctx.log(rows.size() + " element row(s): " + hand.getValue() + " missing " + hand.isMissing() + ", "
                            + bogus.getValue() + " missing " + bogus.isMissing());
                    return RigElementKey.bone("hand").equals(hand.getValue()) && !hand.isMissing() && bogus.isMissing();
                });
        s.settleMs(300).screenshot("es_control_rig_component_inspector");
        s.step("take the holder away", ctx -> {
            ESObject holder = ctx.get(EDITED);
            holder.setParent(null, false);
        });
    }

    @Nullable
    private static ControlRigComponent rig(TestContext ctx) {
        PrefabInstance tree = EsUiTest.studioHandle(ctx);
        return tree == null ? null : tree.root().getComponent(ControlRigComponent.class);
    }

    private static ESObject object(TestContext ctx, String name) {
        PrefabInstance tree = EsUiTest.studioHandle(ctx);
        ESObject found = tree == null ? null : tree.root().findByPath(name);
        if (found == null) {
            throw new IllegalStateException("no object " + name + " on the arm");
        }
        return found;
    }

    private static Vector3f inTree(ESObject object) {
        return object.transform().localToWorld().getTranslation(new Vector3f());
    }
}
