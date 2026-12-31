package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.camera.ESCameraDriver;
import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.client.debug.DebuggerWindow;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.control.AlphaInputType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SkeletalControlNode;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.PrefabSession;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.ABPEditorView;
import com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample;
import com.lowdragmc.entitystudio.gui.editor.importer.CacheResourceProvider;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.montage.MontageEditorView;
import com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.entity.ESAttachments;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.eventgraph.EventGraphExecution;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.*;
import com.lowdragmc.lowdraglib2.editor.keymap.KeyChord;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.EditorWindow;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.browser.AssetBrowser;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceContainer;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.editor.ui.view.ResourceView;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.TextTexture;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Tab;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphViewPreferences;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ServerContext;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.capture.FrameCapture;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.io.File;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * What every EntityStudio scenario needs: opening the editor, getting fixtures into the library,
 * and finding the live objects an assertion wants to look at.
 *
 * <p>The step vocabulary is LDLib2's ({@code ScenarioBuilder}/{@code TestContext}); this only adds
 * the EntityStudio-shaped pieces on top. Anything that resolves a live view or component is a
 * lookup here rather than a field on a scenario, because the editor rebuilds its panes freely and a
 * reference captured at definition time is stale by the time a step runs.
 */
public final class EsUiTest {

    /** Ids assigned to live elements so selectors — and the runner's hit test — can reach them. */
    public static final String DRAG_SOURCE = "#es_drag_source";
    /** Outliner rows carry ids of their own ({@code AbpOutlinerPanel.rowId}) — see {@link #row}. */
    public static final String ROW = "#es_row_";

    /**
     * <b>The group the editor-UI scenarios are in, which is not the one a sweep runs.</b>
     *
     * <p>{@code -PldTest=group:entitystudio} is what is run to find out what broke, and these are
     * not what breaks: they drive the editor's own chrome — a row is drawn, a dialog opens, a drop
     * lands — and the author is sitting in front of that chrome and reports it long before a sweep
     * would. Measured, they were 177 of the sweep's 547 seconds. So they are out of it, the same way
     * {@code es_bench} is: a deliberate run rather than a toll on every one.
     *
     * <p>Run them when the editor is what changed:
     * {@code gradlew runParTest verifyParTest -PldTest=group:entitystudio_editor -PldTestJobs=4}.
     */
    public static final String EDITOR_GROUP = "entitystudio_editor";

    // ⚠️ Why nearly every scenario here says `settleAfterAssertions(false)`, why one does not, and
    // why none of them lowers `defaultSettleMs`.
    //
    // Measured over a full sweep: 70% of this suite's wall clock was settle and 18% was the steps
    // themselves — the four editor scenarios idled 207 seconds to do 14 seconds of work. Of that,
    // 215 seconds sat on ASSERT steps, 160 of them written by hand as `.settleMs(400).check(..)`.
    // A settle runs AFTER the step it is attached to, so not one of those ever delayed its own
    // assertion; they only delayed whatever came next. Dropping them cannot turn a red green —
    // every assertion keeps the timing it already had, which comes from the settle of the step
    // before it — so the option is a straight removal of dead time.
    //
    // It cannot turn a red green, but it can turn a green red, and did in eight places: those were
    // scenarios leaning on the pause to let TIME PASS, which is a thing to ask for with an idle step
    // of its own. Seven were rewritten that way; es_anim_dynamics_ride keeps the idle instead and
    // says why on its own `configure` — it measures a physics chain against a moving animation.
    //
    // The 60 ms default is a different thing and is load-bearing: it is one client tick plus a
    // margin, and `ModularUI#tick()` at 20 Hz is what refreshes data-bound labels. At 30 ms
    // es_skeleton_editor went red on "and it followed back", where the step before types a profile
    // name into a field and the row below had not caught up yet. Leave it at 60.

    private EsUiTest() {}

    /** The editor's settings as a scenario found them — see {@link #openEditor}. */
    private static final String EDITOR_PREFS = "es.editor_prefs";

    private static final String GRAPH_VIEW_SETUP = "es.graph_view_setup";

    // ---- opening the editor ----

    /**
     * Opens the editor.
     *
     * <p>A loaded world is required, and not because the editor needs one: building it constructs a
     * {@code TrackedDummyWorld}, which resolves the {@code dimension_type} registry, and that only
     * exists once a level is loaded. Hence {@code requiresWorld} stays on for every scenario here.
     */
    public static void openEditor(ScenarioBuilder s) {
        // ⚠️ The editor's settings are put back as they were: a serial run plays in runs/client, the same game
        // directory the author works in, and scenarios that turned FX Scrub or Bones off left them off for the author
        // the first time only: a scenario that opens the editor again has already changed some
        s.step("remember the editor's settings", ctx -> {
            if (ctx.get(EDITOR_PREFS) == null) {
                ctx.put(EDITOR_PREFS, EditorPrefs.snapshot());
            }
        });
        s.teardown("put the editor's settings back", ctx -> {
            if (ctx.get(EDITOR_PREFS) instanceof CompoundTag saved) {
                EditorPrefs.restore(saved);
            }
        });
        ownGraphViewSetup(s);
        s.openModularUI("the EntityStudio editor", ctx -> new ModularUI(
                                UI.of(EditorWindow.open(ESEditor.WINDOW_ID, ESEditor::new)
                                        .setId("es_editor")))
                        .shouldCloseOnEsc(false)
                        .shouldCloseOnKeyInventory(false))
                .awaitModularUI()
                .waitUntil(
                        "the editor has laid out",
                        ctx -> ESEditor.current() != null && ESEditor.current().getSizeWidth() > 0);
    }

    /**
     * Has the graph views start as the editor makes them, and keeps what the scenario moves in them to itself: panels
     * one scenario folds or narrows stay so for the next one, and for the author.
     */
    private static void ownGraphViewSetup(ScenarioBuilder s) {
        s.step("graph views as the editor makes them", ctx -> {
            if (ctx.get(GRAPH_VIEW_SETUP) != null) {
                return;
            }
            Path file = ctx.outDir().resolve("graph_view_" + UUID.randomUUID() + ".json");
            ctx.put(GRAPH_VIEW_SETUP, file);
            GraphViewPreferences.setFile(file);
        });
        s.teardown("put the graph views' setup back", ctx -> GraphViewPreferences.setFile(null));
    }

    public static void loadProject(ScenarioBuilder s) {
        s.settleMs(400).step("open an empty prefab", ctx -> editor(ctx).loadProject(new ESPrefabProject(), null));
    }

    /** Opens the editor on an empty prefab — how all but the smoke scenario start. */
    public static void openEditorWithProject(ScenarioBuilder s) {
        openEditor(s);
        loadProject(s);
    }

    /**
     * Opens the editor on a prefab {@code build} makes, written to the library as {@code name} and deleted on teardown,
     * saying no to saving whatever was open; waits until its {@code named} object is in the editor.
     *
     * <p>For a scenario that undoes: an object added to an open document outside the History is gone the first time
     * an undo reaches the History's first entry, which puts the document back as it was opened.
     */
    public static void openEditorWithPrefab(ScenarioBuilder s, String name, Supplier<ESObject> build, String named) {
        String prefabKey = "es.written_prefab." + name;
        String before = prefabKey + ".before";
        openEditorWithProject(s);
        s.step("write the prefab " + name, ctx -> ctx.put(prefabKey, EsFixtures.writePrefab(name, build.get())));
        s.teardown("delete the prefab " + name, ctx -> EsFixtures.deletePrefab(ctx, ctx.get(prefabKey)));
        s.settleMs(400).step("open it", ctx -> {
            File file = PrefabLoader.fileFor(ctx.get(prefabKey));
            ctx.put(before, Optional.ofNullable(editor(ctx).prefabRoot()));
            try {
                editor(ctx).loadProject(ESPrefabProject.TYPE.loadProjectFromFile(file), file);
            } catch (Exception e) {
                ctx.require("the prefab opened: " + e, false);
            }
        });
        s.settleMs(300).timeoutMs(10_000).waitUntil("the prefab is in the editor", ctx -> {
            for (var button : ctx.query().select(".__reject-button__").list()) {
                var bounds = ElementBounds.of(button.element());
                ctx.input().moveTo(bounds.centerX(), bounds.centerY());
                ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
                ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
            }
            ESObject root = editor(ctx).prefabRoot();
            Optional<ESObject> was = ctx.get(before);
            return root != null
                    && (was == null || was.isEmpty() || was.get() != root)
                    && root.findByName(named) != null
                    && ctx.query().type(Dialog.class).count() == 0;
        });
    }

    /**
     * Re-parses every source model through {@code SourceCache} — the production import path.
     *
     * <p>Not optional for anything that touches clips: root motion is extracted into the CACHE, so
     * a library populated by an earlier build has clips with none.
     */
    public static void reimportSources(ScenarioBuilder s) {
        s.timeoutMs(60_000).step("re-import every source model", ctx -> {
            adoptUnregisteredSources();
            AssetLookup.forEachEntry(
                    SourceModelResource.INSTANCE,
                    (name, source) -> ctx.log("re-imported " + name + " ("
                            + SourceCache.ensureParsed(source).size() + " issues)"));
        });
    }

    /**
     * Sources authored already facing the way Minecraft calls forward, so the import must
     * <b>not</b> flip them.
     *
     * <p>A per-file fact, and the reason {@code rotateY180} is a per-source setting with an
     * inspector row rather than a pipeline constant: most exports need the flip, this one does not,
     * and nothing in the file says which. A user picks the source in the Resources panel and turns
     * the row off; a fixture that adopts a folder full of files without a user has to say it here.
     *
     * <p>Getting it wrong is quiet — the character simply faces backwards, which reads as a bug in
     * the renderer or the mover rather than as an import setting.
     */
    private static final Set<String> AUTHORED_FACING_FORWARD =
            Set.of("mc_man.glb", "mc_man_fist.glb", "hf_man.glb", "spider.glb", "es_test_katana.glb");

    /**
     * Sources taken at one block a unit, as an import takes a file by default: the ones made in Blender
     * on the built-in player. Every other file in the library is a person in units of its own, brought to
     * {@code ESObject.AUTHORED_HEIGHT} ({@code studio_entity}'s standing height) as its author would set it
     * in the Resources panel.
     *
     * <p>The same shape as {@link #AUTHORED_FACING_FORWARD} and for the same reason: a per-file fact
     * that a user answers in the Resources panel and a fixture with no user has to state.
     *
     * <p>⚠️ Measured against the <b>bind pose</b> ({@code PrefabBuilder.measureHeight}), not the standing
     * pose. That is the importer's rule, not a slip.
     */
    private static final Set<String> AT_SCALE = Set.of("es_test_blade.glb", "es_test_katana.glb");

    /**
     * Registers any glb sitting in the managed {@code sources/} folder that the library does not
     * know about yet — the "someone handed me their project folder" case, and how fixtures get in
     * without going through the file dialog.
     */
    private static void adoptUnregisteredSources() {
        File[] files =
                SourceCache.sourcesDir().listFiles((dir, name) -> name.endsWith(".glb") || name.endsWith(".gltf"));
        if (files == null) {
            return;
        }
        Set<String> known = new HashSet<>();
        AssetLookup.forEachEntry(SourceModelResource.INSTANCE, (name, source) -> known.add(source.fileName()));
        IResourceProvider<SourceModel> provider = fileProvider(SourceModelResource.INSTANCE);
        if (provider == null) {
            return;
        }
        for (File file : files) {
            if (known.contains(file.getName())) {
                continue;
            }
            SourceModel source = SourceModel.create(file.getName());
            if (AUTHORED_FACING_FORWARD.contains(file.getName())) {
                source = new SourceModel(
                        source.fileName(), source.uuid(), source.settings().facingAuthoredForward());
            }
            if (!AT_SCALE.contains(file.getName())) {
                source = new SourceModel(
                        source.fileName(), source.uuid(), source.settings().withFitHeight(ESObject.AUTHORED_HEIGHT));
            }
            SourceCache.ensureParsed(source);
            provider.addResource(provider.createSubPath(file.getName().replaceAll("\\.(gltf|glb)$", "")), source);
            EntityStudio.LOGGER.info("[uitest] adopted unregistered source {}", file.getName());
        }
    }

    // ---- the library ----

    /** First library reference of a resource type, as a {@code type(path)} string. */
    @Nullable
    public static String firstRef(Resource<?> resource, @Nullable String preferredName) {
        String fallback = null;
        for (var entry : AssetLookup.listRefs(resource)) {
            // the name in the path, not the listed one: a name another source claimed first is
            // listed as "name (model)" here, and the preference would silently miss its asset
            if (preferredName != null && AssetLookup.assetName(entry.getKey()).equalsIgnoreCase(preferredName)) {
                return entry.getKey();
            }
            if (fallback == null) {
                fallback = entry.getKey();
            }
        }
        return fallback;
    }

    /**
     * Brings the Resources panel to a given resource type AND to the provider the caller names.
     *
     * <p>Both halves are needed. The type strip is icons only, so picking one by position would
     * be a guess that breaks the next time a type is registered; and selecting the type alone
     * lands on whichever provider is first — usually {@code built-in}, which is empty — so the
     * panel looks broken rather than merely unfocused.
     *
     * <p>⚠️ The Resources view shares its dock with Preview, and the editor remembers which of them
     * was last on top. Left behind Preview, the grid is still in the element tree, so {@code hasCell}
     * answers as usual, but a double-click lands on whatever is drawn over it. So bring the view
     * itself to the front, not just the type tab inside it.
     */
    @SuppressWarnings("unchecked")
    public static <T> boolean openResourceType(
            TestContext ctx, Resource<T> resource, @Nullable IResourceProvider<T> provider) {
        for (var view : editor(ctx).rootWindow.getAllViews()) {
            if (!(view instanceof ResourceView resourceView)) {
                continue;
            }
            for (var entry : resourceView.tabView.getTabContents().entrySet()) {
                if (entry.getValue() instanceof ResourceContainer<?> container
                        && container.resourceInstance.resource == resource) {
                    bringToFront(resourceView);
                    resourceView.tabView.selectTab(entry.getKey());
                    if (provider != null) {
                        ((ResourceContainer<T>) container).selectProvider(provider);
                    }
                    return true;
                }
            }
        }
        return false;
    }

    /** Makes a docked view the visible one in its dock, expanding the dock if it was collapsed. */
    public static void bringToFront(View view) {
        var container = view.getViewContainer();
        if (container == null) {
            return;
        }
        if (container.isCollapse()) {
            container.expand();
        }
        if (!container.isViewSelected(view)) {
            container.selectView(view);
        }
    }

    /**
     * The read-only derived-import provider of a resource type — where every imported clip, mesh,
     * material and skeleton actually is.
     */
    @Nullable
    @SuppressWarnings("unchecked")
    public static <T> IResourceProvider<T> cacheProvider(Resource<T> resource) {
        for (var providers :
                resource.getResourceInstance().getBuiltinProviders().values()) {
            for (var candidate : providers) {
                if (candidate instanceof CacheResourceProvider<?>) {
                    return (IResourceProvider<T>) candidate;
                }
            }
        }
        return null;
    }

    /**
     * The live container for ONE provider of a type — the file provider's, say — rather than
     * whichever provider's happens to be listed first. Rename and remove go through the provider
     * the asset lives in; asked of the built-in provider's container they answer "cannot".
     */
    @Nullable
    public static ResourceProviderContainer<?> providerContainer(
            TestContext ctx, Resource<?> resource, @Nullable IResourceProvider<?> provider) {
        for (var view : editor(ctx).rootWindow.getAllViews()) {
            if (!(view instanceof ResourceView resourceView)) {
                continue;
            }
            for (var entry : resourceView.tabView.getTabContents().entrySet()) {
                if (entry.getValue() instanceof ResourceContainer<?> container
                        && container.resourceInstance.resource == resource) {
                    for (var child : container.providerContainer.getChildren()) {
                        if (child instanceof ResourceProviderContainer<?> panel && panel.resourceProvider == provider) {
                            return panel;
                        }
                    }
                }
            }
        }
        return null;
    }

    /** Every descendant of {@code root} whose id starts with {@code prefix}, in tree order. */
    public static List<UIElement> descendantsWithIdPrefix(UIElement root, String prefix) {
        List<UIElement> found = new ArrayList<>();
        collectByIdPrefix(root, prefix, found);
        return found;
    }

    private static void collectByIdPrefix(UIElement element, String prefix, List<UIElement> out) {
        if (element.getId() != null && element.getId().startsWith(prefix)) {
            out.add(element);
        }
        for (var child : element.getChildren()) {
            collectByIdPrefix(child, prefix, out);
        }
    }

    /** Every descendant of {@code root} (and {@code root} itself) that is a {@code type}, in tree order. */
    public static <T> List<T> descendantsOfType(UIElement root, Class<T> type) {
        List<T> found = new ArrayList<>();
        collectOfType(root, type, found);
        return found;
    }

    private static <T> void collectOfType(UIElement element, Class<T> type, List<T> out) {
        if (type.isInstance(element)) {
            out.add(type.cast(element));
        }
        for (var child : element.getChildren()) {
            collectOfType(child, type, out);
        }
    }

    /** Where the × on a view's tab is, for {@link #clickPoint}. */
    public static float[] closeOnTab(TestContext ctx, View view) {
        for (Tab tab : descendantsOfType(editor(ctx), Tab.class)) {
            List<Button> buttons = descendantsOfType(tab, Button.class);
            if (tab.getContent() == view && !buttons.isEmpty()) {
                Button close = buttons.getFirst();
                return new float[] {
                    close.getPositionX() + close.getSizeWidth() / 2f, close.getPositionY() + close.getSizeHeight() / 2f
                };
            }
        }
        ctx.require("the view's tab has a ×", false);
        throw new IllegalStateException();
    }

    /**
     * The provider on the library's own folder — where a fixture writes. By name, not "the first file
     * provider": an example that keeps its assets in a folder of its own registers a provider there,
     * and every fixture after it would have followed ({@code ResourceFolders}).
     */
    @Nullable
    public static <T> IResourceProvider<T> fileProvider(Resource<T> resource) {
        return ResourceFolders.library(resource);
    }

    /**
     * Writes an asset into the library and opens it through the container's real edit flow
     * ({@code editResource} → {@code onEdit} → {@code placeView}), so what a scenario exercises is
     * the production path rather than a call straight into the view.
     */
    public static <T> IResourcePath addAndOpen(TestContext ctx, Resource<T> resource, String name, T value) {
        IResourceProvider<T> provider = fileProvider(resource);
        if (provider == null) {
            throw new IllegalStateException("no writable provider for " + resource.getName());
        }
        IResourcePath path = provider.createSubPath(name);
        provider.addResource(path, value);
        // a fresh asset, whatever stood at this path before: a scenario re-creates its fixture at
        // the same path every run, and a preview choice an aborted run left in the editor sidecar
        // must not become the new asset's — that would make one run's failure the next run's input
        EditorMeta.forget(path);
        var container = resource.createResourceProviderContainer(provider);
        container.setEditor(editor(ctx));
        container.editResource(path);
        return path;
    }

    /**
     * Opens an asset that is already in the library, by its reference, through the same edit flow
     * as {@link #addAndOpen} — for a scenario whose fixture wrote the asset some other way.
     *
     * @throws IllegalStateException when nothing in the library answers to the reference
     */
    public static <T> IResourcePath openByRef(TestContext ctx, Resource<T> resource, String ref) {
        IResourcePath path = IResourcePath.parse(ref);
        if (path == null || resource.getResourceInstance().getResource(path) == null) {
            // a bare name, the way AssetLookup.findByRef also accepts one
            path = null;
            for (var entry : resource.getResourceInstance().listAllResourceEntries()) {
                if (ref.equals(entry.getResourceName())) {
                    path = entry.path();
                    break;
                }
            }
        }
        if (path == null) {
            throw new IllegalStateException("no " + resource.getName() + " asset at '" + ref + "'");
        }
        IResourceProvider<T> provider = fileProvider(resource);
        if (provider == null) {
            throw new IllegalStateException("no writable provider for " + resource.getName());
        }
        var container = resource.createResourceProviderContainer(provider);
        container.setEditor(editor(ctx));
        container.editResource(path);
        return path;
    }

    // ---- live editor objects ----

    public static ESEditor editor(TestContext ctx) {
        ESEditor editor = ESEditor.current();
        if (editor == null) {
            throw new IllegalStateException("no ESEditor is open");
        }
        return editor;
    }

    /** The prefab open in the editor on screen: its Hierarchy, Scene and selection. */
    public static PrefabSession prefab(TestContext ctx) {
        PrefabSession session = editor(ctx).prefabSession();
        if (session == null) {
            throw new IllegalStateException("the open document is not a prefab");
        }
        return session;
    }

    @Nullable
    public static ABPEditorView blueprintView(TestContext ctx) {
        for (var view : editor(ctx).rootWindow.getAllViews()) {
            if (view instanceof ABPEditorView abp) {
                return abp;
            }
        }
        return null;
    }

    /** The montage under test is the FRONT tab; several can be open at once. */
    @Nullable
    public static MontageEditorView montageView(TestContext ctx) {
        MontageEditorView fallback = null;
        for (var view : editor(ctx).rootWindow.getAllViews()) {
            if (view instanceof MontageEditorView montage) {
                var host = montage.getViewContainer();
                if (host != null && host.isViewSelected(montage)) {
                    return montage;
                }
                fallback = montage;
            }
        }
        return fallback;
    }

    @Nullable
    public static AnimationBlueprintComponent previewDriver(TestContext ctx) {
        ABPEditorView view = blueprintView(ctx);
        return view == null ? null : view.previewDriver();
    }

    /**
     * Selector for a blueprint outliner row, by what it is.
     *
     * <p>By kind, never by index: adding one row to the outliner used to shift every scenario
     * below it, and the failure surfaced as "the drag created no node" — three steps away from
     * the actual cause.
     *
     * @param kind {@code basic_settings}, {@code preview_values}, {@code main_graph},
     *             {@code event_graph}, {@code variables}, {@code variable_<name>},
     *             {@code layers}, or {@code layer_<name>}
     */
    public static String row(String kind) {
        return ROW + kind;
    }

    /**
     * Collapses (does not close) the Scene pane so the editor under test gets most of the window.
     *
     * <p>Pushes the splitter that separates the two, exactly as dragging it by hand would. Worth
     * doing before any screenshot: the Scene takes half the window, and a capture of a checkerboard
     * is not a capture of the thing under test.
     */
    public static void collapseScene(ScenarioBuilder s, Function<TestContext, View> keep) {
        collapseView(s, "the Scene pane", ctx -> prefab(ctx).sceneView, keep);
    }

    /**
     * Collapses one pane so another gets the space they share.
     *
     * <p>⚠️ <b>Reach for this whenever a scenario presses something far down a panel.</b> A pane sized
     * for one window is scrolled off in a smaller one, and the runner reports that as
     * "the element is occluded, clipped, or has hit testing disabled" — which reads like the widget
     * is broken rather than like the window is small. The Inspector is the one that bites: its
     * content grows with the object, and it shares a column with the Hierarchy.
     */
    public static void collapseView(
            ScenarioBuilder s, String label, Function<TestContext, View> collapse, Function<TestContext, View> keep) {
        s.settleMs(400).step("collapse " + label, ctx -> {
            View keepView = keep.apply(ctx);
            View collapseView = collapse.apply(ctx);
            ctx.require("there is a view to keep", keepView != null);
            ctx.require("there is a view to collapse", collapseView != null);
            ctx.check("collapsed " + label, separateAndCollapse(editor(ctx).rootWindow, collapseView, keepView));
        });
    }

    /**
     * Finds the split that puts {@code collapse} and {@code keep} on opposite sides and pushes the
     * splitter over to {@code collapse}'s side. {@code percentage} sizes the FIRST half, hence the
     * two cases; while both views are on the same side there is nothing to separate yet, so it
     * descends.
     */
    private static boolean separateAndCollapse(SplittableWindow window, View collapse, View keep) {
        // Already there: the two are docked in the SAME container, so the Scene is a tab behind the
        // subject rather than half the window, and the subject already has all of it. Nothing to
        // push.
        //
        // ⚠️ This is what the default layout looks like — ESEditor puts the Scene in
        // centerWindow.getLeftTop() and a document editor is placed into the same container. Before
        // this branch existed, eight scenarios only passed because a layout file left behind by an
        // earlier run happened to have the panes split apart. That file is per project type
        // (EditorLayoutStore keys on ProjectType.name), is not in the repository, and is written
        // when the editor closes — so a fresh clone, a CI machine, or a rename of the project type
        // would all have failed here, on a layout assumption nothing had ever stated.
        if (collapse.getViewContainer() != null && collapse.getViewContainer() == keep.getViewContainer()) {
            return true;
        }
        var first = window.getFirst();
        var second = window.getSecond();
        if (first == null || second == null || window.getSplitView() == null) {
            return false;
        }
        boolean collapseInFirst = first.getAllViews().contains(collapse);
        boolean keepInFirst = first.getAllViews().contains(keep);
        boolean collapseInSecond = second.getAllViews().contains(collapse);
        boolean keepInSecond = second.getAllViews().contains(keep);
        if (collapseInFirst && keepInSecond) {
            window.splitStyle(style -> style.minPercentage(0).maxPercentage(100).percentage(2f));
            return true;
        }
        if (collapseInSecond && keepInFirst) {
            window.splitStyle(style -> style.minPercentage(0).maxPercentage(100).percentage(98f));
            return true;
        }
        if (collapseInFirst && keepInFirst) {
            return separateAndCollapse(first, collapse, keep);
        }
        if (collapseInSecond && keepInSecond) {
            return separateAndCollapse(second, collapse, keep);
        }
        return false;
    }

    // ---- what the renderer actually sees ----

    @Nullable
    public static MeshRendererBase findRenderer(ESObject object) {
        MeshRendererBase own = object.getComponent(MeshRendererBase.class);
        if (own != null) {
            return own;
        }
        for (ESObject child : object.childObjects()) {
            MeshRendererBase found = findRenderer(child);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /**
     * Objects this prefab saves as objects of its own. What a nested prefab placed is not among them:
     * the prefab saves that as a record (doc 42 §3), although what the occurrence added is its own.
     */
    public static int countAuthored(ESObject object) {
        var link = object.prefabLink();
        if (link != null) {
            int added = 0;
            for (ESObject child : object.childObjects()) {
                added += countAuthored(child);
            }
            return added;
        }
        int total = 1;
        for (ESObject child : object.childObjects()) {
            total += countAuthored(child);
        }
        return total;
    }

    public static int countComponents(ESObject object) {
        int total = object.components().size();
        for (ESObject child : object.childObjects()) {
            total += countComponents(child);
        }
        return total;
    }

    // ---- the debugger window ----

    /**
     * Opens a component's tab in the (first) debugger window as an author does: unfolds the Hierarchy down to
     * its row and double-clicks it — a real double-click, pressed and released twice into the window.
     */
    public static void openInDebugger(ScenarioBuilder s, String what, Function<TestContext, ESComponent> component) {
        s.step("unfold the Hierarchy down to " + what, ctx -> {
            DebugHierarchyNode row = DebugHierarchyNode.of(component.apply(ctx));
            ctx.require(what + " has a row", row != null);
            DebuggerWindow window = DebuggerWindow.openDebuggers().getFirst();
            window.refreshForTests();
            window.hierarchyForTests().expandNodeAlongPath(row);
        });
        s.timeoutMs(3_000).waitUntil(what + "'s row is drawn", ctx -> {
            DebuggerWindow window = DebuggerWindow.openDebuggers().getFirst();
            window.refreshForTests();
            UIElement drawn = window.rowForTests(DebugHierarchyNode.of(component.apply(ctx)));
            return drawn != null && drawn.isDisplayed() && drawn.getSizeHeight() > 0;
        });
        s.step("double-click " + what, ctx -> {
            DebuggerWindow window = DebuggerWindow.openDebuggers().getFirst();
            UIElement drawn = window.rowForTests(DebugHierarchyNode.of(component.apply(ctx)));
            ctx.input(window).moveTo(drawn).mouseDown(0).mouseUp(0).mouseDown(0).mouseUp(0);
        });
        s.timeoutMs(3_000).waitUntil(what + "'s tab opened, in front", ctx -> {
            DebuggerWindow window = DebuggerWindow.openDebuggers().getFirst();
            window.refreshForTests();
            ComponentAddress address = ComponentAddress.of(component.apply(ctx));
            return window.isOpenForTests(address) && window.isShowingForTests(address);
        });
    }

    // ---- the world ----

    /**
     * Runs an {@code /es} command as the <b>player</b>, at permission level 4.
     *
     * <p>Not as the server console, which {@code ScenarioBuilder#runCommand} uses: {@code es spawn}
     * and {@code es bench} place their subjects relative to the caller's position and rotation, and
     * the console stands at world spawn facing north. The subject has to appear in front of the
     * camera or the screenshots show an empty field.
     */
    public static ScenarioBuilder esCommand(ScenarioBuilder s, String command) {
        return s.server("/es " + command, sc -> sc.server()
                .getCommands()
                .performPrefixedCommand(
                        sc.player().createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                        "es " + command));
    }

    /**
     * ⚠️⚠️ <b>Empties the world of subjects and waits for <i>this client</i> to agree, before a
     * scenario spawns the one it is about to assert on.</b>
     *
     * <p>{@link #studioEntity} answers "the first {@code StudioEntity} in the render list", which is
     * only "the subject" in a world that has exactly one. A scenario that spawns its subject into a
     * world still holding somebody else's asserts about <b>theirs</b> — and the shape of that failure
     * is the worst kind this suite produces: every "did it arrive" step passes, because an entity did
     * arrive, and then a wait for it to do something times out because the entity being watched was
     * never asked to do anything.
     *
     * <p>It has happened, and it was diagnosed as flakiness twice before it was diagnosed as this.
     * {@code es_bench} spawns two thousand subjects and clears them in a teardown that returns the
     * moment the <i>server</i> has removed them; the removals reach the client over the following
     * ticks, and the next scenario starts inside that window. So it only ever went red in a full run,
     * and only for the scenario that happened to follow the bench — which reads exactly like a busy
     * machine and is nothing of the kind.
     *
     * <p>The wait is what makes this different from an {@code /es clear} on its own, and it is the
     * whole of the fix: the command is a request to the server, and the assertion below is about the
     * client.
     */
    public static ScenarioBuilder clearSubjects(ScenarioBuilder s) {
        esCommand(s, "clear");
        return s.timeoutMs(20_000)
                .waitUntil("the client's world holds no subject from anything that ran before", ctx -> {
                    StudioEntity left = studioEntity(ctx);
                    if (left != null) {
                        ctx.log("still there: " + left + " (prefab " + left.prefabRef() + ")");
                    }
                    return left == null;
                });
    }

    /**
     * Puts the camera back on the player, in first person, when the scenario ends — however it ends.
     *
     * <p>⚠️⚠️⚠️ <b>The camera is process-wide state and neither of these is a small change to it.</b>
     * Every scenario that wants to see the player's own body sets {@code THIRD_PERSON_BACK}, and the
     * camera then sits several blocks BEHIND where the player is standing — a different position in
     * the world, not just a different framing. A scenario that inherits it is aimed from somewhere it
     * never asked to be: measured, {@code es_swim} lost three checks to this, because its camera was
     * pulled out of the tub it is supposed to be submerged in, and "the frame was drawn with water
     * fog" is false the moment the camera leaves the water.
     *
     * <p>⚠️⚠️⚠️ {@link ESCameraDriver#viewThrough} is the worse of the two, because what it leaves
     * behind is not a setting but <b>somebody else's eyes</b> — and the entity it was pointed at is
     * usually a subject the next scenario's {@code /es clear} then deletes. Measured: {@code es_camera}
     * timed out one step after cutting to a subject, so the step that cuts back never ran, and two
     * scenarios later {@code es_launch} photographed a screen of solid grass and spent twenty seconds
     * waiting for a pig it could not see to land.
     *
     * <p>⚠️ A teardown rather than a last step, and that is the whole point of putting it here. The
     * scenarios that do both of these already undo them at the end — but the end is exactly where an
     * aborted scenario never reaches, and an abort is when the next one most needs the world to be as
     * it found it.
     */
    public static ScenarioBuilder restoreCameraOnTeardown(ScenarioBuilder s) {
        return s.teardown("put the camera back on the player, in first person", ctx -> {
            ESCameraDriver.restoreView();
            ctx.mc().options.setCameraType(CameraType.FIRST_PERSON);
        });
    }

    /**
     * Discards every subject loaded in the server's level, for a teardown. ⚠️ Register it before
     * {@link #restorePlayerOnTeardown}: teardowns run in the order they were added, and once the player is home a subject
     * left where the scenario was may already be in an unloaded chunk — out of reach of this and of the next scenario's
     * {@code /es clear}, it comes back as a later scenario's subject when one goes there (an {@code es_sword} waiting on
     * a barrel's blueprint).
     */
    public static void discardAllSubjects(ServerContext sc) {
        List<Entity> subjects = new ArrayList<>();
        for (Entity entity : sc.level().getAllEntities()) {
            if (entity instanceof StudioEntity) {
                subjects.add(entity);
            }
        }
        subjects.forEach(Entity::discard);
    }

    private static final String PLAYER_HOME = "es.uitest.player_home";

    private record PlayerHome(Vec3 at, GameType gameMode, boolean flying) {}

    /**
     * Records where the player is standing now, and puts them back there when the scenario ends —
     * however it ends.
     *
     * <p>⚠️⚠️⚠️ <b>Where the player is standing is shared state, and most scenarios read it without
     * knowing they do.</b> "Stand the player up", "put a subject five blocks in front of them",
     * "spawn one" — all of those are relative to wherever the player happens to be, so a scenario
     * that lifts them thirty blocks to look down at something hands the next one a world in which
     * the floor is not where the floor is.
     *
     * <p>⭐⭐⭐ It cost days. A scenario lifted the camera thirty blocks and had no
     * teardown at all; {@code es_launch} then stood the player up <i>where they already were</i>,
     * put its pig in mid-air beside them, recorded <i>that</i> as "where the ground is", and spent
     * thirty seconds waiting for a mount to hand back a body that was still falling. Four more
     * scenarios behind it in the same shard never saw what they spawned. Every symptom of it — five
     * scenarios red, a different five each run, nothing but timeouts — reads exactly like four
     * clients fighting over one GPU, and it is not: it reproduced at {@code -PldTestJobs=1} with
     * nothing else running.
     *
     * <p>⚠️⚠️ The game mode and flying with it. Where the scenario found them is often in the air, where the one
     * before left a creative player flying; put back there in the survival this one switched to, they fell and
     * died, and the death screen closed the next scenario's editor under it (es_turnstile_view into
     * es_viewport_navigation, 12-15).
     *
     * <p>⚠️ Call it from {@code define}, before the scenario moves anybody. The recording is a server
     * step, so it is ordered against the other server steps rather than racing them.
     */
    public static ScenarioBuilder restorePlayerOnTeardown(ScenarioBuilder s) {
        s.server("remember where the player was standing", sc -> {
            ServerPlayer player = sc.player();
            sc.put(
                    PLAYER_HOME,
                    new PlayerHome(
                            player.position(), player.gameMode.getGameModeForPlayer(), player.getAbilities().flying));
        });
        return s.teardownServer("put the player back where this scenario found them", sc -> {
            PlayerHome home = sc.get(PLAYER_HOME);
            if (home == null) {
                return;
            }
            ServerPlayer player = sc.player();
            player.setGameMode(home.gameMode());
            if (player.getAbilities().mayfly) {
                player.getAbilities().flying = home.flying();
                player.onUpdateAbilities();
            }
            player.connection.teleport(home.at().x, home.at().y, home.at().z, player.getYRot(), player.getXRot());
            player.setDeltaMovement(0, 0, 0);
            player.resetFallDistance();
            // ⚠️ `state().remove`, never `put(key, null)` — the scratch map is a ConcurrentHashMap
            // and throws on a null value, which would make this teardown the thing that failed to
            // tear down. That exact mistake cost a run here.
            sc.state().remove(PLAYER_HOME);
        });
    }

    /**
     * Waits until where the player stands, and {@code ahead} blocks along where they look, tick entities.
     *
     * <p>⚠️⚠️ Between a long teleport and a spawn. An entity added to a chunk that does not tick entities yet sits in
     * a hidden section, which {@code @e} and every other lookup skip: the spawn's own {@code execute as @e} turned
     * nothing, and the scenario waited out its timeout for a prop facing the wrong way (es_rigid_lid_crate,
     * es_render_bounds).
     */
    public static ScenarioBuilder untilEntitiesTick(ScenarioBuilder s, int ahead) {
        return s.timeoutMs(10_000).waitUntilServer("the ground here and ahead ticking entities", sc -> {
            var player = sc.player();
            Vec3 there = player.position()
                    .add(Vec3.directionFromRotation(0, player.getYRot()).scale(ahead));
            return sc.level().isPositionEntityTicking(player.blockPosition())
                    && sc.level().isPositionEntityTicking(BlockPos.containing(there));
        });
    }

    /**
     * Waits until the game finds {@code files}, which the scenario has written into the library.
     *
     * <p>⚠️ The game asks a pack only for the namespaces it had as the resources were loaded. In a run folder nothing was
     * played in yet {@code ldlib2/assets/es} is made by the scenario itself, and nothing in it is found before a reload.
     */
    public static ScenarioBuilder untilFound(ScenarioBuilder s, ResourceLocation... files) {
        List<CompletableFuture<Void>> reloads = new ArrayList<>();
        return s.timeoutMs(120_000).step("the game finds the files", ctx -> {
            Minecraft mc = ctx.mc();
            boolean areFound = Arrays.stream(files)
                    .allMatch(file -> mc.getResourceManager().getResource(file).isPresent());
            if (reloads.isEmpty() && !areFound) {
                ctx.log("not found, so all resources are loaded again");
                reloads.add(mc.reloadResourcePacks());
            }
            if (!reloads.isEmpty() && (!reloads.getFirst().isDone() || mc.getOverlay() != null)) {
                ctx.repeat("the resources to be loaded");
                return;
            }
            ctx.require("found: " + Arrays.toString(files), areFound);
        });
    }

    private static final String VIEW_YAW = "es.uitest.view_yaw";

    /**
     * Turns the player's body to where the player looks, on the server and on this client — before
     * a prefab is mounted, because {@code MovementComponent.setTarget} seeds the mover's facing from
     * the body.
     *
     * <p>⚠️⚠️ A teleport turns the view and leaves vanilla's {@code yBodyRot} up to 50° behind it, by
     * however far the scenarios before this one left it turned. A character that faces the camera
     * only while it is pushed ({@code orientRotationToMovement} off) then stands at that angle until
     * it moves: measured, {@code es_parry} swung 50° wide of the guard placed in front of the view,
     * after the scenarios before it in its shard and never alone.
     */
    public static ScenarioBuilder faceBodyAlongTheView(ScenarioBuilder s) {
        s.server("turn the body to where the player looks", sc -> {
            var player = sc.player();
            sc.put(VIEW_YAW, player.getYRot());
            player.setYBodyRot(player.getYRot());
            player.setYHeadRot(player.getYRot());
        });
        return s.timeoutMs(10_000).waitUntil("and on this client, once the view has arrived", ctx -> {
            Float yaw = ctx.get(VIEW_YAW);
            var player = ctx.mc().player;
            if (yaw == null || player == null || Math.abs(Mth.wrapDegrees(player.getYRot() - yaw)) > 0.5f) {
                return false;
            }
            player.setYBodyRot(yaw);
            player.yBodyRotO = yaw;
            player.setYHeadRot(yaw);
            player.yHeadRotO = yaw;
            return true;
        });
    }

    /**
     * The client's subject.
     *
     * <p>⚠️⚠️⚠️ A subject that <b>carries something</b>, preferred over one that does not. This used
     * to be plainly the first one, and that is how a whole scenario came to measure a corpse: a
     * subject left behind by something that ran earlier, its mount stripped, out of tracking range
     * while the world was being checked for leftovers and back in range by the time the readings
     * started. It has no runtime and never will, so every wait after it expired on a body that was
     * never the subject — for 2998 ticks, saying only "the graph did not resolve".
     *
     * <p>⚠️ The fallback is still the first one: a scenario that spawns a subject and reads it
     * before the mount has arrived is asking a fair question, and answering null there would trade
     * this fault for a flakier one.
     */
    /**
     * <b>Every skeletal control in this graph fades itself out while a full-body montage owns the
     * body</b> — the sword example's {@code DISABLE_FOOT_IK} curve, scaled by −1 and biased by 1.
     *
     * <p>⚠️⚠️⚠️ <b>Every control the graph has, not a list of the ones the author wired.</b> The
     * first version of this collected Foot Placement and Stride Warping by type and asserted there
     * were exactly two — and stayed green while Leg IK, the node that actually turns the thigh and
     * the shin onto the marker, ran at full alpha through every attack. Naming the types is naming
     * what the author thought of; the claim is about the graph.
     *
     * <p>⚠️⚠️ Shared between the scenarios rather than living in the one that first needed it, for
     * the same reason: a guard that only runs on the prefab it was written beside cannot see a
     * control added to a second one. Orientation Warping was added to the strafing variant, which
     * this check had never been pointed at.
     *
     * @param atLeast how many controls the graph must have, so that a graph which failed to build
     *                its controls cannot pass by having none to object to
     */
    public static boolean everyControlHandsTheLegsOver(
            TestContext ctx, @Nullable AnimGraphInstance instance, int atLeast) {
        if (instance == null) {
            ctx.log("no graph to read the controls of");
            return false;
        }
        var controls = instance.nodesOf(SkeletalControlNode.class);
        if (controls.size() < atLeast) {
            ctx.log("expected at least " + atLeast + " skeletal controls, found " + controls.size());
            return false;
        }
        boolean all = true;
        for (var node : controls) {
            var alpha = node.alpha();
            boolean inverted = alpha.alphaInputType == AlphaInputType.Curve
                    && alpha.alphaCurveName.equals(SwordCharacterExample.DISABLE_FOOT_IK)
                    && alpha.alphaScaleBiasClamp.scale == -1f
                    && alpha.alphaScaleBiasClamp.bias == 1f;
            ctx.log((inverted ? "hands over: " : "STILL ON: ") + node.getClass().getSimpleName()
                    + " alpha " + alpha.alphaInputType + " curve '" + alpha.alphaCurveName
                    + "' scale " + alpha.alphaScaleBiasClamp.scale + " bias " + alpha.alphaScaleBiasClamp.bias);
            all &= inverted;
        }
        return all;
    }

    @Nullable
    public static StudioEntity studioEntity(TestContext ctx) {
        var all = studioEntities(ctx);
        for (var studio : all) {
            var mounts = studio.getExistingDataOrNull(ESAttachments.MOUNTS.get());
            if (mounts != null && !mounts.isEmpty()) {
                return studio;
            }
        }
        return all.isEmpty() ? null : all.getFirst();
    }

    /**
     * The mounted subject nearest the player: the one a scenario spawned a few blocks ahead, not one an earlier run left
     * where this scenario plays, which comes back with its chunk.
     */
    public static StudioEntity nearestStudioEntity(TestContext ctx) {
        StudioEntity nearest = null;
        double best = Double.POSITIVE_INFINITY;
        for (var studio : studioEntities(ctx)) {
            var mounts = studio.getExistingDataOrNull(ESAttachments.MOUNTS.get());
            double distance = studio.distanceToSqr(ctx.mc().player);
            if (mounts != null && !mounts.isEmpty() && distance < best) {
                nearest = studio;
                best = distance;
            }
        }
        return nearest;
    }

    /** Every {@code StudioEntity} the client is rendering — for a scenario that spawned a crowd. */
    public static List<StudioEntity> studioEntities(TestContext ctx) {
        var level = ctx.level();
        if (level == null) {
            return List.of();
        }
        List<StudioEntity> found = new ArrayList<>();
        for (var entity : level.entitiesForRendering()) {
            if (entity instanceof StudioEntity studio) {
                found.add(studio);
            }
        }
        return found;
    }

    /** The in-world subject's own tree — the {@link ESMount#BODY} prefab attached to it. */
    @Nullable
    public static PrefabInstance studioHandle(TestContext ctx) {
        StudioEntity entity = studioEntity(ctx);
        return entity == null
                ? null
                : ESEntityRuntime.instance(entity, com.lowdragmc.entitystudio.runtime.entity.ESMount.BODY);
    }

    /** The blueprint component driving the in-world subject's tree, if it has one. */
    @Nullable
    public static AnimationBlueprintComponent studioBlueprint(TestContext ctx) {
        return blueprintOf(studioEntity(ctx));
    }

    /**
     * The blueprint animating any entity's {@link ESMount#BODY} tree.
     *
     * <p>Keyed on {@code Entity} rather than on this mod's own type: what is being animated is
     * routinely something we did not write, and a helper that only worked for {@code StudioEntity}
     * is how a scenario ends up asserting about the test entity instead of about the framework.
     */
    @Nullable
    public static AnimationBlueprintComponent blueprintOf(@Nullable Entity entity) {
        if (entity == null) {
            return null;
        }
        var instance = ESEntityRuntime.instance(entity, com.lowdragmc.entitystudio.runtime.entity.ESMount.BODY);
        return instance == null ? null : instance.root().getComponentInChildren(AnimationBlueprintComponent.class);
    }

    /**
     * ⭐ Whether a blueprint's Event Graph really runs on the animation workers — admitted once it has run and sealed.
     * One node in it that may not leave the game thread keeps the whole graph off them, which shows as nothing but a
     * slower crowd; an example is what authors copy, so each one's graph is held to it. Logs the node that did.
     */
    public static boolean eventGraphOnWorkers(TestContext ctx, @Nullable AnimationBlueprintComponent blueprint) {
        var instance = blueprint == null ? null : blueprint.instance();
        // ⚠️ an instance with no Event Graph is "ready" too — there is nothing to hold back — so it is asked first
        if (instance == null || instance.eventGraph() == null) {
            ctx.log("no Event Graph to ask");
            return false;
        }
        if (!blueprint.isParallelEventGraph()) {
            ctx.log("the blueprint keeps its Event Graph on the render thread (Parallel Event Graph off)");
            return false;
        }
        if (instance.eventGraph() instanceof EventGraphExecution run
                && run.graph() != null
                && run.graph().unsafeNodeName() != null) {
            ctx.log("kept on the render thread by " + run.graph().unsafeNodeName());
        }
        return instance.eventGraphsReadyForWorker();
    }

    // ---- gestures ----

    /** Where a point of the prefab editor's scene is on screen, from its viewport's camera. */
    public static float[] prefabViewPoint(TestContext ctx, Vector3f world) {
        var scene = prefab(ctx).sceneView.sceneEditor.scene;
        var camera = scene.getRenderer();
        ctx.require("the viewport has a renderer", camera != null);
        Vector3f eye = camera.getEyePos();
        Vector3f forward = new Vector3f(camera.getLookAt()).sub(eye).normalize();
        Vector3f right = new Vector3f(forward).cross(camera.getWorldUp()).normalize();
        Vector3f up = new Vector3f(right).cross(forward).normalize();
        Vector3f offset = new Vector3f(world).sub(eye);
        float width = scene.getContentWidth(), height = scene.getPaddingHeight();
        float depth = offset.dot(forward);
        ctx.require("the point is in front of the camera", depth > 1e-4f);
        float tan = (float) Math.tan(Math.toRadians(camera.getFov() * 0.5));
        float x = offset.dot(right) / (depth * tan * (width / height));
        float y = offset.dot(up) / (depth * tan);
        ctx.require("the point is inside the viewport", Math.abs(x) <= 1 && Math.abs(y) <= 1);
        return new float[] {
            scene.getContentX() + (x * 0.5f + 0.5f) * width, scene.getContentY() + (0.5f - y * 0.5f) * height
        };
    }

    /** Resolves a selector to its centre, for {@link #drag}. */
    public static Function<TestContext, float[]> at(String selector) {
        return ctx -> {
            var bounds = ctx.el(selector).bounds();
            return new float[] {bounds.centerX(), bounds.centerY()};
        };
    }

    /**
     * Hover then click a point resolved at step time — for targets no selector can name, such as a
     * transition marker or a zone inside a canvas.
     *
     * <p>Two steps rather than three: the synthetic driver refreshes the cached hover before it
     * dispatches, so the press already resolves against the right element. The separate hover step
     * survives because the element under test often reacts to the hover itself.
     */
    public static void clickPoint(ScenarioBuilder s, String label, Function<TestContext, float[]> point) {
        float[] at = new float[2];
        s.step(label + " :hover", ctx -> {
            System.arraycopy(point.apply(ctx), 0, at, 0, 2);
            ctx.input().moveTo(at[0], at[1]);
        });
        s.step(label + " :click", ctx -> {
            ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
            ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
        });
    }

    /** The key the editor's keymap has for it, not its default: the run's own settings may have bound another. */
    public static void pressBound(ScenarioBuilder s, ResourceLocation action) {
        KeyChord[] chord = new KeyChord[1];
        s.step("the key bound to " + action.getPath() + ", its modifiers held", ctx -> {
            chord[0] = editor(ctx).getKeymap().bindingsOf(action).primary();
            Keys.modifierKeysOf(chord[0].modifiers()).forEach(key -> ctx.input().keyDown(key, 0));
        });
        s.step("pressed", ctx -> ctx.input().keyDown(chord[0].keyCode(), chord[0].modifiers()));
        s.step("let go", ctx -> {
            ctx.input().keyUp(chord[0].keyCode(), chord[0].modifiers());
            List<Integer> held = Keys.modifierKeysOf(chord[0].modifiers());
            for (int i = held.size() - 1; i >= 0; i--) {
                ctx.input().keyUp(held.get(i), 0);
            }
        });
    }

    /** {@link #clickPoint} with the right button — a lane's context menu. */
    public static void rightClickPoint(ScenarioBuilder s, String label, Function<TestContext, float[]> point) {
        float[] at = new float[2];
        s.step(label + " :hover", ctx -> {
            System.arraycopy(point.apply(ctx), 0, at, 0, 2);
            ctx.input().moveTo(at[0], at[1]);
        });
        s.step(label + " :right click", ctx -> {
            ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_RIGHT);
            ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_RIGHT);
        });
    }

    /** Parks the cursor on a computed point without clicking. */
    public static void hoverPoint(ScenarioBuilder s, String label, Function<TestContext, float[]> point) {
        s.step(label, ctx -> {
            float[] at = point.apply(ctx);
            ctx.input().moveTo(at[0], at[1]);
        });
    }

    /**
     * Press-drag-release between two points resolved at step time.
     *
     * <p>{@code ScenarioBuilder#drag} covers element-to-element; this covers the cases where at
     * least one end is a computed point — a position on a blend space plot, a transition marker —
     * which no selector can name. The step breakdown is the same one the builder uses, and for the
     * same reason: a drag only begins when the source sees {@code MOUSE_LEAVE} with the button
     * held, so the press, the nudge inside the source and the move away each need their own frame.
     */
    public static void drag(
            ScenarioBuilder s, String label, Function<TestContext, float[]> from, Function<TestContext, float[]> to) {
        float[] start = new float[2];
        float[] end = new float[2];
        s.step(label + " :aim", ctx -> {
            System.arraycopy(from.apply(ctx), 0, start, 0, 2);
            System.arraycopy(to.apply(ctx), 0, end, 0, 2);
            ctx.input().moveTo(start[0], start[1]);
        });
        s.step(label + " :press", ctx -> ctx.input().mouseDown(start[0], start[1], Keys.MOUSE_LEFT));
        // still inside the source: this is what makes it the remembered hover, so the leave event
        // fires against it on the next move
        s.step(label + " :nudge", ctx -> ctx.input().dragTo(start[0] + 1, start[1] + 1, Keys.MOUSE_LEFT));
        for (float t : new float[] {0.35f, 0.75f, 1f}) {
            s.step(label + " :move " + t, ctx -> ctx.input()
                    .dragTo(Mth.lerp(t, start[0], end[0]), Mth.lerp(t, start[1], end[1]), Keys.MOUSE_LEFT));
        }
        // a jitter at the destination so the target sees a drag update while hovered, not only the
        // enter that arrived with it
        s.step(label + " :settle", ctx -> ctx.input().dragTo(end[0] + 1, end[1], Keys.MOUSE_LEFT));
        s.step(label + " :drop", ctx -> ctx.input().mouseUp(end[0], end[1], Keys.MOUSE_LEFT));
    }

    /**
     * The same for a plain file, carrying what the asset browser's own drag carries for one
     * ({@code AssetBrowser.DraggedAssets}) — a prefab dragged out of the browser onto the Hierarchy.
     */
    public static void armFileDrag(TestContext ctx, File file, String label) {
        armFilesDrag(ctx, List.of(file), label);
    }

    /** Several files at once, as a selection of tiles dragged together. */
    public static void armFilesDrag(TestContext ctx, List<File> files, String label) {
        armDrag(ctx, new AssetBrowser.DraggedAssets(files), label);
        ctx.log(label + " drag source armed with " + files);
    }

    /**
     * The same for any object, as a Resources panel tile's drag carries its resource itself
     * ({@code ResourceProviderContainer}'s drag provider) — a library curve dragged onto a curve row.
     */
    public static void armObjectDrag(TestContext ctx, Object payload, String label) {
        armDrag(ctx, payload, label);
        ctx.log(label + " drag source armed with " + payload);
    }

    private static void armDrag(TestContext ctx, Object payload, String label) {
        ModularUI ui = ctx.requireUI();
        var window = ctx.mc().getWindow();
        // one at a time: a scenario that arms a second drag leaves the first source in the tree,
        // and the query the drag aims with then finds two of them and refuses
        for (UIElement stale : new ArrayList<>(ui.ui.rootElement.getChildren())) {
            if (DRAG_SOURCE.substring(1).equals(stale.getId())) {
                stale.removeSelf();
            }
        }
        UIElement source = new UIElement();
        source.setId(DRAG_SOURCE.substring(1));
        source.layout(layout -> {
                    layout.positionType(TaffyPosition.ABSOLUTE);
                    layout.left(window.getGuiScaledWidth() * 0.02f);
                    layout.top(window.getGuiScaledHeight() * 0.55f);
                    layout.width(24);
                    layout.height(24);
                })
                .style(style -> style.backgroundTexture(new ColorRectTexture(0xFF3AA0FF)));

        boolean[] pressed = {false};
        source.addEventListener(UIEvents.MOUSE_DOWN, event -> {
            pressed[0] = true;
            event.stopPropagation();
        });
        source.addEventListener(UIEvents.MOUSE_UP, event -> pressed[0] = false);
        source.addEventListener(
                UIEvents.MOUSE_LEAVE,
                event -> {
                    if (pressed[0] && source.isMouseDown(0)) {
                        source.startDrag(payload, new TextTexture(label));
                    }
                    pressed[0] = false;
                },
                true);
        ui.ui.rootElement.addChild(source);
    }

    // ---- pixels ----

    /**
     * The framebuffer pixels inside an element, as ABGR ints — for {@link #pixelsDiffering}: two
     * snapshots of the same view in the same pose, one with particles in the air and one without,
     * differ exactly where the particles were drawn.
     */
    public static int[] pixelSnapshot(UIElement element) {
        return pixelSnapshot(ElementBounds.of(element));
    }

    /** The same of any rectangle on the screen. */
    public static int[] pixelSnapshot(ElementBounds bounds) {
        try (var frame = FrameCapture.grab()) {
            var region = FrameCapture.crop(frame, bounds, 0f);
            if (region == null) {
                return new int[0];
            }
            try (region) {
                int width = region.getWidth();
                int[] pixels = new int[width * region.getHeight()];
                for (int y = 0; y < region.getHeight(); y++) {
                    for (int x = 0; x < width; x++) {
                        pixels[y * width + x] = region.getPixelRGBA(x, y);
                    }
                }
                return pixels;
            }
        }
    }

    /** How many pixels of two equal-sized snapshots differ by more than {@code tolerance} on any channel. */
    public static int pixelsDiffering(int[] a, int[] b, int tolerance) {
        int n = Math.min(a.length, b.length);
        int count = 0;
        for (int i = 0; i < n; i++) {
            int p = a[i];
            int q = b[i];
            if (Math.abs((p & 0xFF) - (q & 0xFF)) > tolerance
                    || Math.abs(((p >> 8) & 0xFF) - ((q >> 8) & 0xFF)) > tolerance
                    || Math.abs(((p >> 16) & 0xFF) - ((q >> 16) & 0xFF)) > tolerance) {
                count++;
            }
        }
        return count;
    }

    /**
     * How many framebuffer pixels inside an element are within {@code tolerance} per channel of a
     * colour — the one honest way to assert that something is <b>visible</b>.
     *
     * <p>Every other assertion this file offers asks the model: the overlay is wired, the lines are
     * queued, the colour is right. The skeleton editor's bones passed all of those while not a
     * single pixel of them reached the screen (a stale vertex-array binding, see
     * {@code MeshRenderData.unbind}), which is what happens when a test about drawing never looks
     * at what was drawn. Reads the frame back, so call it sparingly.
     */
    public static int countPixels(UIElement element, int argb, int tolerance) {
        var bounds = ElementBounds.of(element);
        try (var frame = FrameCapture.grab()) {
            var region = FrameCapture.crop(frame, bounds, 0f);
            if (region == null) {
                return 0;
            }
            try (region) {
                int wantR = (argb >> 16) & 0xFF;
                int wantG = (argb >> 8) & 0xFF;
                int wantB = argb & 0xFF;
                int count = 0;
                for (int y = 0; y < region.getHeight(); y++) {
                    for (int x = 0; x < region.getWidth(); x++) {
                        int abgr = region.getPixelRGBA(x, y); // NativeImage packs ABGR
                        int r = abgr & 0xFF;
                        int g = (abgr >> 8) & 0xFF;
                        int b = (abgr >> 16) & 0xFF;
                        if (Math.abs(r - wantR) <= tolerance
                                && Math.abs(g - wantG) <= tolerance
                                && Math.abs(b - wantB) <= tolerance) {
                            count++;
                        }
                    }
                }
                return count;
            }
        }
    }

    /**
     * The framebuffer pixels inside an element as rows of ABGR ints — {@code [y][x]}, for a check that
     * needs to know where a pixel is and not only whether it differs. Empty when the element is off
     * screen. Reads the frame back.
     */
    public static int[][] pixelRows(UIElement element) {
        var bounds = ElementBounds.of(element);
        try (var frame = FrameCapture.grab()) {
            var region = FrameCapture.crop(frame, bounds, 0f);
            if (region == null) {
                return new int[0][];
            }
            try (region) {
                int[][] rows = new int[region.getHeight()][region.getWidth()];
                for (int y = 0; y < rows.length; y++) {
                    for (int x = 0; x < rows[y].length; x++) {
                        rows[y][x] = region.getPixelRGBA(x, y);
                    }
                }
                return rows;
            }
        }
    }

    /**
     * The whole framebuffer as ABGR ints, for {@link #pixelsDiffering}.
     *
     * <p>The screen-wide twin of {@link #pixelSnapshot(UIElement)}, and needed for the same reason
     * {@link #countPixelsOnScreen} is: a scenario about the <b>world</b> has no element whose bounds
     * mean anything. Two of these taken either side of a subject appearing differ exactly where it
     * was drawn, which is the only way to assert "this is visible" when the colour it is drawn in
     * depends on which shader pack is loaded. Reads the frame back, so call it sparingly.
     */
    public static int[] screenSnapshot() {
        try (var frame = FrameCapture.grab()) {
            int width = frame.getWidth();
            int[] pixels = new int[width * frame.getHeight()];
            for (int y = 0; y < frame.getHeight(); y++) {
                for (int x = 0; x < width; x++) {
                    pixels[y * width + x] = frame.getPixelRGBA(x, y);
                }
            }
            return pixels;
        }
    }

    /**
     * The same count over the <b>whole screen</b>, for a scenario with no element to bound.
     *
     * <p>A test that is about the world — a wireframe drawn into the level rather than into a panel
     * — has no {@code UIElement} whose bounds mean anything, and cropping to the one that happens to
     * be there would be measuring the wrong rectangle. Reads the frame back, so call it sparingly.
     */
    public static int countPixelsOnScreen(int argb, int tolerance) {
        try (var frame = FrameCapture.grab()) {
            int wantR = (argb >> 16) & 0xFF;
            int wantG = (argb >> 8) & 0xFF;
            int wantB = argb & 0xFF;
            int count = 0;
            for (int y = 0; y < frame.getHeight(); y++) {
                for (int x = 0; x < frame.getWidth(); x++) {
                    int abgr = frame.getPixelRGBA(x, y); // NativeImage packs ABGR
                    int r = abgr & 0xFF;
                    int g = (abgr >> 8) & 0xFF;
                    int b = (abgr >> 16) & 0xFF;
                    if (Math.abs(r - wantR) <= tolerance
                            && Math.abs(g - wantG) <= tolerance
                            && Math.abs(b - wantB) <= tolerance) {
                        count++;
                    }
                }
            }
            return count;
        }
    }

    // ---- menus ----
    //
    // The context menus of the timeline lanes are LDLib2's, so every scenario that opens one reaches
    // it the same way; these were copied between the clip and montage scenarios and had begun to
    // drift in their log lines.

    /** Every bit of text under an element, joined — how a menu row or a track header is identified. */
    public static String textOf(UIElement element) {
        StringBuilder out = new StringBuilder();
        collectText(element, out);
        return out.toString();
    }

    /** What the editor's tab for {@code view} says, as drawn; empty when it has none. */
    public static String tabText(TestContext ctx, @Nullable View view) {
        var container = view == null ? null : view.getViewContainer();
        var tab = container == null
                ? null
                : container.tabView.getTabContents().inverse().get(view);
        if (tab == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        collectTextOutsideButtons(tab, out);
        return out.toString();
    }

    /** The tab's title: its text, not its close button's. */
    private static void collectTextOutsideButtons(UIElement element, StringBuilder out) {
        if (element instanceof Button) {
            return;
        }
        if (element instanceof TextElement text) {
            out.append(text.getText().getString());
        }
        for (UIElement child : element.getChildren()) {
            collectTextOutsideButtons(child, out);
        }
    }

    private static void collectText(UIElement element, StringBuilder out) {
        if (element instanceof TextElement text) {
            out.append(text.getText().getString());
        }
        for (UIElement child : element.getChildren()) {
            collectText(child, out);
        }
    }

    /** What the open menu's entries say — by their whole subtree's text, as {@link #clickMenuLeaf}. */
    /**
     * Whether {@code box} — a dialog's frame, a menu — holds all it shows: every button and one-line
     * text inside it, and no such text narrower than its words. Menus opened from inside are their
     * own boxes and are not looked into.
     */
    public static boolean fitsItsWords(TestContext ctx, UIElement box) {
        var outer = ElementBounds.of(box);
        var font = Minecraft.getInstance().font;
        List<String> cut = new ArrayList<>();
        ArrayDeque<UIElement> left = new ArrayDeque<>(box.getChildren());
        while (!left.isEmpty()) {
            UIElement element = left.pop();
            if (!element.isDisplayed() || element instanceof Menu<?, ?>) {
                continue;
            }
            left.addAll(element.getChildren());
            boolean oneLine =
                    element instanceof TextElement text && text.getTextStyle().textWrap() != TextWrap.WRAP;
            if (!oneLine && !(element instanceof Button)) {
                continue;
            }
            var at = ElementBounds.of(element);
            String says = textOf(element);
            if (at.x() < outer.x() - 0.5f || at.right() > outer.right() + 0.5f) {
                cut.add("'" + says + "' sticks out (" + at + " in " + outer + ")");
            }
            if (element instanceof TextElement text) {
                float needs = font.width(text.getText()) * text.getTextStyle().fontSize() / font.lineHeight;
                if (at.width() + 0.5f < needs) {
                    cut.add("'" + says + "' is " + at.width() + " wide for " + needs + " of words");
                }
            }
        }
        if (!cut.isEmpty()) {
            ctx.log("does not fit: " + cut);
        }
        return cut.isEmpty();
    }

    /**
     * Clicks the open menu's leaf whose text contains {@code text}.
     *
     * <p>⚠️ An entry's text is not on the entry: the row is a container and its label sits two
     * levels down, and LDLib2's text lookup only looks one level in — so a text query for the entry
     * finds nothing. This walks each row's subtree for its label and clicks the row, which is what
     * carries the handler.
     */
    public static void clickMenuLeaf(ScenarioBuilder s, String label, String text) {
        clickMenuLeaf(s, label, text, EsUiTest::textOf, entry -> entry.contains(text));
    }

    /**
     * {@link #clickMenuLeaf} on the entry one of whose texts is exactly {@code text}, where it is part of another's: a
     * toggle entry's tick says something of its own beside the label.
     */
    public static void clickMenuLeafExactly(ScenarioBuilder s, String label, String text) {
        clickMenuLeaf(
                s, label, text, element -> String.join("|", textsOf(element)), entry -> List.of(entry.split("\\|"))
                        .contains(text));
    }

    private static List<String> textsOf(UIElement element) {
        List<String> out = new ArrayList<>();
        ArrayDeque<UIElement> left = new ArrayDeque<>(List.of(element));
        while (!left.isEmpty()) {
            UIElement at = left.pop();
            if (at instanceof TextElement text) {
                out.add(text.getText().getString());
            }
            left.addAll(at.getChildren());
        }
        return out;
    }

    private static void clickMenuLeaf(
            ScenarioBuilder s, String label, String text, Function<UIElement, String> read, Predicate<String> says) {
        float[] at = new float[2];
        s.step(label + " :aim", ctx -> {
            List<UIElement> hit = new ArrayList<>();
            List<String> said = new ArrayList<>();
            for (var ref : ctx.query().select(".__menu_leaf-node__").list()) {
                String entry = read.apply(ref.element());
                said.add(entry);
                if (says.test(entry)) {
                    hit.add(ref.element());
                }
            }
            ctx.log("menu says " + said);
            ctx.require("exactly one entry says '" + text + "' (menu: " + said + ")", hit.size() == 1);
            UIElement element = hit.get(0);
            at[0] = element.getPositionX() + element.getSizeWidth() / 2f;
            at[1] = element.getPositionY() + element.getSizeHeight() / 2f;
            ctx.input().moveTo(at[0], at[1]);
        });
        s.step(label, ctx -> {
            ctx.input().mouseDown(at[0], at[1], Keys.MOUSE_LEFT);
            ctx.input().mouseUp(at[0], at[1], Keys.MOUSE_LEFT);
        });
    }

    /** Parks the cursor on the menu branch that says {@code text}, which is what opens its submenu. */
    public static void hoverMenuBranch(ScenarioBuilder s, String label, String text) {
        s.step(label, ctx -> {
            List<UIElement> hit = new ArrayList<>();
            List<String> said = new ArrayList<>();
            for (var ref : ctx.query().select(".__menu_branch-node__").list()) {
                String entry = textOf(ref.element());
                said.add(entry);
                if (entry.equals(text)) {
                    hit.add(ref.element());
                }
            }
            ctx.log("branches say " + said);
            ctx.require("exactly one branch says '" + text + "'", hit.size() == 1);
            UIElement element = hit.get(0);
            ctx.input()
                    .moveTo(
                            element.getPositionX() + element.getSizeWidth() / 2f,
                            element.getPositionY() + element.getSizeHeight() / 2f);
        });
    }

    /** Two clicks inside ModularUI's double-click window, on a point resolved at step time. */
    public static void doubleClick(ScenarioBuilder s, String label, Function<TestContext, float[]> point) {
        float[] at = new float[2];
        s.step(label + " :aim", ctx -> {
            System.arraycopy(point.apply(ctx), 0, at, 0, 2);
            ctx.input().moveTo(at[0], at[1]);
        });
        s.step(label + " :double-click", ctx -> doubleClickAt(ctx, at[0], at[1]));
    }

    /**
     * Both clicks of a double-click, in one step.
     *
     * <p>⚠️ Not a step each with a settle between them: ModularUI times the pair on the wall clock (300 ms,
     * {@code ModularUI.mouseReleased}), and in a parallel run — four clients on one machine — a frame
     * between two steps can take longer than that on its own, so the second click came as a click.
     */
    public static void doubleClickAt(TestContext ctx, float x, float y) {
        for (int i = 0; i < 2; i++) {
            ctx.input().mouseDown(x, y, Keys.MOUSE_LEFT);
            ctx.input().mouseUp(x, y, Keys.MOUSE_LEFT);
        }
    }

    // ---- the in-world subject ----

    /**
     * Puts the camera three-quarters on to the subject, close, and does it <b>again before every
     * shot</b>.
     *
     * <p>Not tidiness. The subject walks, so a camera placed once at the start is looking at empty
     * grass by the third screenshot — and every check still passes, because they read the state
     * machine rather than the picture. One scenario shipped that way: three of five shots were
     * grass.
     *
     * <p>More than a photograph, too: a prefab instance is only ticked while its entity is being
     * <b>rendered</b>, so an entity that walks out of frame stops deriving its context entirely and
     * every value read from it afterwards is whatever it froze at.
     *
     * <p>Three-quarter front rather than side-on, because a Minecraft character seen edge-on is a
     * silhouette and the point of these files is that somebody looks at them.
     */
    public static void frameSubject(ScenarioBuilder s) {
        frameSubject(s, 2.2, 1.7, 2.2, 135f, 12f);
    }

    /**
     * {@link #frameSubject} from a place the caller picks — for a subject that walks along its own
     * facing and would leave a head-on frame in a second.
     */
    public static void frameSubject(ScenarioBuilder s, double dx, double dy, double dz, float yaw, float pitch) {
        s.server("frame the subject", sc -> {
            for (var entity : sc.level().getEntities().getAll()) {
                if (entity instanceof StudioEntity studio) {
                    sc.player()
                            .connection
                            .teleport(studio.getX() + dx, studio.getY() + dy, studio.getZ() + dz, yaw, pitch);
                    return;
                }
            }
        });
    }

    /** The server's mover of the first {@link StudioEntity} that has one. */
    public static MovementComponent mover(ServerContext sc) {
        for (var entity : sc.level().getEntities().getAll()) {
            if (entity instanceof StudioEntity) {
                var found = ESEntityRuntime.mover(entity);
                if (found != null) {
                    return found;
                }
            }
        }
        throw new IllegalStateException("no studio_entity with a mover on the server");
    }

    /** The mover driving the local player, which is not the subject. */
    @Nullable
    public static MovementComponent playerMover(TestContext ctx) {
        var player = ctx.mc().player;
        return player == null ? null : ESEntityRuntime.drivingMover(player);
    }

    /** The integrated server's copy of the player's animation component — the other side of every key. */
    @Nullable
    public static AnimationBlueprintComponent serverBlueprint(TestContext ctx) {
        var server = ctx.mc().getSingleplayerServer();
        var local = ctx.mc().player;
        var player =
                server == null || local == null ? null : server.getPlayerList().getPlayer(local.getUUID());
        return player == null ? null : ESEntityRuntime.find(player, AnimationBlueprintComponent.class);
    }
}
