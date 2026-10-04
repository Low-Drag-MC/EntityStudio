package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.camera.ESCameraDriver;
import com.lowdragmc.entitystudio.client.debug.DebugHierarchyNode;
import com.lowdragmc.entitystudio.client.debug.DebuggerWindow;
import com.lowdragmc.entitystudio.runtime.debug.ComponentAddress;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.ABPEditorView;
import com.lowdragmc.entitystudio.gui.editor.blendspace.BlendSpaceEditorView;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceCache;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.IPoseSource;
import com.lowdragmc.lowdraglib2.editor.resource.FilePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.ui.EditorWindow;
import com.lowdragmc.lowdraglib2.editor.ui.SplittableWindow;
import com.lowdragmc.lowdraglib2.editor.ui.View;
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
import com.lowdragmc.lowdraglib2.gui.ui.elements.Menu;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import dev.vfyjxf.taffy.style.TaffyPosition;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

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
    public static final String EDITOR = "#es_editor";
    public static final String GRAPH_CANVAS = "#es_graph_canvas";
    public static final String BLEND_CANVAS = "#es_blend_canvas";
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
     * {@code es_bench} and {@code es_spark} are: a deliberate run rather than a toll on every one.
     *
     * <p>Run them when the editor is what changed:
     * {@code gradlew runParTest verifyParTest -PldTest=group:entitystudio_editor -PldTestJobs=4}.
     */
    public static final String EDITOR_GROUP = "entitystudio_editor";

    // ⚠️ Why nearly every scenario here says `settleAfterAssertions(false)`, why three do not, and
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
    // of its own. Seven were rewritten that way; three scenarios keep the idle instead and say why
    // on their own `configure` — es_anim_dynamics and es_anim_dynamics_ride measure a physics chain
    // against a moving animation, and es_flight_toggle's double tap has to fit inside a window
    // measured in REAL seconds, so making the other shards busier is what breaks it.
    //
    // The 60 ms default is a different thing and is load-bearing: it is one client tick plus a
    // margin, and `ModularUI#tick()` at 20 Hz is what refreshes data-bound labels. At 30 ms
    // es_skeleton_editor went red on "and it followed back", where the step before types a profile
    // name into a field and the row below had not caught up yet. Leave it at 60.

    private EsUiTest() {
    }

    /** The editor's settings as a scenario found them — see {@link #openEditor}. */
    private static final String EDITOR_PREFS = "es.editor_prefs";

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
            if (ctx.get(EDITOR_PREFS) instanceof net.minecraft.nbt.CompoundTag saved) {
                EditorPrefs.restore(saved);
            }
        });
        s.openModularUI("the EntityStudio editor", ctx -> new ModularUI(UI.of(
                        EditorWindow.open(ESEditor.WINDOW_ID, ESEditor::new).setId("es_editor")))
                        .shouldCloseOnEsc(false)
                        .shouldCloseOnKeyInventory(false))
                .awaitModularUI()
                .waitUntil("the editor has laid out", ctx -> ESEditor.current() != null
                        && ESEditor.current().getSizeWidth() > 0);
    }

    public static void loadProject(ScenarioBuilder s) {
        s.settleMs(400).step("open an empty prefab",
                ctx -> editor(ctx).loadProject(new ESPrefabProject(), null));
    }

    /** Opens the editor on an empty prefab — how all but the smoke scenario start. */
    public static void openEditorWithProject(ScenarioBuilder s) {
        openEditor(s);
        loadProject(s);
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
            AssetLookup.forEachEntry(SourceModelResource.INSTANCE, (name, source) ->
                    ctx.log("re-imported " + name + " (" + SourceCache.ensureParsed(source).size() + " issues)"));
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
            Set.of("mc_man.glb", "mc_man_fist.glb", "hf_man.glb", "withered.glb", "spider.glb");

    /**
     * Sources that are not brought to {@code ESObject.AUTHORED_HEIGHT}, and what they are brought to
     * instead, in blocks.
     *
     * <p>The same shape as {@link #AUTHORED_FACING_FORWARD} and for the same reason: a per-file fact
     * that a user answers in the Resources panel and a fixture with no user has to state. 1.9 is
     * {@code studio_entity}'s standing height and the right default for a model of a person;
     * {@code withered} is a boss the player wears, and 2 is what it was authored to.
     *
     * <p>⚠️ Measured against the <b>bind pose</b> ({@code PrefabBuilder.measureHeight}), which for
     * this model is 4.166 units against a standing height of about 3.79 — so the character ends up a
     * little under the number here. That is the importer's rule, not a slip.
     */
    private static final Map<String, Float> FIT_HEIGHTS = Map.of("withered.glb", 2f);

    /**
     * Registers any glb sitting in the managed {@code sources/} folder that the library does not
     * know about yet — the "someone handed me their project folder" case, and how fixtures get in
     * without going through the file dialog.
     */
    private static void adoptUnregisteredSources() {
        File[] files = SourceCache.sourcesDir().listFiles((dir, name) ->
                name.endsWith(".glb") || name.endsWith(".gltf"));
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
                source = new SourceModel(source.fileName(), source.uuid(),
                        source.settings().facingAuthoredForward());
            }
            Float fitHeight = FIT_HEIGHTS.get(file.getName());
            if (fitHeight != null) {
                source = new SourceModel(source.fileName(), source.uuid(),
                        source.settings().withFitHeight(fitHeight));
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
            if (preferredName != null
                    && AssetLookup.assetName(entry.getKey()).equalsIgnoreCase(preferredName)) {
                return entry.getKey();
            }
            if (fallback == null) {
                fallback = entry.getKey();
            }
        }
        return fallback;
    }

    /**
     * Brings the Resources panel to a given resource type AND to the provider that holds the
     * project's own assets.
     *
     * <p>Both halves are needed. The type strip is icons only, so picking one by position would
     * be a guess that breaks the next time a type is registered; and selecting the type alone
     * lands on whichever provider is first — usually {@code built-in}, which is empty — so the
     * panel looks broken rather than merely unfocused.
     *
     * @return false when the editor has no tab for that resource
     */
    public static <T> boolean openResourceType(TestContext ctx, Resource<T> resource) {
        return openResourceType(ctx, resource, fileProvider(resource));
    }

    /**
     * As above, but lands on a provider the caller names.
     *
     * <p>Needed for anything whose assets are import products: clips live in the read-only
     * {@code cache} provider, and the writable one this otherwise picks is empty for them — a panel
     * that looks broken rather than merely unfocused, and a scenario that would pass on it.
     *
     * <p>⚠️ The Resources view shares its dock with Preview, and the editor <b>remembers which of
     * them was last on top</b> — a layout that rides along into every parallel shard, because the
     * asset seed copies the whole of {@code runs/client/ldlib2} and the layouts live in it. Leave
     * the view behind Preview and the grid is still in the element tree, so {@code hasCell} and
     * every other query answers as usual, but the double-click lands on whatever is drawn over it.
     * That reads as "opening the asset does nothing" in three scenarios at once. So bring the view
     * itself to the front, not just the type tab inside it.
     */
    @SuppressWarnings("unchecked")
    public static <T> boolean openResourceType(TestContext ctx, Resource<T> resource,
                                               @Nullable IResourceProvider<T> provider) {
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
                        ((ResourceContainer<T>) container)
                                .selectProvider(provider);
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
        for (var providers : resource.getResourceInstance().getBuiltinProviders().values()) {
            for (var candidate : providers) {
                if (candidate instanceof com.lowdragmc.entitystudio.gui.editor.importer.CacheResourceProvider<?>) {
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
    public static ResourceProviderContainer<?> providerContainer(TestContext ctx, Resource<?> resource,
                                                                 @Nullable IResourceProvider<?> provider) {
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

    /**
     * The live {@link ResourceProviderContainer} on
     * screen for a type — the one wired to the editor, as opposed to a fresh one a caller builds.
     *
     * <p>Which matters for anything that opens a document: the container is what tracks open views
     * and where they are placed, so driving a throwaway instance would exercise a code path no user
     * ever takes.
     */
    @Nullable
    public static ResourceProviderContainer<?> providerContainer(TestContext ctx, Resource<?> resource) {
        for (var view : editor(ctx).rootWindow.getAllViews()) {
            if (!(view instanceof ResourceView resourceView)) {
                continue;
            }
            for (var entry : resourceView.tabView.getTabContents().entrySet()) {
                if (entry.getValue() instanceof ResourceContainer<?> container
                        && container.resourceInstance.resource == resource) {
                    for (var child : container.providerContainer.getChildren()) {
                        if (child instanceof ResourceProviderContainer<?> panel) {
                            return panel;
                        }
                    }
                }
            }
        }
        return null;
    }

    /**
     * The clip editor for a particular asset.
     *
     * <p>Ask for this and not {@link #clipView} the moment a scenario has two clips open. "The one
     * in front" is not a single view once the tabs land in different containers — which is what
     * happens after {@link #collapseScene} moves things around — and each is then selected in its
     * own container, so the answer is whichever the view list happens to reach first.
     */
    @Nullable
    public static com.lowdragmc.entitystudio.gui.editor.clip.ClipEditorView clipViewFor(
            TestContext ctx, IResourcePath path) {
        for (var view : editor(ctx).rootWindow.getAllViews()) {
            if (view instanceof com.lowdragmc.entitystudio.gui.editor.clip.ClipEditorView clip
                    && path.equals(clip.assetPath())) {
                return clip;
            }
        }
        return null;
    }

    /** The clip editor tab currently in front, or any open one. */
    @Nullable
    public static com.lowdragmc.entitystudio.gui.editor.clip.ClipEditorView clipView(TestContext ctx) {
        com.lowdragmc.entitystudio.gui.editor.clip.ClipEditorView fallback = null;
        for (var view : editor(ctx).rootWindow.getAllViews()) {
            if (view instanceof com.lowdragmc.entitystudio.gui.editor.clip.ClipEditorView clip) {
                var host = clip.getViewContainer();
                if (host != null && host.isViewSelected(clip)) {
                    return clip;
                }
                fallback = clip;
            }
        }
        return fallback;
    }

    /**
     * <b>The scroller a resource type's cells live in</b>, or null when that panel is not open.
     *
     * <p>Needed because a {@code #id} selector does not resolve for these cells. Do not repeat the
     * guess that used to be written here — that the query "does not walk into a ScrollerView" — it
     * is not a tree walk at all. What is true is only the symptom: the ids set on the cells and
     * sub-tiles were not resolvable, so a scenario that wants to press something in the grid finds
     * the element through here and synthesizes the click at its coordinates.
     *
     * <p>⚠️ <b>Anything about to click wants this one rather than {@link #resourceGrid}</b>, whose
     * job is to scroll a cell in and then to check it against a rectangle that is actually drawn.
     */
    @Nullable
    public static ScrollerView resourceScroller(TestContext ctx, Resource<?> resource) {
        for (var view : editor(ctx).rootWindow.getAllViews()) {
            if (!(view instanceof ResourceView resourceView)) {
                continue;
            }
            for (var entry : resourceView.tabView.getTabContents().entrySet()) {
                if (entry.getValue() instanceof ResourceContainer<?> container
                        && container.resourceInstance.resource == resource) {
                    for (var child : container.providerContainer.getChildren()) {
                        if (child instanceof ResourceProviderContainer<?> panel) {
                            return panel.scrollerView;
                        }
                    }
                }
            }
        }
        return null;
    }

    /**
     * The cells themselves — {@link #resourceScroller}'s <b>content</b>, which is as tall as the
     * whole list.
     *
     * <p>⚠️ So a cell found in here is somewhere in the list, not somewhere on the screen: with
     * twenty-five contexts in the library most of them sit past the bottom of a panel sixty pixels
     * tall, and a click at one of their coordinates lands on whatever is drawn there instead.
     */
    @Nullable
    public static UIElement resourceGrid(TestContext ctx, Resource<?> resource) {
        ScrollerView scroller = resourceScroller(ctx, resource);
        return scroller == null ? null : scroller.viewContainer;
    }

    /**
     * <b>Where to click {@code target}</b>, having required that the point is inside {@code visible}.
     *
     * <p>⚠️⚠️ Being in the tree is not being under the pointer. Every list in this editor scrolls,
     * so an element that exists can be laid out past the edge of what is drawn; a click at its
     * coordinates then lands on whatever IS drawn there, silently, and the failure surfaces several
     * steps later as the thing that click would have caused never happening.
     *
     * <p>⭐ Both rectangles are logged, because comparing them across two runs is what identified a
     * real one: {@code 1509x728} against {@code 749x343} says "different viewport" at a glance,
     * where "the rows never appeared" says nothing.
     *
     * @param visible the element whose drawn area bounds the click — a {@code ScrollerView} rather
     *                than its content, which is as tall as the whole list
     */
    public static float[] clickPointInside(TestContext ctx, String what, UIElement target,
                                           UIElement visible) {
        float x = target.getPositionX() + target.getSizeWidth() / 2f;
        float y = target.getPositionY() + target.getSizeHeight() / 2f;
        ctx.log(what + ": at (" + x + ", " + y + "), inside " + visible.getPositionX() + ","
                + visible.getPositionY() + " " + visible.getSizeWidth() + "x" + visible.getSizeHeight());
        ctx.require(what + " is where a click would reach it",
                x >= visible.getPositionX() && x <= visible.getPositionX() + visible.getSizeWidth()
                        && y >= visible.getPositionY()
                        && y <= visible.getPositionY() + visible.getSizeHeight());
        return new float[]{x, y};
    }

    /**
     * Scrolls the nearest scroller so {@code target} sits in the middle of it — a row deep inside a
     * tall item, which {@code scrollToChild} (the item's top) would leave below the bottom edge.
     *
     * @return false when {@code target} is in no scroller
     */
    public static boolean scrollToShow(UIElement target) {
        for (UIElement up = target.getParent(); up != null; up = up.getParent()) {
            if (up instanceof ScrollerView scroller) {
                float range = scroller.getContainerHeight() - scroller.viewPort.getContentHeight();
                if (range <= 0) {
                    return true;
                }
                float offset = target.getPositionY() - scroller.viewContainer.getPositionY();
                float wanted = offset - scroller.viewPort.getContentHeight() / 2f;
                scroller.verticalScroller.setNormalizedValue(Math.max(0f, Math.min(1f, wanted / range)));
                return true;
            }
        }
        return false;
    }

    /** Every descendant of {@code root} whose id starts with {@code prefix}, in tree order. */
    public static List<UIElement> descendantsWithIdPrefix(UIElement root, String prefix) {
        List<UIElement> found = new java.util.ArrayList<>();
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

    /**
     * The provider on the library's own folder — where a fixture writes. By name, not "the first file
     * provider": an example that keeps its assets in a folder of its own registers a provider there,
     * and every fixture after it would have followed ({@code ResourceFolders}).
     */
    @Nullable
    public static <T> IResourceProvider<T> fileProvider(Resource<T> resource) {
        return com.lowdragmc.entitystudio.gui.editor.resource.ResourceFolders.library(resource);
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
        com.lowdragmc.entitystudio.gui.editor.preview.EditorMeta.forget(path);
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

    @Nullable
    public static ABPEditorView blueprintView(TestContext ctx) {
        for (var view : editor(ctx).rootWindow.getAllViews()) {
            if (view instanceof ABPEditorView abp) {
                return abp;
            }
        }
        return null;
    }

    /** The blend space under test is the FRONT tab; several can be open at once. */
    @Nullable
    public static BlendSpaceEditorView blendSpaceView(TestContext ctx) {
        BlendSpaceEditorView fallback = null;
        for (var view : editor(ctx).rootWindow.getAllViews()) {
            if (view instanceof BlendSpaceEditorView blendSpace) {
                var host = blendSpace.getViewContainer();
                if (host != null && host.isViewSelected(blendSpace)) {
                    return blendSpace;
                }
                fallback = blendSpace;
            }
        }
        return fallback;
    }

    /** The skeleton under test is the FRONT tab; several can be open at once. */
    @Nullable
    public static com.lowdragmc.entitystudio.gui.editor.skeleton.SkeletonEditorView
            skeletonView(TestContext ctx) {
        com.lowdragmc.entitystudio.gui.editor.skeleton.SkeletonEditorView fallback = null;
        for (var view : editor(ctx).rootWindow.getAllViews()) {
            if (view instanceof com.lowdragmc.entitystudio.gui.editor.skeleton
                    .SkeletonEditorView skeleton) {
                var host = skeleton.getViewContainer();
                if (host != null && host.isViewSelected(skeleton)) {
                    return skeleton;
                }
                fallback = skeleton;
            }
        }
        return fallback;
    }

    /** The montage under test is the FRONT tab; several can be open at once. */
    @Nullable
    public static com.lowdragmc.entitystudio.gui.editor.montage.MontageEditorView montageView(TestContext ctx) {
        com.lowdragmc.entitystudio.gui.editor.montage.MontageEditorView fallback = null;
        for (var view : editor(ctx).rootWindow.getAllViews()) {
            if (view instanceof com.lowdragmc.entitystudio.gui.editor.montage.MontageEditorView montage) {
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

    /** Ids the open graph canvas so a drag can name it, and returns nothing but the id. */
    public static void idGraphCanvas(ScenarioBuilder s) {
        s.step("id the graph canvas", ctx -> {
            ABPEditorView view = blueprintView(ctx);
            ctx.require("a blueprint editor is open", view != null);
            view.graphEditor().getCurrentView().graphView.setId(GRAPH_CANVAS.substring(1));
        });
    }

    /**
     * Collapses (does not close) the Scene pane so the editor under test gets most of the window.
     *
     * <p>Pushes the splitter that separates the two, exactly as dragging it by hand would. Worth
     * doing before any screenshot: the Scene takes half the window, and a capture of a checkerboard
     * is not a capture of the thing under test.
     */
    public static void collapseScene(ScenarioBuilder s, Function<TestContext, View> keep) {
        collapseView(s, "the Scene pane", ctx -> editor(ctx).sceneView, keep);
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
    public static void collapseView(ScenarioBuilder s, String label,
                                    Function<TestContext, View> collapse,
                                    Function<TestContext, View> keep) {
        s.settleMs(400).step("collapse " + label, ctx -> {
            View keepView = keep.apply(ctx);
            View collapseView = collapse.apply(ctx);
            ctx.require("there is a view to keep", keepView != null);
            ctx.require("there is a view to collapse", collapseView != null);
            ctx.check("collapsed " + label,
                    separateAndCollapse(editor(ctx).rootWindow, collapseView, keepView));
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

    /**
     * The pose a renderer in this tree would actually skin with.
     *
     * <p>Deliberately resolved the way {@code SkinnedMeshRendererComponent} resolves it — from a
     * mesh object outwards — instead of asking the driver for its own output. The two are not the
     * same thing: any nearer pose source shadows the driver, and then the component under test can
     * be producing a perfect blend that nothing on screen is reading.
     */
    @Nullable
    public static ModelPose renderedPose(@Nullable ESObject root) {
        IPoseSource source = renderedPoseSource(root);
        return source == null ? null : source.modelPose();
    }

    /** The pose source a renderer in this tree resolves to — which need not be the one under test. */
    @Nullable
    public static IPoseSource renderedPoseSource(@Nullable ESObject root) {
        MeshRendererBase renderer = root == null ? null : findRenderer(root);
        var owner = renderer == null ? null : renderer.owner();
        return owner == null ? null : owner.findPoseSource();
    }

    /**
     * A cheap fingerprint of a posed skeleton: the sum of every joint's model-space translation.
     *
     * <p>Node weights and sample phases can all be correct while this never moves, which is exactly
     * the failure the weight-based checks cannot see.
     */
    public static float poseFingerprint(@Nullable ESObject root) {
        ModelPose pose = renderedPose(root);
        if (pose == null) {
            return Float.NaN;
        }
        float sum = 0f;
        for (int i = 0; i < pose.size(); i++) {
            sum += pose.matrix(i).m30() + pose.matrix(i).m31() + pose.matrix(i).m32();
        }
        return sum;
    }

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

    public static int countPoseSources(ESObject root) {
        int[] total = {0};
        root.forEachInSubtree(object -> {
            for (var component : object.components()) {
                if (component instanceof IPoseSource) {
                    total[0]++;
                }
            }
        });
        return total[0];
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
        return s.server("/es " + command, sc -> sc.server().getCommands().performPrefixedCommand(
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
        return s.timeoutMs(20_000).waitUntil(
                "the client's world holds no subject from anything that ran before",
                ctx -> studioEntity(ctx) == null);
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
            ctx.mc().options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
        });
    }

    private static final String PLAYER_HOME = "es.uitest.player_home";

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
     * <p>⭐⭐⭐ It cost days. {@code es_fx_player_world} lifts the camera thirty blocks and had no
     * teardown at all; {@code es_launch} then stood the player up <i>where they already were</i>,
     * put its pig in mid-air beside them, recorded <i>that</i> as "where the ground is", and spent
     * thirty seconds waiting for a mount to hand back a body that was still falling. Four more
     * scenarios behind it in the same shard never saw what they spawned. Every symptom of it — five
     * scenarios red, a different five each run, nothing but timeouts — reads exactly like four
     * clients fighting over one GPU, and it is not: it reproduces at {@code -PldTestJobs=1} with
     * nothing else running, in sixty seconds, from
     * {@code -PldTest=es_fx_player_world,es_launch}.
     *
     * <p>⚠️ Call it from {@code define}, before the scenario moves anybody. The recording is a server
     * step, so it is ordered against the other server steps rather than racing them.
     */
    public static ScenarioBuilder restorePlayerOnTeardown(ScenarioBuilder s) {
        s.server("remember where the player was standing", sc ->
                sc.put(PLAYER_HOME, sc.player().position()));
        return s.teardownServer("put the player back where this scenario found them", sc -> {
            net.minecraft.world.phys.Vec3 home = sc.get(PLAYER_HOME);
            if (home == null) {
                return;
            }
            sc.player().connection.teleport(home.x, home.y, home.z,
                    sc.player().getYRot(), sc.player().getXRot());
            sc.player().setDeltaMovement(0, 0, 0);
            // ⚠️ `state().remove`, never `put(key, null)` — the scratch map is a ConcurrentHashMap
            // and throws on a null value, which would make this teardown the thing that failed to
            // tear down. That exact mistake cost a run here.
            sc.state().remove(PLAYER_HOME);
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
    public static boolean everyControlHandsTheLegsOver(TestContext ctx,
                                                       @Nullable com.lowdragmc.entitystudio.core.animgraph
                                                               .AnimGraphInstance instance, int atLeast) {
        if (instance == null) {
            ctx.log("no graph to read the controls of");
            return false;
        }
        var controls = instance.nodesOf(
                com.lowdragmc.entitystudio.core.animgraph.nodes.SkeletalControlNode.class);
        if (controls.size() < atLeast) {
            ctx.log("expected at least " + atLeast + " skeletal controls, found " + controls.size());
            return false;
        }
        boolean all = true;
        for (var node : controls) {
            var alpha = node.alpha();
            boolean inverted = alpha.alphaInputType
                    == com.lowdragmc.entitystudio.core.animgraph.control.AlphaInputType.Curve
                    && alpha.alphaCurveName.equals(
                            com.lowdragmc.entitystudio.gui.editor.example.SwordCharacterExample.DISABLE_FOOT_IK)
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
            var mounts = studio.getExistingDataOrNull(
                    com.lowdragmc.entitystudio.runtime.entity.ESAttachments.MOUNTS.get());
            if (mounts != null && !mounts.isEmpty()) {
                return studio;
            }
        }
        return all.isEmpty() ? null : all.getFirst();
    }

    /** Every {@code StudioEntity} the client is rendering — for a scenario that spawned a crowd. */
    public static java.util.List<StudioEntity> studioEntities(TestContext ctx) {
        var level = ctx.level();
        if (level == null) {
            return java.util.List.of();
        }
        java.util.List<StudioEntity> found = new java.util.ArrayList<>();
        for (var entity : level.entitiesForRendering()) {
            if (entity instanceof StudioEntity studio) {
                found.add(studio);
            }
        }
        return found;
    }

    /** The in-world subject's own tree — the {@link ESMount#BODY} prefab attached to it. */
    @Nullable
    public static com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance studioHandle(TestContext ctx) {
        StudioEntity entity = studioEntity(ctx);
        return entity == null ? null
                : com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(
                        entity, com.lowdragmc.entitystudio.runtime.entity.ESMount.BODY);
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
        var instance = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(
                entity, com.lowdragmc.entitystudio.runtime.entity.ESMount.BODY);
        return instance == null ? null
                : instance.root().getComponentInChildren(AnimationBlueprintComponent.class);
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
        if (instance.eventGraph() instanceof com.lowdragmc.entitystudio.runtime.eventgraph.EventGraphExecution run
                && run.graph() != null && run.graph().unsafeNodeName() != null) {
            ctx.log("kept on the render thread by " + run.graph().unsafeNodeName());
        }
        return instance.eventGraphsReadyForWorker();
    }

    // ---- a reference row to drop onto ----

    /**
     * An object carrying a mesh renderer with no mesh, selected, its group unfolded: a mesh row on screen
     * for an asset to be dropped onto. The renderer is put in the context under {@code key}.
     */
    public static void selectNewMeshRenderer(ScenarioBuilder s, String key) {
        s.step("put a mesh renderer with no mesh in the prefab, and select it", ctx -> {
            ESObject object = new ESObject("DragTarget");
            var renderer = new com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent();
            object.addComponent(renderer);
            editor(ctx).prefabRoot().addChild(object);
            ctx.put(key, renderer);
            editor(ctx).onObjectSelected(object);
        }).settleMs(600);
        // a new component's group opens folded; the name on its header bar opens it
        clickPoint(s, "unfold the mesh renderer in the Inspector", ctx -> {
            var icons = descendantsWithIdPrefix(editor(ctx).rootWindow, "es_component_icon_mesh_renderer");
            ctx.require("the Inspector has a mesh renderer header", icons.size() == 1);
            UIElement icon = icons.get(0);
            return new float[]{icon.getPositionX() + icon.getSizeWidth() + 30f,
                    icon.getPositionY() + icon.getSizeHeight() / 2f};
        });
        s.waitUntil("the mesh row is on screen", ctx -> firstAssetPick(ctx) != null);
    }

    /** The first asset row's picker box on screen — with {@link #selectNewMeshRenderer}, its mesh row. */
    @Nullable
    public static UIElement firstAssetPick(TestContext ctx) {
        for (UIElement pick : descendantsWithIdPrefix(editor(ctx).rootWindow, "es_asset_pick")) {
            if (pick.isDisplayed() && pick.getSizeWidth() > 0 && pick.getSizeHeight() > 0) {
                return pick;
            }
        }
        return null;
    }

    /** The one folder button on screen — an asset row's, shown while its value is a file the Assets tab reaches. */
    public static float[] shownLocateButton(TestContext ctx) {
        List<UIElement> shown = new java.util.ArrayList<>();
        for (UIElement locate : descendantsWithIdPrefix(editor(ctx).rootWindow, "es_asset_locate")) {
            if (locate.isDisplayed() && locate.getSizeWidth() > 0) {
                shown.add(locate);
            }
        }
        ctx.require("exactly one asset row offers its folder button (found " + shown.size() + ")", shown.size() == 1);
        UIElement button = shown.get(0);
        return new float[]{button.getPositionX() + button.getSizeWidth() / 2f,
                button.getPositionY() + button.getSizeHeight() / 2f};
    }

    /**
     * Whether the Assets tab shows {@code file} the way a person sees it: on show, at its folder, with it selected —
     * the folder reached from the root by the very same path (the breadcrumb and the tree compare paths, so an
     * equivalent spelling climbs past the root to the drive and leaves the tree behind), the tree on that folder, and
     * the file read by its type's provider there rather than drawn as unreadable.
     */
    public static boolean assetBrowserShows(TestContext ctx, Resource<?> resource, File file) {
        var browser = editor(ctx).resourceView.getAssetBrowser();
        File directory = browser.getCurrentDirectory();
        File selected = browser.getSelectedFile();
        boolean fromRoot = false;
        for (File step = directory; step != null; step = step.getParentFile()) {
            if (step.equals(browser.getRoot())) {
                fromRoot = true;
                break;
            }
        }
        boolean tree = browser.tree.getSelected().stream().anyMatch(node -> node.getKey().equals(directory));
        boolean selectedIt = selected != null && selected.toPath().toAbsolutePath().normalize()
                .equals(file.toPath().toAbsolutePath().normalize());
        boolean loaded = false;
        for (UIElement child : browser.getChildren()) {
            if (child instanceof ResourceProviderContainer<?> container && selected != null
                    && container.resourceProvider.getResourceInstance() == resource.getResourceInstance()) {
                loaded = container.resourceProvider.hasResource(new FilePath(selected));
            }
        }
        ctx.log("browser at " + directory + " (root " + browser.getRoot() + " reached: " + fromRoot + ", tree on it: "
                + tree + "), selected " + selected + " (the file: " + selectedIt + ", read: " + loaded + ")");
        return browser.isDisplayed() && fromRoot && tree && selectedIt && loaded;
    }

    // ---- gestures ----

    /** Resolves a selector to its centre, for {@link #drag}. */
    public static Function<TestContext, float[]> at(String selector) {
        return ctx -> {
            var bounds = ctx.el(selector).bounds();
            return new float[]{bounds.centerX(), bounds.centerY()};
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
    public static void drag(ScenarioBuilder s, String label,
                            Function<TestContext, float[]> from, Function<TestContext, float[]> to) {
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
        for (float t : new float[]{0.35f, 0.75f, 1f}) {
            s.step(label + " :move " + t, ctx -> ctx.input().dragTo(
                    Mth.lerp(t, start[0], end[0]), Mth.lerp(t, start[1], end[1]), Keys.MOUSE_LEFT));
        }
        // a jitter at the destination so the target sees a drag update while hovered, not only the
        // enter that arrived with it
        s.step(label + " :settle", ctx -> ctx.input().dragTo(end[0] + 1, end[1], Keys.MOUSE_LEFT));
        s.step(label + " :drop", ctx -> ctx.input().mouseUp(end[0], end[1], Keys.MOUSE_LEFT));
    }

    /**
     * Arms a stand-in for a resource tile, carrying a real {@link DraggedAsset} payload.
     *
     * <p>Tiles are the genuine source of an asset drag, but locating one inside the resource
     * panel's virtualised cell grid from a scenario is fragile. This reproduces exactly what a tile
     * does — press, then {@code startDrag} on {@code MOUSE_LEAVE} while held — so the whole LDLib2
     * drag path and our own drop handler run against a genuine payload.
     */
    public static <T> void armAssetDrag(TestContext ctx, Resource<T> resource, String ref, String label) {
        IResourcePath path = IResourcePath.parse(ref);
        T value = path == null ? null : resource.getResourceInstance().getResource(path);
        if (value == null) {
            throw new IllegalStateException(label + " reference " + ref + " does not resolve");
        }
        armDrag(ctx, new DraggedAsset(value, path), label);
        ctx.log(label + " drag source armed with " + ref);
    }

    /**
     * The same for a plain file, carrying what the asset browser's own drag carries for one
     * ({@code AssetBrowser.DraggedAssets}) — a prefab dragged out of the browser onto the Hierarchy.
     */
    public static void armFileDrag(TestContext ctx, File file, String label) {
        armDrag(ctx, new com.lowdragmc.lowdraglib2.editor.ui.browser.AssetBrowser.DraggedAssets(List.of(file)), label);
        ctx.log(label + " drag source armed with " + file);
    }

    /** A drag of a source model, as its tile in the source library starts one. */
    public static void armSourceDrag(TestContext ctx, com.lowdragmc.entitystudio.gui.editor.importer.SourceModel source, String label) {
        armDrag(ctx, source, label);
        ctx.log(label + " drag source armed with " + source.fileName());
    }

    private static void armDrag(TestContext ctx, Object payload, String label) {
        ModularUI ui = ctx.requireUI();
        var window = ctx.mc().getWindow();
        // one at a time: a scenario that arms a second drag leaves the first source in the tree,
        // and the query the drag aims with then finds two of them and refuses
        for (UIElement stale : new java.util.ArrayList<>(ui.ui.rootElement.getChildren())) {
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
        }).style(style -> style.backgroundTexture(new ColorRectTexture(0xFF3AA0FF)));

        boolean[] pressed = {false};
        source.addEventListener(UIEvents.MOUSE_DOWN, event -> {
            pressed[0] = true;
            event.stopPropagation();
        });
        source.addEventListener(UIEvents.MOUSE_UP, event -> pressed[0] = false);
        source.addEventListener(UIEvents.MOUSE_LEAVE, event -> {
            if (pressed[0] && source.isMouseDown(0)) {
                source.startDrag(payload, new TextTexture(label));
            }
            pressed[0] = false;
        }, true);
        ui.ui.rootElement.addChild(source);
    }

    // ---- pixels ----

    /**
     * The framebuffer pixels inside an element, as ABGR ints — for {@link #pixelsDiffering}: two
     * snapshots of the same view in the same pose, one with particles in the air and one without,
     * differ exactly where the particles were drawn.
     */
    public static int[] pixelSnapshot(UIElement element) {
        var bounds = com.lowdragmc.lowdraglib2.uitest.ElementBounds.of(element);
        try (var frame = com.lowdragmc.lowdraglib2.uitest.capture.FrameCapture.grab()) {
            var region = com.lowdragmc.lowdraglib2.uitest.capture.FrameCapture.crop(frame, bounds, 0f);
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
        var bounds = com.lowdragmc.lowdraglib2.uitest.ElementBounds.of(element);
        try (var frame = com.lowdragmc.lowdraglib2.uitest.capture.FrameCapture.grab()) {
            var region = com.lowdragmc.lowdraglib2.uitest.capture.FrameCapture.crop(frame, bounds, 0f);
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
                        int abgr = region.getPixelRGBA(x, y);   // NativeImage packs ABGR
                        int r = abgr & 0xFF;
                        int g = (abgr >> 8) & 0xFF;
                        int b = (abgr >> 16) & 0xFF;
                        if (Math.abs(r - wantR) <= tolerance && Math.abs(g - wantG) <= tolerance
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
        var bounds = com.lowdragmc.lowdraglib2.uitest.ElementBounds.of(element);
        try (var frame = com.lowdragmc.lowdraglib2.uitest.capture.FrameCapture.grab()) {
            var region = com.lowdragmc.lowdraglib2.uitest.capture.FrameCapture.crop(frame, bounds, 0f);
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

    /** Whether an ABGR pixel from {@link #pixelRows} is within {@code tolerance} per channel of an ARGB colour. */
    public static boolean near(int abgr, int argb, int tolerance) {
        return Math.abs((abgr & 0xFF) - ((argb >> 16) & 0xFF)) <= tolerance
                && Math.abs(((abgr >> 8) & 0xFF) - ((argb >> 8) & 0xFF)) <= tolerance
                && Math.abs(((abgr >> 16) & 0xFF) - (argb & 0xFF)) <= tolerance;
    }

    /**
     * Where inside an element the pixels near a colour are: {@code {minX, minY, maxX, maxY, count}}
     * in framebuffer pixels from the element's corner, or null when there are none.
     *
     * <p>{@link #countPixels}' answer to "how much" says nothing about "where", and a picture that
     * is the right size in the wrong place counts the same. Reads the frame back.
     */
    @Nullable
    public static int[] pixelBounds(UIElement element, int argb, int tolerance) {
        var bounds = com.lowdragmc.lowdraglib2.uitest.ElementBounds.of(element);
        try (var frame = com.lowdragmc.lowdraglib2.uitest.capture.FrameCapture.grab()) {
            var region = com.lowdragmc.lowdraglib2.uitest.capture.FrameCapture.crop(frame, bounds, 0f);
            if (region == null) {
                return null;
            }
            try (region) {
                int wantR = (argb >> 16) & 0xFF;
                int wantG = (argb >> 8) & 0xFF;
                int wantB = argb & 0xFF;
                int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = -1, maxY = -1, count = 0;
                for (int y = 0; y < region.getHeight(); y++) {
                    for (int x = 0; x < region.getWidth(); x++) {
                        int abgr = region.getPixelRGBA(x, y);   // NativeImage packs ABGR
                        if (Math.abs((abgr & 0xFF) - wantR) <= tolerance
                                && Math.abs(((abgr >> 8) & 0xFF) - wantG) <= tolerance
                                && Math.abs(((abgr >> 16) & 0xFF) - wantB) <= tolerance) {
                            minX = Math.min(minX, x);
                            minY = Math.min(minY, y);
                            maxX = Math.max(maxX, x);
                            maxY = Math.max(maxY, y);
                            count++;
                        }
                    }
                }
                return count == 0 ? null : new int[]{minX, minY, maxX, maxY, count};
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
        try (var frame = com.lowdragmc.lowdraglib2.uitest.capture.FrameCapture.grab()) {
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
        try (var frame = com.lowdragmc.lowdraglib2.uitest.capture.FrameCapture.grab()) {
            int wantR = (argb >> 16) & 0xFF;
            int wantG = (argb >> 8) & 0xFF;
            int wantB = argb & 0xFF;
            int count = 0;
            for (int y = 0; y < frame.getHeight(); y++) {
                for (int x = 0; x < frame.getWidth(); x++) {
                    int abgr = frame.getPixelRGBA(x, y);   // NativeImage packs ABGR
                    int r = abgr & 0xFF;
                    int g = (abgr >> 8) & 0xFF;
                    int b = (abgr >> 16) & 0xFF;
                    if (Math.abs(r - wantR) <= tolerance && Math.abs(g - wantG) <= tolerance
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
        var tab = container == null ? null : container.tabView.getTabContents().inverse().get(view);
        if (tab == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        collectTextOutsideButtons(tab, out);
        return out.toString();
    }

    /** The tab's title: its text, not its close button's. */
    private static void collectTextOutsideButtons(UIElement element, StringBuilder out) {
        if (element instanceof com.lowdragmc.lowdraglib2.gui.ui.elements.Button) {
            return;
        }
        if (element instanceof com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement text) {
            out.append(text.getText().getString());
        }
        for (UIElement child : element.getChildren()) {
            collectTextOutsideButtons(child, out);
        }
    }

    private static void collectText(UIElement element, StringBuilder out) {
        if (element instanceof com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement text) {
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
        List<String> cut = new java.util.ArrayList<>();
        java.util.ArrayDeque<UIElement> left = new java.util.ArrayDeque<>(box.getChildren());
        while (!left.isEmpty()) {
            UIElement element = left.pop();
            if (!element.isDisplayed() || element instanceof Menu<?, ?>) {
                continue;
            }
            left.addAll(element.getChildren());
            boolean oneLine = element instanceof TextElement text && text.getTextStyle().textWrap() != TextWrap.WRAP;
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

    public static List<String> menuLeaves(TestContext ctx) {
        List<String> said = new java.util.ArrayList<>();
        for (var ref : ctx.query().select(".__menu_leaf-node__").list()) {
            said.add(textOf(ref.element()));
        }
        return said;
    }

    /** What the open menu's submenu rows say — the branches {@link #hoverMenuBranch} opens. */
    public static List<String> menuBranches(TestContext ctx) {
        List<String> said = new java.util.ArrayList<>();
        for (var ref : ctx.query().select(".__menu_branch-node__").list()) {
            said.add(textOf(ref.element()));
        }
        return said;
    }

    /**
     * Presses one entry of a preview viewport's <b>View</b> menu — the button on the scene editor's
     * top bar, then the entry that says {@code option}.
     *
     * <p>⚠️ Two clicks, because the switches became a menu: a strip of them overlapped into an
     * unreadable smear on a 16-pixel header (see {@code PreviewOptionsMenu}). Pressing the button is
     * still pressing the real control — the menu is built from the same suppliers the entries write
     * back to, so an option changed elsewhere shows the truth when it opens.
     *
     * @param buttonId the button's selector, e.g. {@code "#es_montage_view_options"}
     */
    public static void pickViewOption(ScenarioBuilder s, String label, String buttonId, String option) {
        openViewOptions(s, label, buttonId);
        clickMenuLeaf(s, label, option);
        closeViewOptions(s, label + " :close", buttonId);
    }

    /** Opens the View menu and leaves it open — picking an entry does not close it. */
    public static void openViewOptions(ScenarioBuilder s, String label, String buttonId) {
        s.step(label + " :open", ctx -> {
            var bounds = ctx.el(buttonId).bounds();
            ctx.input().mouseDown(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
            ctx.input().mouseUp(bounds.centerX(), bounds.centerY(), Keys.MOUSE_LEFT);
        });
    }

    /**
     * Puts the View menu away by clicking the gap beside it on the bar it hangs from — which is how
     * an author closes it, since picking entries no longer does.
     *
     * <p>⚠️ The gap after the button, <b>not</b> the far end of the bar. The clip editor's header is
     * {@code … | View | spacer | Posed | Key | Reset}, so "four pixels in from the right edge" was
     * the Reset button: every close pressed it, and every one of them silently threw away whatever
     * pose was pending. It was harmless only because the steps around it happened to have none.
     *
     * <p>⚠️ Nor anywhere else on screen: the menu is drawn over the viewport, so a click aimed past
     * it lands on the menu itself.
     */
    public static void closeViewOptions(ScenarioBuilder s, String label, String buttonId) {
        s.step(label, ctx -> {
            UIElement button = ctx.query().select(buttonId).one().element();
            UIElement bar = button.getParent();
            ctx.require("the View button sits in a bar", bar != null);
            float right = button.getPositionX() + button.getSizeWidth();
            float x = -1f;
            // the layout spacer, if this bar has one — an element with no id, no handler and room to
            // spare, which is precisely "empty bar" (the clip editor's header is the one with a
            // spacer, between View and Posed/Key/Reset)
            float widest = 8f;
            float furthest = bar.getPositionX();
            for (UIElement sibling : bar.getChildren()) {
                furthest = Math.max(furthest, sibling.getPositionX() + sibling.getSizeWidth());
                if (sibling != button && sibling.getPositionX() >= right
                        && (sibling.getId() == null || sibling.getId().isEmpty())
                        && sibling.getSizeWidth() > widest) {
                    widest = sibling.getSizeWidth();
                    x = sibling.getPositionX() + sibling.getSizeWidth() / 2f;
                }
            }
            if (x < 0f) {
                // no spacer: the bar's own tail, past its last child (the montage editor's header)
                float end = bar.getPositionX() + bar.getSizeWidth();
                ctx.require("there is empty bar beside the View button to click", end - furthest > 6f);
                x = (furthest + end) / 2f;
            }
            float y = button.getPositionY() + button.getSizeHeight() / 2f;
            ctx.input().moveTo(x, y);
            ctx.input().mouseDown(x, y, Keys.MOUSE_LEFT);
            ctx.input().mouseUp(x, y, Keys.MOUSE_LEFT);
        });
    }

    /** The open menu's leaf whose text contains {@code text} — for looking at one rather than clicking it. */
    public static UIElement menuLeaf(TestContext ctx, String text) {
        for (var ref : ctx.query().select(".__menu_leaf-node__").list()) {
            if (textOf(ref.element()).contains(text)) {
                return ref.element();
            }
        }
        ctx.require("the open menu has an entry saying '" + text + "'", false);
        throw new IllegalStateException();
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
        float[] at = new float[2];
        s.step(label + " :aim", ctx -> {
            List<UIElement> hit = new java.util.ArrayList<>();
            List<String> said = new java.util.ArrayList<>();
            for (var ref : ctx.query().select(".__menu_leaf-node__").list()) {
                String entry = textOf(ref.element());
                said.add(entry);
                if (entry.contains(text)) {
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
            List<UIElement> hit = new java.util.ArrayList<>();
            List<String> said = new java.util.ArrayList<>();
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
            ctx.input().moveTo(element.getPositionX() + element.getSizeWidth() / 2f,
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

    /**
     * Press a button <b>inside one view</b>.
     *
     * <p>Two documents of a kind can be open at once and their controls carry the same ids in both,
     * so {@code #es_clip_save} resolves to two elements and a global selector cannot say which.
     * Through {@link #clickPointInside}, so a button laid out past the edge of the view fails here
     * rather than several steps later as "the thing that press would have caused never happened".
     */
    public static void pressIn(TestContext ctx, @Nullable UIElement root, String id) {
        ctx.require("there is a view to press " + id + " in", root != null);
        var found = descendantsWithIdPrefix(root, id);
        ctx.require("the view has a " + id + " button", !found.isEmpty());
        UIElement button = found.get(0);
        float[] point = clickPointInside(ctx, "the " + id + " button", button, root);
        ctx.input().mouseDown(point[0], point[1], Keys.MOUSE_LEFT);
        ctx.input().mouseUp(point[0], point[1], Keys.MOUSE_LEFT);
    }

    // ---- reading what was saved ----

    /**
     * A clip read straight off the file a Save wrote — the only assertion that says the <i>file</i>
     * carries something rather than that the document does.
     */
    @Nullable
    public static com.lowdragmc.entitystudio.core.clip.Clip readClip(File file) {
        try {
            var nbt = net.minecraft.nbt.NbtIo.read(file.toPath());
            if (nbt == null || !nbt.getString("type").equals(
                    com.lowdragmc.entitystudio.gui.editor.resource.ClipResource.INSTANCE.getName())) {
                return null;
            }
            return com.lowdragmc.entitystudio.runtime.asset.ClipCodec.read(nbt.getCompound("data"));
        } catch (Exception e) {
            return null;
        }
    }

    // ---- the in-world subject ----

    /** How many particles the client's engine holds — {@code ParticleEngine.countParticles} is a number as text. */
    public static int worldParticles(TestContext ctx) {
        String counted = ctx.mc().particleEngine.countParticles();
        String digits = counted.replaceAll("[^0-9]", "");
        return digits.isEmpty() ? 0 : Integer.parseInt(digits);
    }

    /**
     * Puts the camera three-quarters on to the subject, close, and does it <b>again before every
     * shot</b>.
     *
     * <p>Not tidiness. The subject walks, so a camera placed once at the start is looking at empty
     * grass by the third screenshot — and every check still passes, because they read the state
     * machine rather than the picture. One scenario shipped that way: three of five shots were
     * grass. {@code SwimScenario}'s own class comment records the same failure from before.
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
    public static void frameSubject(ScenarioBuilder s, double dx, double dy, double dz,
                                    float yaw, float pitch) {
        s.server("frame the subject", sc -> {
            for (var entity : sc.level().getEntities().getAll()) {
                if (entity instanceof StudioEntity studio) {
                    sc.player().connection.teleport(studio.getX() + dx, studio.getY() + dy,
                            studio.getZ() + dz, yaw, pitch);
                    return;
                }
            }
        });
    }

    /** The server's mover of the first {@link StudioEntity} that has one. */
    public static com.lowdragmc.entitystudio.runtime.movement.MovementComponent mover(
            com.lowdragmc.lowdraglib2.uitest.ServerContext sc) {
        for (var entity : sc.level().getEntities().getAll()) {
            if (entity instanceof StudioEntity) {
                var found = com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.mover(entity);
                if (found != null) {
                    return found;
                }
            }
        }
        throw new IllegalStateException("no studio_entity with a mover on the server");
    }

    /** The mover driving the local player, which is not the subject. */
    @Nullable
    public static com.lowdragmc.entitystudio.runtime.movement.MovementComponent playerMover(TestContext ctx) {
        var player = ctx.mc().player;
        return player == null
                ? null
                : com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.drivingMover(player);
    }

    /** The integrated server's copy of the player's animation component — the other side of every key. */
    @Nullable
    public static AnimationBlueprintComponent serverBlueprint(TestContext ctx) {
        var server = ctx.mc().getSingleplayerServer();
        var local = ctx.mc().player;
        var player = server == null || local == null ? null : server.getPlayerList().getPlayer(local.getUUID());
        return player == null ? null
                : com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.find(
                        player, AnimationBlueprintComponent.class);
    }
}
