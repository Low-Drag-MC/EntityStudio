package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.debug.DebugOverlay;
import com.lowdragmc.entitystudio.client.debug.DebugOverlayLayout;
import com.lowdragmc.entitystudio.core.debug.PerceptionDebugSnapshot;
import com.lowdragmc.entitystudio.gui.editor.example.PerceptionExample;
import com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.SwordSet;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISenses;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionReading;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionSystem;
import com.lowdragmc.entitystudio.runtime.debug.DebugReceiver;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioBodied;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.List;
import net.minecraft.client.CameraType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * <b>The watcher, played</b> (doc 50 §6, doc 52 §3.10) — {@code /es example watcher}'s NPC in the world: standing
 * with its back to the player it has not seen them; the player walks round in front of it and it comes to them, walking on
 * the sword character's blueprint; looked at with {@code F3 + E}, its card says it perceives them, and its cone and
 * hearing ring are drawn round it.
 *
 * <p><b>Why a scenario and not a GameTest.</b> {@code PerceptionExampleGameTest} runs the watcher's script and tree on a
 * body with no model. What only a running client shows is the example as somebody types it: built on hf_man and the
 * sword blueprint, walking on its own legs, and the debugger's card and drawing of the server's perception.
 */
@LDLRegisterClient(
        name = "es_watcher",
        group = "entitystudio",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class WatcherScenario implements UIScenario {

    private static final String HF_MAN = "hf_man";
    private static final String PREFAB = "es.watcher.prefab";
    private static final String WATCHER = "es.watcher.watcher";
    /** How far ahead of the player the watcher stands, its back to them; and how far in front of it they go. */
    private static final double AHEAD = 12.0;

    private static final double IN_FRONT = 8.0;
    /** Near enough: a move to a body ends within about a block and a half. */
    private static final double NEAR = 3.0;

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "world", "runtime", "ai")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.restoreCameraOnTeardown(s);
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.settleMs(1500).step("build the sword character, and the watcher on it", ctx -> {
            var sword = SwordCharacterExample.install(HF_MAN, SwordSet.HF_MAN, "WatcherHfMan", true);
            var watcher = PerceptionExample.install(HF_MAN, SwordSet.HF_MAN, "UiWatcher", sword);
            ctx.put(PREFAB, watcher.prefabRef().toString());
            ctx.log("watcher " + watcher.prefabRef() + ", script " + watcher.scriptRef());
        });
        s.step("close the editor", ctx -> ctx.mc().setScreen(null));

        EsUiTest.restorePlayerOnTeardown(s);
        s.server("stand the player on open ground, facing north", sc -> {
            var player = sc.player();
            double x = player.getX() + 150, z = player.getZ() + 150;
            int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
            sc.level().getChunk(bx >> 4, bz >> 4);
            int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
            player.connection.teleport(bx + 0.5, y, bz + 0.5, 180f, 0f);
            player.setDeltaMovement(0, 0, 0);
        });
        EsUiTest.untilEntitiesTick(s, 0);
        EsUiTest.clearSubjects(s);
        // ⚠️ nothing living round about but the player: its senses take in neutral bodies, so a cow in its cone is
        // perceived too and the card would not say "perceives 1 now"
        s.server("send away every animal within fifty blocks", sc -> {
            for (Entity entity : sc.level()
                    .getEntities(
                            sc.player(),
                            sc.player().getBoundingBox().inflate(50.0),
                            entity -> entity instanceof LivingEntity)) {
                entity.discard();
            }
        });
        s.setGameMode(GameType.CREATIVE);
        s.teardownServer("take the watcher away", sc -> {
            Entity watcher = watcher(sc);
            if (watcher != null) {
                watcher.discard();
            }
        });

        s.server("stand the watcher " + AHEAD + " blocks ahead, its back to the player", sc -> {
            var player = sc.player();
            StudioBodied body = ESEntities.STUDIO_LIVING.get().create(sc.level());
            if (body == null) {
                throw new IllegalStateException("no studio_living");
            }
            Entity self = body.esSelf();
            Vec3 at = player.position().add(forward(player.getYRot()).scale(AHEAD));
            int y = sc.level().getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(at.x), Mth.floor(at.z));
            self.moveTo(at.x, y, at.z, player.getYRot(), 0f);
            self.setYHeadRot(player.getYRot());
            self.setYBodyRot(player.getYRot());
            sc.level().addFreshEntity(self);
            body.setPrefabRef(ResourceLocation.parse(sc.get(PREFAB)));
            sc.put(WATCHER, self.getId());
        });
        s.timeoutMs(30_000)
                .waitUntilServer("it stands, listening, walking on the sword blueprint, its tree Watching", sc -> {
                    Entity watcher = watcher(sc);
                    AIPerceptionComponent perception = perception(watcher);
                    PerceptionSystem system = PerceptionSystem.existing(sc.level());
                    return watcher != null
                            && watcher.onGround()
                            && perception != null
                            && system != null
                            && system.listener(perception) != null
                            && ESEntityRuntime.find(watcher, AnimationBlueprintComponent.class) != null
                            && states(watcher).contains("Watch");
                });
        s.settleMs(1000).checkServer("its back to the player, it has not seen them", sc -> {
            AIPerceptionComponent perception = perception(watcher(sc));
            sc.log("seen: " + perception.getCurrentlyPerceivedActors(AISenses.SIGHT));
            return !perception.getCurrentlyPerceivedActors(AISenses.SIGHT).contains(sc.player());
        });
        s.server("walk round in front of it", sc -> {
            Entity watcher = watcher(sc);
            Vec3 at = watcher.position().add(forward(watcher.getYRot()).scale(IN_FRONT));
            sc.player().connection.teleport(at.x, at.y, at.z, watcher.getYRot() + 180f, 0f);
            sc.player().setDeltaMovement(0, 0, 0);
        });
        s.timeoutMs(10_000).waitUntilServer("it sees the player", sc -> perception(watcher(sc))
                .getCurrentlyPerceivedActors(AISenses.SIGHT)
                .contains(sc.player()));
        s.timeoutMs(5_000).waitUntilServer("told by its script, its tree Hunts them", sc -> states(watcher(sc))
                .contains("Hunt"));
        s.timeoutMs(20_000).waitUntilServer("and comes to them", sc -> {
            Entity watcher = watcher(sc);
            sc.log("the watcher " + watcher.distanceTo(sc.player()) + " blocks off");
            return watcher.distanceTo(sc.player()) < NEAR;
        });

        // ---- F3 + E ------------------------------------------------------------------------------
        // ⚠️ The harness hides the GUI, and vanilla's Gui.render returns on hideGui before the overlay is asked to
        // draw (DebuggerScenario). Put it back afterwards: scenarios share a process.
        s.step("show the GUI", ctx -> ctx.mc().options.hideGui = false);
        s.teardown("hide it again for everybody else", ctx -> ctx.mc().options.hideGui = true);
        s.teardown("and switch the overlay off", ctx -> DebugOverlay.setEnabled(false));
        s.step("press F3+E", ctx -> DebugOverlay.setEnabled(true));
        s.timeoutMs(20_000).waitUntil("looked at, its card says it perceives the player", ctx -> {
            Entity watcher = clientWatcher(ctx);
            if (watcher == null) {
                return false;
            }
            lookAt(ctx, watcher);
            String card = cardOf(ctx);
            ctx.log("card: " + card);
            return card.contains("AI Perception") && card.contains("perceives 1 now");
        });
        s.check("and the reading it is drawn from has the player, seen", ctx -> {
            for (PerceptionDebugSnapshot reading : DebugReceiver.latestOf(PerceptionReading.INSTANCE)) {
                for (PerceptionDebugSnapshot.Known known : reading.known()) {
                    if (known.entityId() == ctx.mc().player.getId()
                            && known.stimuli().stream()
                                    .anyMatch(
                                            stimulus -> stimulus.sense().equals(AISenses.SIGHT) && stimulus.sensed())) {
                        return true;
                    }
                }
            }
            return false;
        });
        s.settleMs(300).screenshot("10_watcher_debugged");
        // the cone and the ring seen from inside them are two lines on the horizon: from behind the shoulder, round it
        s.step("look from behind the shoulder", ctx -> ctx.mc().options.setCameraType(CameraType.THIRD_PERSON_BACK));
        s.settleMs(500).screenshot("20_from_behind");
    }

    /** The lines of every card the overlay drew last, one string. */
    private static String cardOf(TestContext ctx) {
        StringBuilder all = new StringBuilder();
        for (DebugOverlayLayout.Placed card : DebugOverlay.lastLayoutForTests()) {
            for (var line : card.lines()) {
                all.append(line.text()).append(" | ");
            }
        }
        return all.toString();
    }

    /** Turns this client's view to the middle of {@code target}, so the crosshair picks it. */
    private static void lookAt(TestContext ctx, Entity target) {
        var player = ctx.mc().player;
        Vec3 eyes = player.getEyePosition();
        Vec3 to = target.getBoundingBox().getCenter().subtract(eyes);
        float yaw = (float) (Mth.atan2(to.z, to.x) * Mth.RAD_TO_DEG) - 90f;
        float pitch = (float) -(Mth.atan2(to.y, Math.sqrt(to.x * to.x + to.z * to.z)) * Mth.RAD_TO_DEG);
        player.setYRot(yaw);
        player.setXRot(pitch);
        player.yRotO = yaw;
        player.xRotO = pitch;
    }

    /** Minecraft's facing for a yaw, level. */
    private static Vec3 forward(float yaw) {
        return Vec3.directionFromRotation(0f, yaw);
    }

    @Nullable
    private static Entity watcher(ServerContext sc) {
        Integer id = sc.get(WATCHER);
        return id == null ? null : sc.level().getEntity(id);
    }

    @Nullable
    private static AIPerceptionComponent perception(@Nullable Entity watcher) {
        return watcher == null ? null : ESEntityRuntime.find(watcher, AIPerceptionComponent.class);
    }

    /** The watcher's active states, from the tree asset the example wrote. */
    private static List<String> states(@Nullable Entity watcher) {
        StateTreeComponent tree = watcher == null ? null : ESEntityRuntime.find(watcher, StateTreeComponent.class);
        return tree == null ? List.of() : tree.getActiveStateNames();
    }

    /** This client's copy of the watcher. */
    @Nullable
    private static Entity clientWatcher(TestContext ctx) {
        var level = ctx.level();
        if (level == null) {
            return null;
        }
        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof StudioBodied && ESEntityRuntime.find(entity, AIPerceptionComponent.class) != null) {
                return entity;
            }
        }
        return null;
    }
}
