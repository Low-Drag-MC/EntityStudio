package com.lowdragmc.entitystudio.test.mptest;

import com.lowdragmc.entitystudio.client.uitest.mp.EsMpClient;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontageListener;
import com.lowdragmc.entitystudio.gui.editor.example.AresMoves;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenExample;
import com.lowdragmc.entitystudio.gui.editor.example.AresWitherQueenInput;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegister;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenario;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.mp.MPScenarioOptions;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * The Wither Queen's chain, watched from the other machine.
 *
 * <p>Every move of hers is a Gameplay Ability the driver's client predicts and the server runs, and whose montage the
 * server replicates to everybody else. So what a second player sees is the whole claim: the four stages of Normal A in
 * order, each taking over from the one before (decided by tags on the driver's copy and again on the server's), then a
 * skill, then the block going up and, when the key is let go, coming down, then a dodge in the direction the driver's
 * keys said.
 *
 * <p>And the server's check on the travel. A queued stage starts on the driver at the frame the stage before hands
 * over, and on the server at the same frame of the server's own copy; the driver's request to be moved by it has to
 * find the server's play already there, or the server refuses the travel and the two copies of her part ways.
 *
 * <p>Seeded: the prefab is written by {@code es_ares_wither_queen} into a library this run copies.
 */
@LDLRegister(
        name = "es_mp_ares_chain",
        group = "entitystudio",
        registry = MPScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class MpAresChainScenario implements MPScenario {

    private static final ResourceLocation QUEEN = PrefabLoader.defaultId(AresWitherQueenExample.PREFAB);
    private static final String MOUNT = "body";
    private static final String STARTS = "es.mp.ares.starts";
    private static final String SECTIONS = "es.mp.ares.sections";

    @Override
    public void configure(MPScenarioOptions options) {
        options.clients(EsMpStage.DRIVER, EsMpStage.WATCHER)
                .tags("entitystudio", "montage", "abilities", "replication", "needs-library")
                .scenarioTimeoutMs(360_000)
                .skipUnless(DevAssets.present(), DevAssets.MISSING);
    }

    @Override
    public void define(MPScenarioBuilder s) {
        s.server("stand the watcher off to the side", sc -> EsMpStage.stand(sc, -5, 2, 90f));
        s.serverSettle(20);
        s.server("mount the Wither Queen on the driver", sc -> {
            EsMpStage.resetDriver(sc);
            EsMpStage.mount(sc, MOUNT, QUEEN, "replace");
        });
        s.serverSettle(40);

        s.client(EsMpStage.WATCHER, "the watcher looks at the driver", b -> b
                // first person: in third its own body stands between its camera and the driver
                .step("first person, facing them", ctx -> {
                    EsMpClient.firstPerson(ctx);
                    EsMpClient.lookAt(ctx, EsMpStage.DRIVER_NAME);
                })
                .settleMs(600)
                .timeoutMs(25_000)
                .waitUntil("she has arrived on this client", ctx -> blueprintOn(ctx) != null)
                .step("start recording what she plays", ctx -> {
                    List<String> starts = new CopyOnWriteArrayList<>();
                    Map<String, String> sections = new ConcurrentHashMap<>();
                    ctx.put(STARTS, starts);
                    ctx.put(SECTIONS, sections);
                    // Heard as each one starts, not polled for: a dodge is on this copy for a few frames (played at the
                    // server's position when its record arrives, stopped when the next says it is over), and a poll
                    // that only began after a key press and a barrier sometimes found it already gone
                    blueprintOn(ctx).montages().addListener(new MontageListener() {
                        @Override
                        public void onMontageStarted(MontageInstance instance) {
                            String name = instance.montage().name();
                            if (name.startsWith(AresWitherQueenExample.PREFIX)) {
                                String move = name.substring(AresWitherQueenExample.PREFIX.length());
                                starts.add(move);
                                sections.put(move, instance.currentSection());
                            }
                        }
                    });
                }));

        // third person: her controls are third person only
        s.client(EsMpStage.DRIVER, "the driver takes the controls", b -> b.step(
                        "behind the shoulder", EsMpClient::thirdPerson)
                .settleMs(400)
                .timeoutMs(25_000)
                .waitUntil("its mover is the one predicting", ctx -> EsMpClient.ownMover(ctx) != null));

        // ---- Normal A: each tap made while the stage before is playing, so it queues ----

        tap(s, "tap", AresWitherQueenInput.ATTACK_KEY);
        awaitOnWatcher(s, "Light1");
        tap(s, "tap", AresWitherQueenInput.ATTACK_KEY);
        awaitOnWatcher(s, "Light2");
        tap(s, "tap", AresWitherQueenInput.ATTACK_KEY);
        awaitOnWatcher(s, "Light3");
        tap(s, "tap", AresWitherQueenInput.ATTACK_KEY);
        awaitOnWatcher(s, "Light4B");

        s.client(EsMpStage.WATCHER, "the watcher saw the chain as the driver played it", b -> b.screenshot(
                        "90_ares_chain")
                .timeoutMs(15_000)
                .waitUntil("and it plays out", MpAresChainScenario::nothingOn)
                .check("four stages, in order", ctx -> {
                    List<String> starts = ctx.get(STARTS);
                    ctx.log("the watcher saw " + starts);
                    return starts.equals(List.of("Light1", "Light2", "Light3", "Light4B"));
                }));

        // ---- a skill, then the block up and down ----

        tap(s, "tap the skill key", AresWitherQueenInput.SKILL_KEY);
        awaitOnWatcher(s, "SkillA");
        s.client(EsMpStage.WATCHER, "skill A plays out", b -> b.timeoutMs(15_000)
                .waitUntil("and ends", MpAresChainScenario::nothingOn));

        s.client(
                EsMpStage.DRIVER,
                "raise the block",
                b -> b.step("press right click", ctx -> EsMpClient.hold(ctx, AresWitherQueenInput.BLOCK_KEY)));
        s.client(EsMpStage.WATCHER, "the watcher sees the block held up", b -> b.timeoutMs(15_000)
                .waitUntil(
                        "the block is in its loop",
                        ctx -> AresMoves.BLOCK_LOOP.equals(sectionOn(ctx, AresWitherQueenExample.BLOCK)))
                .screenshot("91_ares_block"));
        s.client(EsMpStage.DRIVER, "lower it", b -> b.step("let go", EsMpClient::release));
        s.client(EsMpStage.WATCHER, "and lowered, because the server heard the key go up", b -> b.timeoutMs(15_000)
                .waitUntil(
                        "the block plays its end",
                        ctx -> AresMoves.BLOCK_END.equals(sectionOn(ctx, AresWitherQueenExample.BLOCK)))
                .timeoutMs(15_000)
                .waitUntil("and is over", MpAresChainScenario::nothingOn));

        // ---- a dodge: which way reached the server only as the event's magnitude ----

        tap(s, "tap alt, no direction held", AresWitherQueenInput.DODGE_KEY);
        awaitOnWatcher(s, AresWitherQueenExample.DODGE);
        s.client(EsMpStage.WATCHER, "the watcher sees her dodge back", b -> b
                // the section it started in, as the listener heard it
                .check("in the back section — the one for no direction", ctx -> {
                    Map<String, String> sections = ctx.get(SECTIONS);
                    ctx.log("the watcher first saw the dodge in " + sections.get(AresWitherQueenExample.DODGE));
                    return "B".equals(sections.get(AresWitherQueenExample.DODGE));
                })
                .timeoutMs(15_000)
                .waitUntil("and it plays out", MpAresChainScenario::nothingOn)
                .check("everything she played, in order", ctx -> {
                    List<String> starts = ctx.get(STARTS);
                    ctx.log("the watcher saw " + starts);
                    return starts.equals(List.of(
                            "Light1",
                            "Light2",
                            "Light3",
                            "Light4B",
                            "SkillA",
                            AresWitherQueenExample.BLOCK,
                            AresWitherQueenExample.DODGE));
                }));

        // four stages, a skill, a block and a dodge, each a montage that owns her travel
        s.server("the server bore out every travel the driver asked for", sc -> EsMpStage.checkMontageClaims(sc, 7));

        s.teardownClient(EsMpStage.DRIVER, "give the keyboard back", b -> b.step("release", EsMpClient::release));
        s.teardownServer("unmount", sc -> EsMpStage.unmount(sc, MOUNT));
    }

    /**
     * One press and release on the driver: 60 ms down, well inside the tap's window
     * ({@code AresWitherQueenInput.HOLD_SECONDS}), so a tap and never a hold. The settle is the idle after the step it
     * precedes, so it hangs off the press.
     */
    private static void tap(MPScenarioBuilder s, String what, String key) {
        s.client(EsMpStage.DRIVER, what, b -> b.settleMs(60)
                .step("press", ctx -> EsMpClient.hold(ctx, key))
                .step("let go", EsMpClient::release));
    }

    /**
     * Waits until the watcher has seen {@code move} start. On the watcher and by the move rather than a fixed sleep:
     * the next tap has to land while this move is playing, and the watcher is the copy that was never told which key
     * was pressed. Read off what its listener heard, so a move already over by the time this looks still counts.
     */
    private static void awaitOnWatcher(MPScenarioBuilder s, String move) {
        s.client(EsMpStage.WATCHER, "the watcher sees " + move, b -> b.timeoutMs(20_000)
                .waitUntil(move + " has started on this copy", ctx -> ctx.<List<String>>get(STARTS)
                        .contains(move)));
    }

    /** The driver's animation component as this client has it: the proxy it draws. */
    @Nullable
    private static AnimationBlueprintComponent blueprintOn(TestContext ctx) {
        Player player = EsMpClient.playerNamed(ctx, EsMpStage.DRIVER_NAME);
        return player == null ? null : ESEntityRuntime.find(player, AnimationBlueprintComponent.class);
    }

    /** {@code isActive()}: a montage cut by the next keeps reporting itself while it fades. */
    @Nullable
    private static MontageInstance activeOn(TestContext ctx, String montageName) {
        AnimationBlueprintComponent blueprint = blueprintOn(ctx);
        if (blueprint == null) {
            return null;
        }
        for (MontageInstance instance : blueprint.montages().instances()) {
            if (instance.isActive() && montageName.equals(instance.montage().name())) {
                return instance;
            }
        }
        return null;
    }

    private static String sectionOn(TestContext ctx, String move) {
        MontageInstance instance = activeOn(ctx, AresWitherQueenExample.PREFIX + move);
        return instance == null ? "" : instance.currentSection();
    }

    private static boolean nothingOn(TestContext ctx) {
        AnimationBlueprintComponent blueprint = blueprintOn(ctx);
        return blueprint != null && blueprint.montages().instances().isEmpty();
    }
}
