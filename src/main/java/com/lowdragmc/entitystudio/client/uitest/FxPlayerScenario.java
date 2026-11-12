package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.LivePhotonFx;
import com.lowdragmc.entitystudio.client.fx.ObjectAnchor;
import com.lowdragmc.entitystudio.client.fx.PhotonFxInstance;
import com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SearchComponentConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * The FX Player component in the prefab editor: offered by the Add Component library, its rows in
 * the Inspector, and a real Photon FX playing at its object in the preview — started, looped,
 * stopped, and known to the body's {@code LivePhotonFx} the whole time.
 *
 * <p>The effect is the user's {@code photon:test}, as the notify scenario uses; the preview's
 * particle manager is the one {@code PreviewSceneView} attaches.
 *
 * <p>⚠️⚠️⚠️ <b>Nothing here may assume anything about how that effect is authored.</b> It is not in
 * the repository — {@code runs/} is ignored — so it is whatever the library on this machine holds,
 * and the one thing this file did assume ("fifty ticks and then it is over") is false of it: it is
 * a <b>looping</b> emitter, and Photon says in as many words that "a looping emitter never finishes
 * on its own" ({@code FXRuntime.isFinished}). The loop section below waited for it to run out and
 * could only ever time out. What the component promises is that a playback which has <i>ended</i> is
 * replaced, so that is what is driven, by ending one.
 */
@LDLRegisterClient(
        name = "es_fx_player",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class FxPlayerScenario implements UIScenario {

    private static final String TEST_FX = "photon:test";
    private static final String EMITTER = "emitter";
    private static final String FIRST = "first_instance";
    private static final String LOOPED = "looped_instance";

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "editor", "fx")
                .guiScale(2)
                .scenarioTimeoutMs(150_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.collapseView(
                s,
                "the Hierarchy, so the whole Inspector is reachable",
                ctx -> EsUiTest.editor(ctx).hierarchyView,
                ctx -> EsUiTest.editor(ctx).inspectorView);

        s.settleMs(600)
                .step("an empty object of the open prefab, selected", ctx -> {
                    ESEditor editor = EsUiTest.editor(ctx);
                    ESObject root = editor.prefabRoot();
                    ctx.require("the project has a root", root != null);
                    ESObject emitter = new ESObject("Emitter");
                    root.addChild(emitter);
                    emitter.transform().localPosition().set(0f, 1f, 0f);
                    ctx.put(EMITTER, emitter);
                    editor.onObjectSelected(emitter);
                })
                .settleMs(500);

        // ---- 1. the library offers it, on this side
        s.check("the client registered the type", ctx -> ESComponents.of(PhotonFxPlayerComponent.TYPE)
                .isRegistered());
        EsUiTest.clickPoint(s, "open the Add Component library", EsUiTest.at("#es_add_component"));
        s.settleMs(400)
                .awaitElement("#es_add_component_search")
                .typeInto("#es_add_component_search", "fx")
                .settleMs(400)
                .check("FX Player is what 'fx' finds", ctx -> {
                    ctx.log("fx_player rows: " + ctx.count("#es_found_" + PhotonFxPlayerComponent.TYPE));
                    return ctx.count("#es_found_" + PhotonFxPlayerComponent.TYPE) == 1;
                });
        EsUiTest.doubleClick(s, "pick it", EsUiTest.at("#es_found_" + PhotonFxPlayerComponent.TYPE));
        s.settleMs(600)
                .check("picking it attached the component", ctx -> player(ctx) != null)
                .check("its Inspector rows: the effect picker and the three switches", ctx -> {
                    int pickers = rows(ctx, SearchComponentConfigurator.class).size();
                    int booleans = rows(ctx, BooleanConfigurator.class).size();
                    ctx.log("pickers " + pickers + ", boolean rows " + booleans);
                    return pickers >= 1 && booleans >= 3;
                })
                // Unreal's Activate on a component with no asset leaves it inactive (NiagaraComponent.cpp:4675): Play
                // On
                // Enable with no effect chosen plays nothing and does not claim to — choosing one below starts it
                .check("with no effect chosen, Play On Enable plays nothing and does not say it plays", ctx -> {
                    PhotonFxPlayerComponent player = player(ctx);
                    ctx.log("playing " + player.isPlaying() + ", instance " + player.fxInstance());
                    return player.playOnEnable() && !player.isPlaying() && player.fxInstance() == null;
                });

        // ---- 1b. and a second one beside it: several effects on one object are several players,
        // as Unreal hangs several Niagara components off one actor. The library used to hide a kind
        // once the object had one, with no greyed entry and no explanation.
        EsUiTest.clickPoint(s, "open the Add Component library again", EsUiTest.at("#es_add_component"));
        s.settleMs(400)
                .awaitElement("#es_add_component_search")
                .typeInto("#es_add_component_search", "fx")
                .settleMs(400)
                .check(
                        "FX Player is still on offer with one already on the object",
                        ctx -> ctx.count("#es_found_" + PhotonFxPlayerComponent.TYPE) == 1);
        EsUiTest.doubleClick(s, "pick it a second time", EsUiTest.at("#es_found_" + PhotonFxPlayerComponent.TYPE));
        s.settleMs(600)
                .check("the object carries two players", ctx -> players(ctx).size() == 2)
                // the second header's controls have their own ids, or a test could not tell the two
                // switches apart — and the Inspector's element query rejects a selector that matches two
                .check("and the Inspector tells their headers apart", ctx -> {
                    int first = ctx.count("#es_component_enabled_" + PhotonFxPlayerComponent.TYPE);
                    int second = ctx.count("#es_component_enabled_" + PhotonFxPlayerComponent.TYPE + "_2");
                    int icons = ctx.count("#es_component_icon_" + PhotonFxPlayerComponent.TYPE)
                            + ctx.count("#es_component_icon_" + PhotonFxPlayerComponent.TYPE + "_2");
                    ctx.log("switch ids: first " + first + ", second " + second + ", icons " + icons);
                    return first == 1 && second == 1 && icons == 2;
                });
        EsUiTest.clickPoint(
                s,
                "open the second player's menu",
                EsUiTest.at("#es_component_menu_" + PhotonFxPlayerComponent.TYPE + "_2"));
        s.settleMs(300).awaitElement("#es_menu_remove_component");
        EsUiTest.clickPoint(s, "remove it", EsUiTest.at("#es_menu_remove_component"));
        s.settleMs(500)
                .check(
                        "one player is left, the first",
                        ctx -> players(ctx).size() == 1
                                && ctx.count("#es_component_enabled_" + PhotonFxPlayerComponent.TYPE) == 1
                                && ctx.count("#es_component_enabled_" + PhotonFxPlayerComponent.TYPE + "_2") == 0);

        // ---- 2. play a real FX at the object in the preview
        s.step("point it at the test fx and play", ctx -> {
            PhotonFxPlayerComponent player = player(ctx);
            player.setFx(TEST_FX);
            player.play();
        });
        s.timeoutMs(6_000).waitUntil("particles are in the air, and the body's registry knows whose they are", ctx -> {
            PhotonFxPlayerComponent player = player(ctx);
            PhotonFxInstance instance = player.fxInstance();
            int live = EsUiTest.editor(ctx).sceneView.previewPhotonFx().liveParticles();
            ESObject emitter = ctx.get(EMITTER);
            LivePhotonFx effects = LivePhotonFx.existing(emitter.tree());
            ctx.log("particles " + live + ", instance " + instance + ", registry "
                    + (effects == null ? "none" : effects.ofComponent(player)));
            if (live > 0
                    && instance != null
                    && instance.isAlive()
                    && effects != null
                    && effects.ofComponent(player) == instance) {
                ctx.put(FIRST, instance);
                return true;
            }
            return false;
        });
        s.check("it hangs from the object it sits on", ctx -> {
            PhotonFxInstance instance = ctx.get(FIRST);
            ESObject emitter = ctx.get(EMITTER);
            ctx.log("anchor " + instance.anchor());
            return instance.anchor() instanceof ObjectAnchor anchor && anchor.object() == emitter;
        });
        s.step("stop it, dropping what is in the air", ctx -> player(ctx).stop(true))
                .settleMs(300)
                .check("nothing is playing, nothing is registered, and the particles went with it", ctx -> {
                    PhotonFxPlayerComponent player = player(ctx);
                    ESObject emitter = ctx.get(EMITTER);
                    int live = EsUiTest.editor(ctx).sceneView.previewPhotonFx().liveParticles();
                    LivePhotonFx effects = LivePhotonFx.existing(emitter.tree());
                    ctx.log("playing " + player.isPlaying() + ", instance " + player.fxInstance() + ", particles "
                            + live + ", registered " + (effects == null ? 0 : effects.size()));
                    return !player.isPlaying()
                            && player.fxInstance() == null
                            && live == 0
                            && (effects == null || effects.size() == 0);
                });

        // ---- 3. loop: a new playback each time the FX ends, until stopped
        s.step("loop it and play again", ctx -> {
            PhotonFxPlayerComponent player = player(ctx);
            player.setLoop(true);
            player.play();
        });
        s.timeoutMs(6_000).waitUntil("the first looped playback is up", ctx -> {
            PhotonFxInstance instance = player(ctx).fxInstance();
            if (instance != null && instance.isAlive()) {
                ctx.put(LOOPED, instance);
                return true;
            }
            return false;
        });
        // ⚠️ Ended by hand rather than waited out — see the class note. Dropping the playback is
        // what running out would leave behind (FXRuntime.destroy invalidates it at once), and the
        // component is not told: it has to notice on its own frame, which is the thing being tested.
        //
        // ⚠️⚠️ Verified by mutation rather than assumed: with {@code if (loop)} in
        // {@code PhotonFxPlayerComponent.updateFrame} replaced by {@code if (false)}, this step
        // times out.
        s.step("end the playback under it, the way running out would", ctx -> {
            PhotonFxInstance looped = ctx.get(LOOPED);
            looped.stop(true);
            ctx.log("dropped " + looped + ", alive " + looped.isAlive());
        });
        // a loop shows as a NEW instance taking the old one's place
        s.timeoutMs(12_000).waitUntil("when it ends, another takes its place without anyone asking", ctx -> {
            PhotonFxPlayerComponent player = player(ctx);
            PhotonFxInstance now = player.fxInstance();
            PhotonFxInstance was = ctx.get(LOOPED);
            ctx.log("instance " + now + (now == was ? " (the same one)" : " (a new one)") + ", playing "
                    + player.isPlaying());
            return player.isPlaying() && now != null && now != was && now.isAlive();
        });
        s.step("stop it, letting what is in the air drain", ctx -> player(ctx).stop(false))
                .check(
                        "it no longer means to play",
                        ctx -> !player(ctx).isPlaying() && player(ctx).fxInstance() == null);
        s.timeoutMs(10_000).waitUntil("and the last particles drain away on their own", ctx -> {
            int live = EsUiTest.editor(ctx).sceneView.previewPhotonFx().liveParticles();
            ctx.log("particles " + live);
            return live == 0;
        });

        // ---- 4. removing the component stops it for good
        s.step("play once more, then take the component off the object", ctx -> {
            PhotonFxPlayerComponent player = player(ctx);
            player.setLoop(false);
            player.play();
        });
        s.timeoutMs(6_000)
                .waitUntil(
                        "it plays",
                        ctx -> player(ctx).fxInstance() != null
                                && player(ctx).fxInstance().isAlive());
        s.step("remove it", ctx -> {
                    ESObject emitter = ctx.get(EMITTER);
                    PhotonFxPlayerComponent player = player(ctx);
                    ctx.put(FIRST, player.fxInstance());
                    emitter.removeComponent(player);
                })
                .settleMs(300)
                .check("its playback was dropped with it", ctx -> {
                    PhotonFxInstance instance = ctx.get(FIRST);
                    int live = EsUiTest.editor(ctx).sceneView.previewPhotonFx().liveParticles();
                    ctx.log("instance alive " + instance.isAlive() + ", particles " + live);
                    return !instance.isAlive() && live == 0;
                })
                .screenshot("97_fx_player");
    }

    // ---- helpers ------------------------------------------------------------------------------

    @Nullable
    private static PhotonFxPlayerComponent player(TestContext ctx) {
        List<PhotonFxPlayerComponent> players = players(ctx);
        return players.isEmpty() ? null : players.get(0);
    }

    private static List<PhotonFxPlayerComponent> players(TestContext ctx) {
        ESObject emitter = ctx.get(EMITTER);
        List<PhotonFxPlayerComponent> out = new ArrayList<>();
        for (ESComponent component : emitter.components()) {
            if (component instanceof PhotonFxPlayerComponent player) {
                out.add(player);
            }
        }
        return out;
    }

    private static <T> List<T> rows(TestContext ctx, Class<T> type) {
        List<T> out = new ArrayList<>();
        collect(EsUiTest.editor(ctx).inspectorView, type, out);
        return out;
    }

    private static <T> void collect(UIElement element, Class<T> type, List<T> out) {
        if (type.isInstance(element)) {
            out.add(type.cast(element));
        }
        for (UIElement child : element.getChildren()) {
            collect(child, type, out);
        }
    }
}
