package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.gui.editor.input.InputAssetEditorView;
import com.lowdragmc.entitystudio.gui.editor.resource.TargetingPresetResource;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingPreset;
import com.lowdragmc.entitystudio.runtime.targeting.TargetingTaskTypes;
import com.lowdragmc.entitystudio.runtime.targeting.tasks.AoeSelection;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.FileResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * <b>A targeting preset is authored in its own tab</b> (doc 41 §10.6): double-click opens it, the add button
 * asks which kind of task, the task's own fields appear under its name, and Save puts it in the library and on
 * disk — the path an author takes, driven by real clicks.
 */
@LDLRegisterClient(name = "es_targeting_preset_editor", group = EsUiTest.EDITOR_GROUP, registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class TargetingPresetScenario implements UIScenario {

    private static final String PRESET_NAME = "ScenarioLockOn";
    private static final String PRESET_PATH = "es.targeting.scenario_path";

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "targeting").guiScale(2).scenarioTimeoutMs(90_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);

        s.settleMs(400).step("write an empty preset into the project", ctx -> {
            IResourceProvider<TargetingPreset> presets = EsUiTest.fileProvider(TargetingPresetResource.INSTANCE);
            ctx.require("the project has a writable preset library", presets != null);
            IResourcePath path = presets.createSubPath(PRESET_NAME);
            presets.addResource(path, new TargetingPreset());
            ctx.put(PRESET_PATH, path);
        });

        s.group("double-clicking a preset opens its task list", g -> {
            g.step("show the targeting presets",
                    ctx -> EsUiTest.openResourceType(ctx, TargetingPresetResource.INSTANCE))
                    .settleMs(500)
                    .waitUntil("the preset is in the grid", ctx -> cellNamed(
                            EsUiTest.resourceGrid(ctx, TargetingPresetResource.INSTANCE), PRESET_NAME) != null);
            doubleClickCell(g, "double-click the preset");
            g.settleMs(500)
                    .check("an editor tab opened for it", ctx -> view(ctx) != null)
                    .check("over a copy, not the library's object", ctx -> view(ctx).working() != stored(ctx))
                    .check("with the task list's add button", ctx -> ctx.count("#es_targeting_task_add") == 1);
        });

        s.group("the add button asks which kind, and the task's fields appear", g -> {
            g.step("press add", ctx -> EsUiTest.pressIn(ctx, view(ctx), "es_targeting_task_add"))
                    .settleMs(300);
            EsUiTest.clickMenuLeaf(g, "pick an area search",
                    TargetingTaskTypes.AOE.displayName().getString());
            g.settleMs(400)
                    .check("the working preset has one AOE task", ctx -> {
                        TargetingPreset working = (TargetingPreset) view(ctx).working();
                        ctx.log("tasks " + working.tasks());
                        return working.tasks().size() == 1 && working.tasks().getFirst() instanceof AoeSelection;
                    })
                    .check("drawn under its name, with its own rows", ctx -> {
                        List<String> labels = labels(view(ctx));
                        ctx.log("labels " + labels);
                        return labels.contains(TargetingTaskTypes.AOE.displayName().getString())
                                && labels.stream().anyMatch(label -> label.startsWith("Shape"));
                    })
                    .check("and the library does not have it yet", ctx -> stored(ctx).tasks().isEmpty())
                    .screenshot("99_targeting_preset_editor");
        });

        s.group("Save puts it in the library and on disk", g -> {
            EsUiTest.clickPoint(g, "press Save", EsUiTest.at("#es_input_save"));
            g.settleMs(500)
                    .check("the library's preset has the task", ctx ->
                            stored(ctx).tasks().size() == 1 && stored(ctx).tasks().getFirst() instanceof AoeSelection)
                    .check("and so does the file", ctx -> {
                        TargetingPreset onDisk = onDisk(ctx);
                        ctx.log("on disk " + (onDisk == null ? null : onDisk.tasks()));
                        return onDisk != null && onDisk.tasks().size() == 1
                                && onDisk.tasks().getFirst() instanceof AoeSelection;
                    });
        });

        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        // ⚠️ the library outlives the run — twenty runs must not leave twenty presets behind
        s.teardown("take the preset back out", ctx -> {
            IResourceProvider<TargetingPreset> presets = EsUiTest.fileProvider(TargetingPresetResource.INSTANCE);
            IResourcePath path = ctx.get(PRESET_PATH);
            if (presets != null && path != null) {
                presets.removeResource(path);
            }
        });
    }

    // ---- driving ----

    private static void doubleClickCell(ScenarioBuilder s, String label) {
        float[] at = new float[2];
        s.step(label + " :aim", ctx -> {
            var scroller = EsUiTest.resourceScroller(ctx, TargetingPresetResource.INSTANCE);
            ctx.require("the preset panel is on screen", scroller != null);
            UIElement cell = cellNamed(scroller.viewContainer, PRESET_NAME);
            ctx.require("the panel has the preset", cell != null);
            scroller.scrollToChild(cell);
            float[] point = EsUiTest.clickPointInside(ctx, "cell '" + PRESET_NAME + "'", cell, scroller);
            at[0] = point[0];
            at[1] = point[1];
            ctx.input().moveTo(at[0], at[1]);
        });
        s.step(label + " :click 1", ctx -> {
            ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
            ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
        });
        s.settleMs(30).step(label + " :click 2", ctx -> {
            ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
            ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
        });
    }

    // ---- reading ----

    @Nullable
    private static InputAssetEditorView<?> view(TestContext ctx) {
        for (var open : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (open instanceof InputAssetEditorView<?> input && input.working() instanceof TargetingPreset) {
                return input;
            }
        }
        return null;
    }

    private static TargetingPreset stored(TestContext ctx) {
        return EsUiTest.fileProvider(TargetingPresetResource.INSTANCE).getResource(ctx.<IResourcePath>get(PRESET_PATH));
    }

    /** Decoded with the provider's own reader: a resource file wraps the asset under {@code data}. */
    @Nullable
    private static TargetingPreset onDisk(TestContext ctx) {
        IResourcePath path = ctx.get(PRESET_PATH);
        IResourceProvider<TargetingPreset> provider = EsUiTest.fileProvider(TargetingPresetResource.INSTANCE);
        if (!(path instanceof FilePath filePath) || !filePath.file.isFile()
                || !(provider instanceof FileResourceProvider<TargetingPreset> files)) {
            return null;
        }
        try {
            CompoundTag tag = NbtIo.read(filePath.file.toPath());
            return tag == null ? null : files.deserializeNBT(tag, Platform.getFrozenRegistry());
        } catch (IOException e) {
            ctx.log("could not read " + filePath.file + ": " + e);
            return null;
        }
    }

    @Nullable
    private static UIElement cellNamed(@Nullable UIElement grid, String name) {
        if (grid == null) {
            return null;
        }
        for (UIElement cell : grid.getChildren()) {
            List<Label> found = new ArrayList<>();
            collect(cell, Label.class, found);
            if (!found.isEmpty() && name.equals(found.getFirst().getText().getString())) {
                return cell;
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
