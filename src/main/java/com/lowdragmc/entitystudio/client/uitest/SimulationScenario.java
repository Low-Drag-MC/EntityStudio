package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.simulation.ClientSimulation;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.simulation.Sandboxes;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationMode;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationStage;
import com.lowdragmc.entitystudio.runtime.simulation.Simulations;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * Play in the editor, in a real world, and back (doc 63): a prefab someone can wear, the mode following its
 * components until one is picked, a prefab the server cannot read refused, an unsaved edit saved and Played — the
 * editor out of the way, the saved prefab worn in a sandbox — and stopped from the pause menu; then placed, the choice
 * remembered, and stopped with {@code /es sim stop} in a frozen world; then placed in a copy of this world.
 */
@LDLRegisterClient(name = "es_simulation", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class SimulationScenario implements UIScenario {

    private static final String PREFAB = "es.sim.prefab";
    private static final String HOME = "es.sim.home";
    private static final String HOME_MODE = "es.sim.home_mode";
    private static final String ANSWER = "es.sim.answer";
    private static final String EDITOR = "es.sim.editor";
    private static final String MARKER = "es.sim.marker";
    private static final String MODE_PREF = "simulation.mode";
    private static final String STAGE_PREF = "simulation.stage";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "simulation").guiScale(2).scenarioTimeoutMs(240_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditor(s);
        // first, so the player is out of any sandbox before being put back where the scenario found them
        s.teardownServer("stop a simulation this left running", sc -> Simulations.stop(sc.player()));
        s.teardownServer("let a world this froze go on", sc -> sc.server().tickRateManager().setFrozen(false));
        s.teardownServer("take away the gold this put in the world", sc -> {
            BlockPos marker = sc.get(MARKER);
            if (marker != null) {
                sc.server().overworld().setBlockAndUpdate(marker, Blocks.AIR.defaultBlockState());
            }
        });
        EsUiTest.restorePlayerOnTeardown(s);
        s.teardown("delete the prefab this wrote, and the mode remembered for it", ctx -> {
            ResourceLocation id = ctx.get(PREFAB);
            if (id == null) {
                return;
            }
            forgetMode(id);
            if (PrefabLoader.fileFor(id).isFile() && !PrefabLoader.fileFor(id).delete()) {
                ctx.log("could not delete " + PrefabLoader.fileFor(id));
            }
        });

        s.step("write a prefab someone can wear", ctx -> {
            ESObject root = new ESObject("Wearable");
            root.addComponent(new PlayerInputComponent());
            ResourceLocation id = EsFixtures.writePrefab("uitest_simulation", root);
            forgetMode(id);
            ctx.put(PREFAB, id);
        }).step("open it", ctx -> {
            var file = PrefabLoader.fileFor(ctx.get(PREFAB));
            try {
                EsUiTest.editor(ctx).loadProject(ESPrefabProject.TYPE.loadProjectFromFile(file), file);
            } catch (Exception e) {
                ctx.require("the prefab opened: " + e, false);
            }
        }).settleMs(300);
        // with a document already open the editor asks whether to open this one in a new editor: "no — here"
        s.step("answer here, not in a new editor, if asked", ctx -> press(ctx, ".__reject-button__"));
        s.waitUntil("the prefab is in the editor", ctx -> {
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            return root != null && "Wearable".equals(root.name());
        }).step("hold on to the editor", ctx -> ctx.put(EDITOR, EsUiTest.editor(ctx)))
                // the stage is remembered across sessions: whatever the author last picked, the first two runs are flat
                .step("choose Superflat", ctx -> stage(ctx).setValue(SimulationStage.FLAT, true))
                .waitUntil("Play as Player is what it recommends, and what is chosen", ctx ->
                mode(ctx) != null && mode(ctx).getValue() == SimulationMode.PLAY)
                .screenshot("the scene's top bar, Play and the mode");

        // ---- the mode follows the components until one is picked
        s.step("take the controls off", ctx -> {
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            root.removeComponent(root.getComponent(PlayerInputComponent.class));
        }).waitUntil("the mode follows to Place (Prop)", ctx -> mode(ctx).getValue() == SimulationMode.PLACE_PROP)
                .step("put them back", ctx -> EsUiTest.editor(ctx).prefabRoot().addComponent(new PlayerInputComponent()))
                .waitUntil("and back to Play as Player", ctx -> mode(ctx).getValue() == SimulationMode.PLAY);

        // ---- refused: the server cannot read it
        s.step("ask for a prefab the server cannot read", ctx -> ClientSimulation.requestStart(EsUiTest.editor(ctx),
                ResourceLocation.fromNamespaceAndPath("entitystudio", "uitest_simulation_missing"),
                SimulationMode.PLAY, SimulationStage.FLAT));
        s.waitUntil("the same editor is back, saying why", ctx -> sameEditorBack(ctx, "Wearable")
                        && ctx.query().type(Dialog.class).count() > 0)
                .check("and nobody went anywhere", ctx -> !inSandbox(ctx))
                .screenshot("refused")
                .step("close it", ctx -> ctx.query().type(Dialog.class).list()
                        .forEach(found -> ((Dialog) found.element()).close()))
                .waitUntil("closed", ctx -> ctx.query().type(Dialog.class).count() == 0);

        // ---- 1. played, unsaved
        s.step("rename it without saving, and remember where the player stands", ctx -> {
            EsUiTest.editor(ctx).prefabRoot().setName("Wearable Edited");
            ctx.put(HOME, ctx.mc().player.position());
            ctx.put(HOME_MODE, ctx.mc().gameMode.getPlayerMode());
        }).check("it is unsaved", ctx -> EsUiTest.editor(ctx).isCurrentProjectDirty());
        // ⚠️ a Button acts on the press, and the save dialog it opens is over it by the release — so the press and the
        // release are made by hand; the builder's click refuses a release that lands elsewhere
        s.step("press Play", ctx -> press(ctx, "#es_simulation_play"));
        s.waitUntil("the save is asked for first", ctx -> ctx.query().select(".__confirm-button__").count() == 1);
        s.step("save and start", ctx -> press(ctx, ".__confirm-button__"));
        s.timeoutMs(30_000).waitUntil("the player is in a sandbox", ctx -> inSandbox(ctx))
                .waitUntil("wearing the prefab", ctx -> wears(ctx, ctx.get(PREFAB)))
                .check("as a survival player", ctx -> ctx.mc().gameMode.getPlayerMode() == GameType.SURVIVAL)
                .waitUntil("the editor is out of the way", ctx -> ESEditor.current() == null)
                .check("the edit was saved", ctx -> !ctx.<ESEditor>get(EDITOR).isCurrentProjectDirty())
                .step("ask the server what it built", ctx -> ctx.state().remove(ANSWER))
                .waitUntil("the server runs the saved prefab", ctx -> {
                    UUID player = ctx.mc().player.getUUID();
                    var server = ctx.mc().getSingleplayerServer();
                    return serverSays(ctx, () -> {
                        var served = server.getPlayerList().getPlayer(player);
                        var worn = served == null ? null : IESEntity.of(served).esInstance(Simulations.MOUNT_ID);
                        return worn != null && "Wearable Edited".equals(worn.root().name());
                    });
                });

        s.screenshot("in the sandbox, wearing it")
                .step("open the pause menu", ctx -> ctx.mc().setScreen(new PauseScreen(true)))
                .waitUntil("it offers Stop Simulation", ctx -> stopButton(ctx) != null)
                .screenshot("the pause menu's way out")
                .step("press it", ctx -> stopButton(ctx).onPress());
        backHome(s, "stopped from the pause menu");
        s.check("wearing nothing", ctx -> IESEntity.of(ctx.mc().player).esMounts().isEmpty())
                .check("in the game mode they had", ctx -> ctx.mc().gameMode.getPlayerMode() == ctx.get(HOME_MODE))
                .waitUntil("and the same editor is back, the document in it", ctx -> sameEditorBack(ctx, "Wearable Edited")
                        && mode(ctx) != null);

        // ---- 2. placed, the choice remembered
        s.step("choose Place (Living)", ctx -> mode(ctx).setValue(SimulationMode.PLACE_LIVING, true))
                .check("remembered for this prefab", ctx -> "place_living".equals(
                        EditorPrefs.compound(MODE_PREF).getString(ctx.<ResourceLocation>get(PREFAB).toString())));
        s.step("take the controls off again", ctx -> {
            ESObject root = EsUiTest.editor(ctx).prefabRoot();
            root.removeComponent(root.getComponent(PlayerInputComponent.class));
        }).settleMs(300)
                .check("a picked mode stays when the recommendation moves",
                        ctx -> mode(ctx).getValue() == SimulationMode.PLACE_LIVING)
                .step("put them back and save", ctx -> {
                    EsUiTest.editor(ctx).prefabRoot().addComponent(new PlayerInputComponent());
                    EsUiTest.editor(ctx).savePrefab();
                })
                .check("saved", ctx -> !EsUiTest.editor(ctx).isCurrentProjectDirty());
        s.step("press Play", ctx -> press(ctx, "#es_simulation_play"));
        s.timeoutMs(30_000).waitUntil("saved, so straight into a sandbox", ctx -> inSandbox(ctx))
                .waitUntil("a living body carrying the prefab stands there", ctx -> placed(ctx) != null)
                .check("watched as a spectator", ctx -> ctx.mc().player.isSpectator())
                .check("in front of the player", ctx -> placed(ctx).distanceTo(ctx.mc().player) > 4);
        // ⚠️ a frozen world purges no tickets, and a chunk asked for on the server thread leaves one: a sandbox closed
        // then must drain itself as stopServer drains a level, not wait out its timeout (10 s)
        s.server("freeze the world, as a breakpoint does, and ask the sandbox for a chunk", sc -> {
            sc.server().tickRateManager().setFrozen(true);
            Sandboxes.all(sc.server()).forEach(sandbox -> sandbox.getChunk(20, 20));
        });
        EsUiTest.esCommand(s, "sim stop");
        backHome(s, "stopped by the command");
        s.waitUntil("the same editor is back again", ctx -> sameEditorBack(ctx, "Wearable Edited"))
                .step("ask the server what is left", ctx -> ctx.state().remove(ANSWER))
                .timeoutMs(5_000).waitUntil("frozen, the sandbox is still gone well within its timeout", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    return serverSays(ctx, () -> Sandboxes.all(server).isEmpty());
                })
                .server("let the world go on", sc -> sc.server().tickRateManager().setFrozen(false));

        // ---- 3. a copy of this world: entered where the player stands, with what is around them
        s.server("mark a spot beside the player in the world", sc -> {
            BlockPos marker = sc.player().blockPosition().east(2);
            sc.player().serverLevel().setBlockAndUpdate(marker, Blocks.GOLD_BLOCK.defaultBlockState());
            sc.state().put(MARKER, marker);
        });
        s.step("choose This World", ctx -> stage(ctx).setValue(SimulationStage.WORLD, true))
                .check("remembered for every prefab",
                        ctx -> "world".equals(EditorPrefs.compound(STAGE_PREF).getString("last")))
                .step("move the pointer off the bar, and its tooltip with it", ctx -> ctx.input().moveTo(40, 300))
                .screenshot("the stage beside the mode")
                .step("press Play", ctx -> press(ctx, "#es_simulation_play"));
        s.timeoutMs(30_000).waitUntil("in a copy of the world", ctx -> inSandbox(ctx))
                .waitUntil("where they stood", ctx -> ctx.mc().player.position().distanceTo(ctx.get(HOME)) < 0.5)
                .waitUntil("the world's gold beside them",
                        ctx -> ctx.mc().level.getBlockState(ctx.get(MARKER)).is(Blocks.GOLD_BLOCK))
                .waitUntil("and the placed body in front of them", ctx -> placed(ctx) != null
                        && placed(ctx).distanceTo(ctx.mc().player) > 4)
                .screenshot("a copy of the world");
        EsUiTest.esCommand(s, "sim stop");
        backHome(s, "stopped in the copy");
        s.waitUntil("the same editor is back once more", ctx -> sameEditorBack(ctx, "Wearable Edited"))
                .step("ask the server what is left", ctx -> ctx.state().remove(ANSWER))
                .timeoutMs(20_000).waitUntil("no sandbox is left on the server", ctx -> {
                    var server = ctx.mc().getSingleplayerServer();
                    return serverSays(ctx, () -> Sandboxes.all(server).isEmpty());
                });
    }

    /** The editor put away for the trip back as it was, the document in it — not a new one built in its place. */
    private static boolean sameEditorBack(TestContext ctx, String rootName) {
        ESEditor editor = ESEditor.current();
        return editor != null && editor == ctx.get(EDITOR) && editor.prefabRoot() != null
                && rootName.equals(editor.prefabRoot().name());
    }

    private static void forgetMode(ResourceLocation id) {
        CompoundTag byPrefab = EditorPrefs.compound(MODE_PREF);
        if (byPrefab.contains(id.toString())) {
            byPrefab.remove(id.toString());
            EditorPrefs.setCompound(MODE_PREF, byPrefab);
        }
    }

    /** Asks {@code question} on the server thread, again each poll, until it answers yes. */
    private static boolean serverSays(TestContext ctx, Supplier<Boolean> question) {
        CompletableFuture<Boolean> answer = ctx.get(ANSWER);
        if (answer != null && !answer.isDone()) {
            return false;
        }
        if (answer != null && Boolean.TRUE.equals(answer.getNow(false))) {
            return true;
        }
        ctx.put(ANSWER, ctx.mc().getSingleplayerServer().submit(question));
        return false;
    }

    private static void backHome(ScenarioBuilder s, String how) {
        s.timeoutMs(30_000).waitUntil(how + ": the player is home", ctx -> {
            var player = ctx.mc().player;
            Vec3 home = ctx.get(HOME);
            return player != null && !inSandbox(ctx) && player.position().distanceTo(home) < 0.5;
        });
    }

    private static boolean inSandbox(TestContext ctx) {
        var player = ctx.mc().player;
        if (player == null) {
            return false;
        }
        ResourceKey<Level> key = player.level().dimension();
        return key.location().getNamespace().equals("entitystudio") && key.location().getPath().startsWith("sim/");
    }

    private static boolean wears(TestContext ctx, ResourceLocation prefab) {
        return IESEntity.of(ctx.mc().player).esMounts().equals(
                List.of(new ESMount(Simulations.MOUNT_ID, prefab, ESMountFlags.REPLACE)));
    }

    @Nullable
    private static StudioLivingEntity placed(TestContext ctx) {
        ResourceLocation prefab = ctx.get(PREFAB);
        for (var entity : ctx.mc().level.entitiesForRendering()) {
            if (entity instanceof StudioLivingEntity living && IESEntity.of(living).esMounts().stream()
                    .anyMatch(mount -> mount.prefab().equals(prefab))) {
                return living;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    @Nullable
    private static Selector<SimulationMode> mode(TestContext ctx) {
        var found = ctx.query().select("#es_simulation_mode").list();
        return found.isEmpty() ? null : (Selector<SimulationMode>) found.getFirst().element();
    }

    @SuppressWarnings("unchecked")
    @Nullable
    private static Selector<SimulationStage> stage(TestContext ctx) {
        var found = ctx.query().select("#es_simulation_stage").list();
        return found.isEmpty() ? null : (Selector<SimulationStage>) found.getFirst().element();
    }

    @Nullable
    private static Button stopButton(TestContext ctx) {
        if (!(ctx.mc().screen instanceof PauseScreen pause)) {
            return null;
        }
        for (var child : pause.children()) {
            if (child instanceof Button button && button.getMessage().getContents() instanceof TranslatableContents text
                    && text.getKey().equals("entitystudio.simulation.stop")) {
                return button;
            }
        }
        return null;
    }

    /** A press and release at the centre of whatever {@code selector} picks out, if anything — an author's click. */
    private static void press(TestContext ctx, String selector) {
        for (var button : ctx.query().select(selector).list()) {
            var bounds = ElementBounds.of(button.element());
            ctx.input().moveTo(bounds.centerX(), bounds.centerY());
            ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
            ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
        }
    }
}
