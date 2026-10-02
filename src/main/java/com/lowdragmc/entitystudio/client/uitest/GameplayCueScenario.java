package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectDocument;
import com.lowdragmc.entitystudio.gui.editor.effects.GameplayCueDocument;
import com.lowdragmc.entitystudio.gui.editor.input.InputAssetEditorView;
import com.lowdragmc.entitystudio.gui.editor.resource.EffectResource;
import com.lowdragmc.entitystudio.gui.editor.resource.GameplayCueResource;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotify;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotifyDef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.lowdraglib2.configurator.ui.ArrayConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>A cue is authored in its own tab, and an effect names it</b> (doc 33 §29): a Gameplay Cue asset opens with its
 * moments' FX and sound lists, + adds an FX row or a sound row with its fields, Save puts it in the library where the cue manager finds it by its tag;
 * and an effect's Gameplay Cues group takes a cue row by its + — real clicks for the buttons.
 */
@LDLRegisterClient(name = "es_gameplay_cue_editor", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class GameplayCueScenario implements UIScenario {

    private static final String CUE_NAME = "ScenarioCue";
    private static final String EFFECT_NAME = "ScenarioCuedEffect";
    private static final String CUE_PATH = "es.cue.scenario_path";
    private static final String EFFECT_PATH = "es.cue.scenario_effect_path";
    private static final GameplayTag TAG = GameplayTag.of("gameplaycue.scenario.glow");

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "effect").guiScale(2).scenarioTimeoutMs(90_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        s.settleMs(400).step("open an empty cue", ctx -> ctx.put(CUE_PATH,
                EsUiTest.addAndOpen(ctx, GameplayCueResource.INSTANCE, CUE_NAME, new GameplayCueDocument())));
        s.settleMs(600)
                .check("a tab opened for it", ctx -> cueView(ctx) != null)
                .check("with its five moments, each an FX list and a sound list", ctx -> {
                    UIElement view = cueView(ctx);
                    return view != null && List.of("es_cue_burst", "es_cue_application", "es_cue_looping",
                            "es_cue_recurring", "es_cue_removal").stream()
                            .allMatch(id -> EsUiTest.descendantsWithIdPrefix(view, id + "_add").size() == 1
                                    && EsUiTest.descendantsWithIdPrefix(view, id + "_sound_add").size() == 1);
                });

        s.group("+ on the looping FX list adds an FX row with its fields", g -> {
            press(g, "press + on the looping FX list", "es_cue_looping_add", GameplayCueScenario::cueView);
            g.settleMs(300)
                    .check("the working cue has one looping FX row", ctx -> cue(ctx).looping().particles().size() == 1)
                    .check("drawn with its FX, bone and attach rows", ctx -> {
                        List<String> labels = labels(cueView(ctx));
                        ctx.log("labels " + labels);
                        return labels.contains("FX") && labels.contains("Bone") && labels.contains("Attached");
                    })
                    .screenshot("99_gameplay_cue_editor");
        });

        s.group("+ on the removal sound list adds a sound row with its fields", g -> {
            press(g, "press + on the removal sound list", "es_cue_removal_sound_add", GameplayCueScenario::cueView);
            g.settleMs(300)
                    .check("the working cue has one removal sound row", ctx -> cue(ctx).removal().sounds().size() == 1)
                    .check("drawn with its sound, volume and fade rows", ctx -> {
                        List<String> labels = labels(cueView(ctx));
                        ctx.log("labels " + labels);
                        return labels.contains("Sound") && labels.contains("Volume")
                                && labels.contains("Looping Fade Out Duration");
                    })
                    .screenshot("99_gameplay_cue_sound_row");
        });

        s.group("Save puts it where the cue manager finds it by its tag", g -> {
            // the FX search is FxPickers' own and the tag picker GameplayTagConfigurator's, each covered where it
            // lives; what is under test here is that the row reaches the library and the library is listed
            g.step("fill the row in", ctx -> {
                GameplayCueDocument working = cue(ctx);
                working.setTag(TAG.name());
                working.setStyle(GameplayCueNotifyDef.Style.LOOPING);
                working.looping().particles().getFirst().fx = "photon:scenario_glow";
                working.looping().particles().getFirst().bone = "head";
                working.removal().sounds().getFirst().sound = "minecraft:block.beacon.deactivate";
            });
            EsUiTest.clickPoint(g, "press Save", EsUiTest.at("#es_input_save"));
            g.settleMs(500).check("the cue manager finds it by its tag", ctx -> {
                GameplayCueNotify found = GameplayCueManager.notifyFor(ESAssets.client(), TAG);
                ctx.log("found " + found);
                return found instanceof GameplayCueNotifyDef def && def.style() == GameplayCueNotifyDef.Style.LOOPING
                        && def.looping().particles().size() == 1
                        && def.looping().particles().getFirst().bone().equals("head")
                        && def.removal().sounds().size() == 1
                        && def.removal().sounds().getFirst().sound().equals("minecraft:block.beacon.deactivate");
            });
        });

        s.group("an effect's Gameplay Cues group takes a cue row", g -> {
            g.step("open an effect", ctx -> ctx.put(EFFECT_PATH,
                    EsUiTest.addAndOpen(ctx, EffectResource.INSTANCE, EFFECT_NAME, new EffectDocument())));
            g.settleMs(600).step("unfold its cues", ctx -> {
                ArrayConfiguratorGroup<?> list = listWithAdd(effectView(ctx), "es_effect_cue_add");
                ctx.require("the effect has a cue list", list != null);
                list.setCollapse(false);
                for (UIElement up = list.getParent(); up != null; up = up.getParent()) {
                    if (up instanceof ConfiguratorGroup group) {
                        group.setCollapse(false);
                    }
                }
            });
            g.settleMs(300);
            press(g, "press + on the cue list", "es_effect_cue_add", GameplayCueScenario::effectView);
            g.settleMs(300)
                    .check("the effect has a cue row, and it stays", ctx -> effect(ctx).cueRows().size() == 1)
                    .check("with its tags, magnitude attribute and level rows", ctx -> {
                        List<String> labels = labels(effectView(ctx));
                        return labels.contains("Cue Tags") && labels.contains("Magnitude Attribute")
                                && labels.contains("Min Level") && labels.contains("Max Level");
                    })
                    .screenshot("99_effect_cue_row");
        });

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        // ⚠️ the library outlives the run
        s.teardown("take the cue and the effect back out", ctx -> {
            remove(EsUiTest.fileProvider(GameplayCueResource.INSTANCE), ctx.get(CUE_PATH));
            remove(EsUiTest.fileProvider(EffectResource.INSTANCE), ctx.get(EFFECT_PATH));
        });
    }

    private static <T> void remove(@Nullable IResourceProvider<T> provider, @Nullable IResourcePath path) {
        if (provider != null && path != null) {
            provider.removeResource(path);
        }
    }

    // ---- driving ----

    private interface ViewOf {
        @Nullable
        UIElement in(TestContext ctx);
    }

    private static void press(ScenarioBuilder s, String label, String id, ViewOf view) {
        float[] at = new float[2];
        s.step(label + " :reveal", ctx -> {
            var found = EsUiTest.descendantsWithIdPrefix(view.in(ctx), id);
            ctx.require("the view has a " + id + " button", found.size() == 1);
            EsUiTest.scrollToShow(found.getFirst());
        }).settleMs(200).step(label + " :hover", ctx -> {
            UIElement target = EsUiTest.descendantsWithIdPrefix(view.in(ctx), id).getFirst();
            UIElement visible = view.in(ctx);
            for (UIElement up = target.getParent(); up != null; up = up.getParent()) {
                if (up instanceof ScrollerView scroller) {
                    visible = scroller;
                    break;
                }
            }
            float[] point = EsUiTest.clickPointInside(ctx, "the " + id + " button", target, visible);
            at[0] = point[0];
            at[1] = point[1];
            ctx.input().moveTo(at[0], at[1]);
        }).step(label, ctx -> {
            ctx.input().mouseDown(at[0], at[1], 0);
            ctx.input().mouseUp(at[0], at[1], 0);
        });
    }

    // ---- reading ----

    @Nullable
    private static InputAssetEditorView<?> viewOf(TestContext ctx, Class<?> working) {
        for (var open : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (open instanceof InputAssetEditorView<?> input && working.isInstance(input.working())) {
                return input;
            }
        }
        return null;
    }

    @Nullable
    private static UIElement cueView(TestContext ctx) {
        return viewOf(ctx, GameplayCueDocument.class);
    }

    @Nullable
    private static UIElement effectView(TestContext ctx) {
        return viewOf(ctx, EffectDocument.class);
    }

    private static GameplayCueDocument cue(TestContext ctx) {
        return (GameplayCueDocument) viewOf(ctx, GameplayCueDocument.class).working();
    }

    private static EffectDocument effect(TestContext ctx) {
        return (EffectDocument) viewOf(ctx, EffectDocument.class).working();
    }

    @Nullable
    private static ArrayConfiguratorGroup<?> listWithAdd(@Nullable UIElement root, String addId) {
        if (root == null) {
            return null;
        }
        List<ArrayConfiguratorGroup<?>> found = new ArrayList<>();
        collect(root, ArrayConfiguratorGroup.class, found);
        for (ArrayConfiguratorGroup<?> list : found) {
            if (addId.equals(list.addButton.getId())) {
                return list;
            }
        }
        return null;
    }

    private static List<String> labels(@Nullable UIElement root) {
        List<Label> found = new ArrayList<>();
        if (root != null) {
            collect(root, Label.class, found);
        }
        List<String> texts = new ArrayList<>(found.size());
        for (Label label : found) {
            texts.add(label.getText().getString());
        }
        return texts;
    }

    @SuppressWarnings("unchecked")
    private static <T> void collect(UIElement element, Class<?> type, List<T> into) {
        for (UIElement child : element.getChildren()) {
            if (type.isInstance(child)) {
                into.add((T) child);
            }
            collect(child, type, into);
        }
    }
}
