package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.example.PhysicsAssetExample;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.CameraType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * <b>Yunling's hair and ribbons through three jumps</b> (doc 56 §23): each chain of her physics asset (a {@code PHY_} bone
 * whose parent is not one) measured every frame — how far its root-to-tip line swings off where the animation hangs it, in
 * the frame of the bone it hangs off. Jumping, landing and getting up once spun a ribbon round and flipped her braid over
 * her head (170°+); none may now pass 150° (a dangling charm swings to about 120° in some runs, as it may).
 */
@LDLRegisterClient(
        name = "es_yunling_hair_motion",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class YunlingHairMotionScenario implements UIScenario {

    private static final String BUILT = "es.yunling_hair.built";
    private static final String CHAINS = "es.yunling_hair.chains";
    private static final String STANDING = "es.yunling_hair.standing";
    private static final String JUMPING = "es.yunling_hair.jumping";
    private static final String MOUNT = "body";
    private static final float MOST_SWING = 150;

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "world", "physics", "rigid_body")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.restorePlayerOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(600)
                .timeoutMs(240_000)
                .step(
                        "/entitystudio_example physics",
                        ctx -> ctx.log("built "
                                + ctx.put(BUILT, PhysicsAssetExample.install("Example"))
                                        .character()))
                .check("her character was made", ctx -> !built(ctx).character().isEmpty());
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));
        EsUiTest.clearSubjects(s);
        s.setGameMode(GameType.SURVIVAL)
                .server("out to open ground", sc -> {
                    var player = sc.player();
                    double x = player.getX() + 200, z = player.getZ() + 230;
                    int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
                    sc.level().getChunk(bx >> 4, bz >> 4);
                    int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
                    player.connection.teleport(x, y, z, 0f, 0f);
                    player.setDeltaMovement(0, 0, 0);
                })
                .server("wear her", sc -> sc.server()
                        .getCommands()
                        .performPrefixedCommand(
                                sc.player()
                                        .createCommandSourceStack()
                                        .withPermission(4)
                                        .withSuppressedOutput(),
                                "es mount @s " + MOUNT + " "
                                        + ((PhysicsAssetExample.Installed) sc.get(BUILT)).character() + " replace"));
        // drawn, so posed: her blueprint is evaluated as she is drawn
        s.step("behind the shoulder", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        s.timeoutMs(30_000).waitUntil("her chains found", ctx -> chains(ctx) != null);

        long[] since = new long[1];
        s.step("measure standing", ctx -> {
            ctx.put(STANDING, new LinkedHashMap<String, float[]>());
            since[0] = System.currentTimeMillis();
        });
        s.timeoutMs(10_000).waitUntil("two and a half seconds standing", ctx -> {
            measure(ctx, STANDING);
            return System.currentTimeMillis() - since[0] > 2500;
        });
        s.step("measure jumping", ctx -> ctx.put(JUMPING, new LinkedHashMap<String, float[]>()));
        for (int jump = 1; jump <= 3; jump++) {
            s.settleMs(200).step("jump " + jump, ctx -> HeldKeys.jump(ctx.mc().player));
            s.step("let go " + jump, ctx -> {
                HeldKeys.release(ctx.mc().player);
                since[0] = System.currentTimeMillis();
            });
            // the jump, the landing and getting up out of it: about two seconds
            s.timeoutMs(10_000).waitUntil("landed and up again " + jump, ctx -> {
                measure(ctx, JUMPING);
                return ctx.mc().player.onGround() && System.currentTimeMillis() - since[0] > 2400;
            });
        }
        s.check("no chain swung over: each within " + MOST_SWING + "° of where it hangs", ctx -> {
            Map<String, float[]> standing = ctx.get(STANDING), jumping = ctx.get(JUMPING);
            boolean held = !jumping.isEmpty();
            for (var entry : jumping.entrySet()) {
                float[] still = standing.get(entry.getKey()), moved = entry.getValue();
                ctx.log(String.format(
                        "%-28s standing: swing %5.1f° tip up %5.2f | jumping: swing %5.1f° tip up %5.2f",
                        entry.getKey(), still[0], still[1], moved[0], moved[1]));
                held &= moved[0] < MOST_SWING;
            }
            return held;
        });

        s.teardown("give the keyboard back", ctx -> HeldKeys.release(ctx.mc().player));
        s.teardownServer("take her off", sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es unmount @s " + MOUNT));
    }

    private static PhysicsAssetExample.Installed built(TestContext ctx) {
        PhysicsAssetExample.Installed built = ctx.get(BUILT);
        ctx.require("the example was built", built != null);
        return built;
    }

    /** A chain: its root, the bone it hangs off, its deepest tip, and the root-to-tip line as modelled. */
    private record Chain(String name, int root, int attach, int tip, Vector3f bindDirection) {}

    @Nullable
    private static List<Chain> chains(TestContext ctx) {
        List<Chain> known = ctx.get(CHAINS);
        if (known != null) {
            return known;
        }
        AnimationBlueprintComponent blueprint = EsUiTest.blueprintOf(ctx.mc().player);
        Skeleton skeleton = blueprint == null ? null : blueprint.poseSkeleton();
        if (skeleton == null || blueprint.modelPose() == null) {
            return null;
        }
        LocalPose bindLocal = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(bindLocal);
        ModelPose bind = new ModelPose(skeleton.jointCount());
        bind.computeFrom(skeleton, bindLocal);
        List<Chain> chains = new ArrayList<>();
        for (int j = 0; j < skeleton.jointCount(); j++) {
            int parent = skeleton.joint(j).parent();
            if (!skeleton.joint(j).name().startsWith("PHY_")
                    || parent < 0
                    || skeleton.joint(parent).name().startsWith("PHY_")) {
                continue;
            }
            int tip = deepest(skeleton, j);
            if (tip != j) {
                chains.add(new Chain(skeleton.joint(j).name(), j, parent, tip, between(bind, parent, j, tip)));
            }
        }
        ctx.put(CHAINS, chains);
        ctx.log(chains.size() + " chains");
        return chains;
    }

    private static int deepest(Skeleton skeleton, int root) {
        int best = root, bestDepth = 0;
        for (int j = 0; j < skeleton.jointCount(); j++) {
            int depth = 0;
            for (int at = j; at >= 0; at = skeleton.joint(at).parent(), depth++) {
                if (at == root) {
                    if (depth > bestDepth) {
                        best = j;
                        bestDepth = depth;
                    }
                    break;
                }
            }
        }
        return best;
    }

    /** Root to tip, in the frame of the bone the chain hangs off. */
    private static Vector3f between(ModelPose pose, int attach, int root, int tip) {
        Vector3f from = pose.matrix(root).getTranslation(new Vector3f());
        Vector3f to = pose.matrix(tip).getTranslation(new Vector3f());
        return pose.matrix(attach)
                .invertAffine(new Matrix4f())
                .transformDirection(to.sub(from))
                .normalize();
    }

    /** One frame into {@code key}'s table: each chain's most swing and highest tip (over its root, a share of its length). */
    private static void measure(TestContext ctx, String key) {
        List<Chain> chains = chains(ctx);
        AnimationBlueprintComponent blueprint = EsUiTest.blueprintOf(ctx.mc().player);
        ModelPose pose = blueprint == null ? null : blueprint.modelPose();
        Map<String, float[]> table = ctx.get(key);
        if (chains == null || pose == null) {
            return;
        }
        for (Chain chain : chains) {
            float swing = (float) Math.toDegrees(
                    between(pose, chain.attach(), chain.root(), chain.tip()).angle(chain.bindDirection()));
            Vector3f from = pose.matrix(chain.root()).getTranslation(new Vector3f());
            Vector3f to = pose.matrix(chain.tip()).getTranslation(new Vector3f());
            float up = (to.y - from.y) / Math.max(1e-4f, to.distance(from));
            float[] most = table.computeIfAbsent(chain.name(), name -> new float[] {0, -1});
            if (Float.isFinite(swing)) {
                most[0] = Math.max(most[0], swing);
            }
            if (Float.isFinite(up)) {
                most[1] = Math.max(most[1], up);
            }
        }
    }
}
