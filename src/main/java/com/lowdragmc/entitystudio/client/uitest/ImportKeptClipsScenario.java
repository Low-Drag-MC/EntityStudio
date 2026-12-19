package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.io.NbtFiles;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipEditorView;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipProviderContainer;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportIssue;
import com.lowdragmc.entitystudio.gui.editor.importer.ImportedClips;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceClipRows;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceClipSettings;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.FileResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The clips a source keeps a setting for, in its Inspector (doc 95 §8): selecting the source in the Resources panel
 * lists each with the flags it has on, a name the import no longer writes marked and explained, and a button that
 * forgets it. Forgetting one leaves the other as it was; forgetting an imported clip turns its flags off in its file
 * too, and a tab open on it shows them off with nothing to save; and a clip set from elsewhere (the clip editor's Save)
 * shows up without selecting the source again.
 */
@LDLRegisterClient(
        name = "es_import_kept_clips",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ImportKeptClipsScenario implements UIScenario {

    private static final String FILE = "es_uitest_kept_clips.gltf";
    private static final String SOURCE = "es.ikc_source";
    private static final String RECORD = "es.ikc_record";
    private static final String GUI_SCALE = "es.ikc_gui_scale";
    private static final String GLIDE_BYTES = "es.ikc_glide_bytes";
    private static final String GLIDE = ImportedClipRootMotionScenario.CLIP_NAME;
    /** A clip the model does not have: one renamed or taken out of the file since it was set. */
    private static final String GONE = "gone";

    private static final SourceClipSettings.ClipFlags ON = new SourceClipSettings.ClipFlags(true, false);
    private static final SourceClipSettings.ClipFlags LOCKED = new SourceClipSettings.ClipFlags(true, true);

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "import", "clip")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.teardown("put the gui scale back", ctx -> {
            Integer scale = ctx.get(GUI_SCALE);
            if (scale != null && !scale.equals(ctx.mc().options.guiScale().get())) {
                ctx.mc().options.guiScale().set(scale);
                ctx.mc().resizeDisplay();
            }
        });
        s.teardown("take the import out of the library", ctx -> {
            IResourcePath record = ctx.get(RECORD);
            if (record != null) {
                records().removeResource(record);
            }
            SourceModel source = ctx.get(SOURCE);
            if (source != null) {
                SourceCache.remove(source);
            }
            new File(SourceCache.sourcesDir(), FILE).delete();
            AssetLookup.invalidate();
            ClipResource.INSTANCE.getResourceInstance().clearCache();
        });
        EsUiTest.openEditorWithProject(s);
        s.step("import a model with one clip, its record keeping root motion for it and for one it lacks", ctx -> {
            SourceModel source = SourceModel.create(FILE);
            source = source.withClips(source.clips().with(GLIDE, ON).with(GONE, LOCKED));
            ctx.put(SOURCE, source);
            try {
                ImportedClipRootMotionScenario.writeModel(new File(SourceCache.sourcesDir(), FILE), 0);
            } catch (IOException e) {
                ctx.require("the model is written: " + e, false);
            }
            for (ImportIssue issue : SourceCache.ensureParsed(source)) {
                ctx.require("imported without errors: " + issue, issue.severity() != ImportIssue.Severity.ERROR);
            }
            IResourcePath record = records().createSubPath("es_uitest_kept_clips");
            ctx.require("its record is written", records().addResource(record, source));
            ctx.put(RECORD, record);
            AssetLookup.invalidate();
            ClipResource.INSTANCE.getResourceInstance().clearCache();
        });
        s.check("control: the import wrote the glide, root motion on, and no clip called gone", ctx -> {
            try {
                CompoundTag glide = NbtFiles.read(glideFile(ctx).toPath());
                ctx.put(GLIDE_BYTES, Files.readAllBytes(glideFile(ctx).toPath()));
                return glide.getCompound("data").getBoolean("enableRootMotion")
                        && !ImportedClips.fileOf(ctx.get(SOURCE), GONE).exists();
            } catch (IOException e) {
                ctx.log("io: " + e);
                return false;
            }
        });

        selectSource(s, "select it in the Resources panel");
        s.check("⭐ a row each, by name, with the flags each has on", ctx -> {
            String glide = label(ctx, GLIDE);
            String gone = label(ctx, GONE);
            ctx.log("rows: [" + glide + "] [" + gone + "], title " + title(ctx));
            String rootMotion = Component.translatable("es.clip.root_motion").getString();
            String lock = Component.translatable("es.clip.force_root_lock").getString();
            return glide.startsWith(GLIDE)
                    && glide.contains(rootMotion)
                    && !glide.contains(lock)
                    && gone.startsWith(GONE)
                    && gone.contains(rootMotion)
                    && gone.contains(lock)
                    && title(ctx).endsWith("(2)");
        });
        s.check("⭐ only the clip the import no longer writes is marked, with a note on why", ctx -> {
            String missing =
                    Component.translatable("es.import.kept_clips.missing").getString();
            return label(ctx, GONE).contains(missing)
                    && note(row(ctx, GONE))
                            .equals(Component.translatable("es.import.kept_clips.missing.tips")
                                    .getString())
                    && !label(ctx, GLIDE).contains(missing)
                    && note(row(ctx, GLIDE)).isEmpty();
        });
        s.check(
                "the source can be written, so its buttons can be pressed",
                ctx -> remove(ctx, GONE).isActive() && remove(ctx, GLIDE).isActive());
        s.step("the mouse out of the way", ImportKeptClipsScenario::parkMouse);
        s.settleMs(400).screenshot("es_import_kept_clips_default");
        s.check("the rows fit the Inspector, the buttons in one column", ImportKeptClipsScenario::fits);

        s.step("a narrow window", ctx -> {
            ctx.put(GUI_SCALE, ctx.mc().options.guiScale().get());
            ctx.mc().options.guiScale().set(4);
            ctx.mc().resizeDisplay();
        });
        s.frames(3);
        scrollIntoView(s);
        s.step("the mouse out of the way", ImportKeptClipsScenario::parkMouse);
        s.settleMs(800).screenshot("es_import_kept_clips_narrow");
        s.check("⭐ the rows fit the narrow Inspector too: names clipped, buttons whole", ImportKeptClipsScenario::fits);
        s.step("the window as it was", ctx -> {
            ctx.mc().options.guiScale().set(ctx.<Integer>get(GUI_SCALE));
            ctx.mc().resizeDisplay();
        });
        s.frames(3);
        scrollIntoView(s);

        EsUiTest.clickPoint(s, "Remove on gone", ctx -> centre(remove(ctx, GONE)));
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ forgotten by the record, and its row gone",
                        ctx -> stored(ctx).clips().byClip().keySet().equals(Set.of(GLIDE))
                                && row(ctx, GONE) == null
                                && row(ctx, GLIDE) != null
                                && title(ctx).endsWith("(1)"));
        s.check("⭐ control: the glide kept as it was, its file untouched, and no file made for gone", ctx -> {
            try {
                return stored(ctx).clips().flags(GLIDE).equals(ON)
                        && Arrays.equals(
                                ctx.get(GLIDE_BYTES),
                                Files.readAllBytes(glideFile(ctx).toPath()))
                        && !ImportedClips.fileOf(ctx.get(SOURCE), GONE).exists()
                        && stored(ctx)
                                .settings()
                                .equals(ctx.<SourceModel>get(SOURCE).settings());
            } catch (IOException e) {
                ctx.log("io: " + e);
                return false;
            }
        });

        s.step(
                "open the glide in the clip editor",
                ctx -> EsUiTest.openByRef(ctx, ClipResource.INSTANCE, new FilePath(glideFile(ctx)).getPathWithType()));
        s.timeoutMs(20_000)
                .waitUntil(
                        "control: its tab shows root motion ticked, nothing to save",
                        ctx -> clipTab(ctx) != null
                                && ctx.exists("#es_clip_root_motion")
                                && rootMotionTicked(ctx)
                                && !clipTab(ctx).isDirty());
        selectSource(s, "the source selected again");
        EsUiTest.clickPoint(s, "Remove on the glide", ctx -> centre(remove(ctx, GLIDE)));
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ the record keeps nothing, and the list says so",
                        ctx -> stored(ctx).clips().isEmpty()
                                && row(ctx, GLIDE) == null
                                && title(ctx).endsWith("(0)"));
        s.check("⭐ the glide's file has root motion off again, and the library hands it out off", ctx -> {
            try {
                CompoundTag file = NbtFiles.read(glideFile(ctx).toPath());
                ClipResource.INSTANCE.getResourceInstance().clearCache();
                var clip = AssetLookup.findByRef(ClipResource.INSTANCE, new FilePath(glideFile(ctx)).getPathWithType());
                return !file.getCompound("data").contains("enableRootMotion")
                        && clip != null
                        && !clip.enableRootMotion();
            } catch (IOException e) {
                ctx.log("io: " + e);
                return false;
            }
        });
        s.timeoutMs(3_000)
                .waitUntil(
                        "⭐ the open tab takes it in: unticked, and nothing to save",
                        ctx -> !clipTab(ctx).state().document.enableRootMotion()
                                && !rootMotionTicked(ctx)
                                && !clipTab(ctx).isDirty());

        s.step(
                "set on the glide again, as the clip editor's Save does",
                ctx -> ctx.require("set", ImportedClips.setRootMotion(glideFile(ctx), true, false)));
        s.timeoutMs(5_000)
                .waitUntil(
                        "⭐ listed again without selecting the source again",
                        ctx -> row(ctx, GLIDE) != null && title(ctx).endsWith("(1)"));
    }

    /** Selects the source in the Resources panel, and has its list in view in the Inspector. */
    private static void selectSource(ScenarioBuilder s, String label) {
        s.step(label, ctx -> {
            ctx.require(
                    "the panel lists source models",
                    EsUiTest.openResourceType(ctx, SourceModelResource.INSTANCE, records()));
            var panel = EsUiTest.providerContainer(ctx, SourceModelResource.INSTANCE, records());
            ctx.require("the library's page is on screen", panel != null);
            panel.selectResource(ctx.get(RECORD));
        });
        s.timeoutMs(10_000)
                .waitUntil("the Inspector lists what it keeps", ctx -> ctx.exists("#" + SourceClipRows.GROUP_ID));
        scrollIntoView(s);
    }

    @Nullable
    private static ClipEditorView clipTab(TestContext ctx) {
        return ClipProviderContainer.openView(new FilePath(glideFile(ctx)));
    }

    private static boolean rootMotionTicked(TestContext ctx) {
        return ((BooleanConfigurator) ctx.el("#es_clip_root_motion").element()).toggle.isOn();
    }

    private static FileResourceProvider<SourceModel> records() {
        return ResourceFolders.library(SourceModelResource.INSTANCE);
    }

    private static SourceModel stored(TestContext ctx) {
        SourceModel stored = records().getResource(ctx.<IResourcePath>get(RECORD));
        ctx.require("the record is in the library", stored != null);
        return stored;
    }

    private static File glideFile(TestContext ctx) {
        return ImportedClips.fileOf(ctx.get(SOURCE), GLIDE);
    }

    private static ConfiguratorGroup group(TestContext ctx) {
        return ctx.el("#" + SourceClipRows.GROUP_ID).as(ConfiguratorGroup.class);
    }

    private static String title(TestContext ctx) {
        return group(ctx).getLabel().getString();
    }

    @Nullable
    private static Configurator row(TestContext ctx, String clip) {
        List<UIElement> found = EsUiTest.descendantsWithIdPrefix(group(ctx), SourceClipRows.rowId(clip));
        for (UIElement element : found) {
            if (element instanceof Configurator row
                    && SourceClipRows.rowId(clip).equals(row.getId())) {
                return row;
            }
        }
        return null;
    }

    private static String label(TestContext ctx, String clip) {
        Configurator row = row(ctx, clip);
        ctx.require("a row for " + clip, row != null);
        return row.getLabel().getString();
    }

    /** What hovering the row's name says, beside the name itself. */
    private static String note(Configurator row) {
        var tooltips = row.label.getStyle().tooltips();
        StringBuilder text = new StringBuilder();
        if (tooltips != null) {
            for (Component line : tooltips.asList()) {
                text.append(line.getString());
            }
        }
        return text.toString();
    }

    private static Button remove(TestContext ctx, String clip) {
        return ctx.el("#" + SourceClipRows.removeId(clip)).as(Button.class);
    }

    private static float[] centre(UIElement element) {
        ElementBounds bounds = ElementBounds.of(element);
        return new float[] {bounds.centerX(), bounds.centerY()};
    }

    /**
     * Each row inside the Inspector, its name given some room and its button whole and inside the row, the buttons in
     * one column.
     */
    private static boolean fits(TestContext ctx) {
        ElementBounds inspector = ElementBounds.of(EsUiTest.editor(ctx).inspectorView);
        boolean fits = Math.abs(ElementBounds.of(remove(ctx, GLIDE)).right()
                        - ElementBounds.of(remove(ctx, GONE)).right())
                < 0.5f;
        for (String clip : List.of(GLIDE, GONE)) {
            Configurator row = row(ctx, clip);
            ElementBounds line = ElementBounds.of(row);
            ElementBounds name = ElementBounds.of(row.label);
            ElementBounds button = ElementBounds.of(remove(ctx, clip));
            ctx.log(clip + ": inspector " + inspector + ", row " + line + ", name " + name + ", button " + button);
            fits &= name.width() > 8
                    && button.width() > 16
                    && button.x() >= name.right() - 0.5f
                    && button.right() <= line.right() + 0.5f
                    && line.right() <= inspector.right() + 0.5f;
        }
        return fits;
    }

    /** The group scrolled into the Inspector's view, as an author would scroll to it. */
    private static void scrollIntoView(ScenarioBuilder s) {
        s.step("the list scrolled into view", ctx -> {
            ConfiguratorGroup group = group(ctx);
            for (UIElement at = group.getParent(); at != null; at = at.getParent()) {
                if (at instanceof ScrollerView scroller && scroller.scrollToChild(group)) {
                    return;
                }
            }
        });
        s.frames(3);
    }

    private static void parkMouse(TestContext ctx) {
        var window = ctx.mc().getWindow();
        ctx.input().moveTo(window.getGuiScaledWidth() * 0.6f, window.getGuiScaledHeight() * 0.97f);
    }
}
