package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.gui.editor.importer.*;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsAssetContainer;
import com.lowdragmc.entitystudio.gui.editor.physics.PhysicsAssetEditorView;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.PhysicsAssetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEventDispatcher;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.nbt.NbtIo;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A physics asset made with a model's import when asked</b> (doc 56 §29), in the library the editor runs on: mc_man's
 * source makes none by default; its file dropped on the physics asset panel's read-only tab opens the import dialog with
 * Create Physics Asset ticked, unticking and ticking it takes the physics asset out and back, and Import writes it; with
 * the source's Create Physics Asset ticked one is in its cache, beside its skeleton, with bodies; the
 * physics asset editor shows it on mc_man until something else is chosen; the model put in a Hierarchy holds it on its
 * Animation component — a tree an example or a preview builds does not. mc_man's settings are put back after.
 */
@LDLRegisterClient(
        name = "es_import_physics",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ImportPhysicsScenario implements UIScenario {

    private static final String SOURCE = "import_physics_source";
    private static final String FILE = "import_physics_file";
    private static final String WAS = "import_physics_was";
    private static final String BEFORE = "import_physics_before";

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "editor", "physics", "import").scenarioTimeoutMs(180_000);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.step("mc_man's source", ctx -> {
                    String ref = EsUiTest.firstRef(SourceModelResource.INSTANCE, "mc_man");
                    ctx.require("mc_man is in the library", ref != null);
                    ctx.put(SOURCE, ref);
                    ctx.put(WAS, source(ctx));
                })
                .check(
                        "by default its import makes none",
                        ctx -> !source(ctx).settings().createPhysicsAsset() && physicsFile(ctx) == null)
                // a double-click on a source opens it out into its assets, as its arrow does, and checks nothing
                .step("the source panel's tab with mc_man", ctx -> sourcePanel(ctx, true))
                .timeoutMs(5_000)
                .waitUntil("its tiles built, with their arrows", ctx -> !EsUiTest.descendantsWithIdPrefix(
                                ctx.requireUI().ui.rootElement, "es_expand_")
                        .isEmpty())
                .step("mc_man's source double-clicked in its panel", ImportPhysicsScenario::doubleClickSource)
                .timeoutMs(5_000)
                .waitUntil(
                        "it opened out into its assets, with no import report",
                        ctx -> !EsUiTest.descendantsWithIdPrefix(ctx.requireUI().ui.rootElement, "es_sub_")
                                        .isEmpty()
                                && EsUiTest.descendantsWithIdPrefix(ctx.requireUI().ui.rootElement, "es_import_report")
                                        .isEmpty())
                .step("double-clicked again", ImportPhysicsScenario::doubleClickSource)
                .timeoutMs(5_000)
                .waitUntil("folded back", ctx -> EsUiTest.descendantsWithIdPrefix(
                                ctx.requireUI().ui.rootElement, "es_sub_")
                        .isEmpty())
                .step(
                        "mc_man's file dropped on the physics asset panel's read-only tab, as a drop from the desktop is",
                        ctx -> {
                            var cache = EsUiTest.cacheProvider(PhysicsAssetResource.INSTANCE);
                            ctx.require(
                                    "the panel shows its cache",
                                    EsUiTest.openResourceType(ctx, PhysicsAssetResource.INSTANCE, cache));
                            var panel = EsUiTest.providerContainer(ctx, PhysicsAssetResource.INSTANCE, cache);
                            ctx.require("the cache tab's panel", panel != null);
                            ctx.put(BEFORE, writtenNow());
                            UIEvent drop = UIEvent.create(UIEvents.FILE_DROP);
                            drop.droppedFiles = List.of(new File(
                                    SourceCache.sourcesDir(), source(ctx).fileName()));
                            drop.target = panel;
                            UIEventDispatcher.dispatchEvent(drop);
                        })
                .timeoutMs(20_000)
                .waitUntil(
                        "the import dialog offers its physics asset, Create Physics Asset ticked",
                        ctx -> createTick(ctx) != null && createTick(ctx).toggle.isOn() && offered(ctx))
                .step(
                        "untick Create Physics Asset",
                        ctx -> createTick(ctx).toggle.setOn(false, true))
                .timeoutMs(20_000)
                .waitUntil("converted again, it offers none", ctx -> !offered(ctx))
                .step("tick it again", ctx -> createTick(ctx).toggle.setOn(true, true))
                .timeoutMs(20_000)
                .waitUntil("it offers one again", ImportPhysicsScenario::offered);
        // ⚠️ by the point: a Button fires on the press and the dialog closes, so a release aimed at the button finds
        // nothing
        EsUiTest.clickPoint(s, "Import", EsUiTest.at("#es_import_confirm"));
        s.timeoutMs(20_000)
                .waitUntil("a physics asset with bodies was written", ctx -> {
                    Set<File> now = writtenNow();
                    now.removeAll(ctx.<Set<File>>get(BEFORE));
                    if (now.size() != 1) {
                        return false;
                    }
                    try {
                        var wrapper = NbtIo.read(now.iterator().next().toPath());
                        return wrapper != null
                                && ImportedKind.PHYSICS.decode(wrapper.getCompound("data"))
                                        instanceof PhysicsAsset asset
                                && !asset.bodies.isEmpty();
                    } catch (IOException e) {
                        // still being written
                        return false;
                    }
                })
                .step("close the report", ctx -> {
                    for (UIElement report :
                            EsUiTest.descendantsWithIdPrefix(ctx.requireUI().ui.rootElement, "es_import_report")) {
                        if (report instanceof Dialog dialog) {
                            dialog.close();
                        }
                    }
                })
                .step(
                        "Create Physics Asset ticked, as its Inspector row ticks it",
                        ctx -> setSource(
                                ctx, ctx.<SourceModel>get(WAS).settings().withPhysicsAssetCreated(true)))
                .timeoutMs(5_000)
                .waitUntil("its import made a physics asset in its cache, with bodies", ctx -> {
                    File made = physicsFile(ctx);
                    PhysicsAsset asset = made == null
                            ? null
                            : AssetLookup.findByRef(
                                    PhysicsAssetResource.INSTANCE, new FilePath(made).getPathWithType());
                    ctx.put(FILE, made);
                    return asset != null && !asset.bodies.isEmpty() && !asset.constraints.isEmpty();
                })
                .check("opened, it is shown on mc_man", ctx -> ImportPhysics.madeFor(new FilePath(ctx.<File>get(FILE)))
                        .equals(PreviewSubject.source(ctx.get(SOURCE))))
                .check("put in a Hierarchy, the model's Animation holds it", ctx -> {
                    ESObject root = PrefabBuilder.instantiate(new ESObject("Placed"), source(ctx), true);
                    AnimationComponent animation = root == null ? null : root.getComponent(AnimationComponent.class);
                    return animation != null
                            && animation
                                    .physicsAssetRef()
                                    .ref()
                                    .equals(new FilePath(ctx.<File>get(FILE)).getPathWithType());
                })
                .check("built for an example or a preview, it does not", ctx -> {
                    ESObject root = PrefabBuilder.instantiate(new ESObject("Built"), source(ctx));
                    AnimationComponent animation = root == null ? null : root.getComponent(AnimationComponent.class);
                    return animation != null && animation.physicsAssetRef().isEmpty();
                })
                .step("open it in the physics asset editor, as a double-click on it does", ctx -> {
                    FilePath path = new FilePath(ctx.<File>get(FILE));
                    for (var entry :
                            PhysicsAssetResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
                        if (entry.path().equals(path)) {
                            var container =
                                    PhysicsAssetResource.INSTANCE.createResourceProviderContainer(entry.provider());
                            container.setEditor(EsUiTest.editor(ctx));
                            container.editResource(entry.path());
                            return;
                        }
                    }
                    ctx.require("its cache's physics asset is listed", false);
                })
                .timeoutMs(10_000)
                .waitUntil("open on mc_man, its rig shown", ctx -> {
                    PhysicsAssetEditorView view = PhysicsAssetContainer.openOn(new FilePath(ctx.<File>get(FILE)));
                    return view != null
                            && view.state().document.previewSubject().equals(PreviewSubject.source(ctx.get(SOURCE)))
                            && view.preview().previewedSkeleton() != null;
                })
                .settleMs(800)
                .screenshot("import_physics_01_on_its_model")
                // the cache's own "no" to a copy is about copying in place; the tab's Create Copy asks for a writable
                // library, and did nothing while the container passed that "no" on
                .check(
                        "its cache's physics asset may be copied out",
                        ctx -> copiesOut(
                                ctx,
                                PhysicsAssetResource.INSTANCE,
                                path -> path.equals(new FilePath(ctx.<File>get(FILE)))))
                .check(
                        "and so may a material the import made",
                        ctx -> copiesOut(
                                ctx,
                                MaterialResource.INSTANCE,
                                path -> path instanceof FilePath file && inCacheOf(ctx, file.file)));
        s.teardown("close the editor", ctx -> ctx.mc().setScreen(null));
        // by the folder's own listing, so a run that stopped after Import still leaves nothing behind
        s.teardown("the physics asset the dialog wrote deleted", ctx -> {
            Set<File> before = ctx.get(BEFORE);
            if (before != null) {
                Set<File> written = writtenNow();
                written.removeAll(before);
                written.forEach(File::delete);
            }
        });
        s.teardown("mc_man's settings put back, its cache made again without one", ctx -> {
            SourceModel was = ctx.get(WAS);
            if (was != null) {
                setSource(ctx, was.settings());
            }
        });
    }

    /**
     * Whether the container a double-click would open the first matching entry through lets it be copied — the
     * predicate behind both the panel's Copy and the tab's copy button. False when nothing matches.
     */
    private static <T> boolean copiesOut(TestContext ctx, Resource<T> resource, Predicate<IResourcePath> which) {
        for (var entry : resource.getResourceInstance().listAllResourceEntries()) {
            if (which.test(entry.path())) {
                var container = resource.createResourceProviderContainer(entry.provider());
                Predicate<IResourcePath> canCopy = ctx.getField(container, "canCopy");
                ctx.log(resource.getName() + " " + entry.path().getPathWithType() + " copies out: "
                        + canCopy.test(entry.path()));
                return canCopy.test(entry.path());
            }
        }
        return false;
    }

    /** Whether {@code file} is under mc_man's cache folder, however either path was written. */
    private static boolean inCacheOf(TestContext ctx, File file) {
        return file.toPath()
                .toAbsolutePath()
                .normalize()
                .startsWith(SourceCache.cacheDir(source(ctx).uuid())
                        .toPath()
                        .toAbsolutePath()
                        .normalize());
    }

    /** What the source's Inspector does when a setting changes: the entry rewritten, the source imported again. */
    private static void setSource(TestContext ctx, ImportSettings settings) {
        String ref = ctx.get(SOURCE);
        for (var entry : SourceModelResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
            if (entry.path().getPathWithType().equals(ref) && entry.getResource() != null) {
                SourceModel source = entry.getResource();
                SourceModel changed = new SourceModel(source.fileName(), source.uuid(), settings);
                entry.provider().addResource(entry.path(), changed);
                ImportSettingsEditor.apply(changed);
                AssetLookup.invalidate();
                return;
            }
        }
        ctx.require("mc_man's library entry", false);
    }

    /** The import dialog's Create Physics Asset tick. */
    @Nullable
    private static BooleanConfigurator createTick(TestContext ctx) {
        for (UIElement row :
                EsUiTest.descendantsWithIdPrefix(ctx.requireUI().ui.rootElement, "es_import_create_physics_asset")) {
            if (row instanceof BooleanConfigurator tick) {
                return tick;
            }
        }
        return null;
    }

    private static boolean offered(TestContext ctx) {
        return !EsUiTest.descendantsWithIdPrefix(ctx.requireUI().ui.rootElement, "es_import_item_physics_")
                .isEmpty();
    }

    /** The physics asset files where the dialog writes, the library's own folder. */
    private static Set<File> writtenNow() {
        File[] files = ModelImportDialog.defaultFolder()
                .listFiles((dir, name) -> name.endsWith(ImportedKind.PHYSICS.extension()));
        return files == null ? new HashSet<>() : new HashSet<>(Arrays.asList(files));
    }

    /** What a double-click on mc_man's tile runs, on the panel showing it. */
    private static void doubleClickSource(TestContext ctx) {
        sourcePanel(ctx, false);
    }

    private static void sourcePanel(TestContext ctx, boolean open) {
        for (var entry : SourceModelResource.INSTANCE.getResourceInstance().listAllResourceEntries()) {
            if (entry.path().getPathWithType().equals(ctx.get(SOURCE))) {
                if (open) {
                    ctx.require(
                            "the panel shows its tab",
                            EsUiTest.openResourceType(ctx, SourceModelResource.INSTANCE, entry.provider()));
                    return;
                }
                var panel = EsUiTest.providerContainer(ctx, SourceModelResource.INSTANCE, entry.provider());
                ctx.require("its tab's panel", panel != null);
                panel.editResource(entry.path());
                return;
            }
        }
        ctx.require("mc_man's source is listed", false);
    }

    private static SourceModel source(TestContext ctx) {
        return AssetLookup.findByRef(SourceModelResource.INSTANCE, ctx.get(SOURCE));
    }

    private static File physicsFile(TestContext ctx) {
        SourceModel source = source(ctx);
        File[] files = source == null
                ? null
                : new File(SourceCache.cacheDir(source.uuid()), ImportedKind.PHYSICS.folder)
                        .listFiles((dir, name) -> name.endsWith(".nbt"));
        return files == null || files.length != 1 ? null : files[0];
    }
}
