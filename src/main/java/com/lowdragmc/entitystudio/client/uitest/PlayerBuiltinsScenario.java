package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.ABPEditorView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.blendspace.BlendSpaceEditorView;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipEditorView;
import com.lowdragmc.entitystudio.gui.editor.importer.CacheResourceProvider;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendSpaceResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.RegisteredFolders;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.runtime.animation.EsVariableDefaults;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.material.ArmorSlot;
import com.lowdragmc.entitystudio.runtime.material.RuntimeMaterials;
import com.lowdragmc.entitystudio.runtime.player.PlayerBlendSpaces;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.player.PlayerSkinComponent;
import com.lowdragmc.entitystudio.runtime.player.VanillaPlayerAnimUpdate;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.simulation.SimulationMode;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.editor.resource.Resource;
import com.lowdragmc.lowdraglib2.editor.resource.ResourceInstance;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import com.lowdragmc.lowdraglib2.uitest.input.Keys;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The built-in player's assets as an author meets them (doc 71 §12): listed once, in each kind's registered folder, its blueprint
 * a graph the editor opens, and New › Prefab › Player starting a prefab as a copy of it.
 */
@LDLRegisterClient(
        name = "es_player_builtins",
        group = EsUiTest.EDITOR_GROUP,
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class PlayerBuiltinsScenario implements UIScenario {

    @Override
    public void configure(ScenarioOptions options) {
        options.tags("entitystudio", "editor", "player")
                .guiScale(2)
                .scenarioTimeoutMs(120_000)
                .settleAfterAssertions(false);
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditor(s);

        s.group("the player's assets are registered assets of their kinds", g -> g.check(
                        "its skeleton",
                        ctx -> AssetLookup.findByRef(SkeletonResource.INSTANCE, PlayerModelAssets.SKELETON) != null)
                .check(
                        "its meshes",
                        ctx -> AssetLookup.findByRef(MeshResource.INSTANCE, PlayerModelAssets.meshRef("body")) != null)
                .check(
                        "its clips, under the name a reference uses",
                        // find, not clips(): that decodes every clip, and a check below counts those never read
                        ctx -> AssetLookup.findByRef(ClipResource.INSTANCE, PlayerModelAssets.clipRef("idle"))
                                == PlayerModelAssets.INSTANCE.find(
                                        ESAssetKinds.CLIP, PlayerModelAssets.clipRef("idle")))
                .check(
                        "its blend spaces",
                        ctx -> AssetLookup.findByRef(
                                        BlendSpaceResource.INSTANCE,
                                        PlayerBlendSpaces.ref(PlayerBlendSpaces.LOCOMOTION))
                                != null)
                .check(
                        "its skin-layer material",
                        ctx -> AssetLookup.findByRef(MaterialResource.INSTANCE, PlayerModelAssets.LAYER_MATERIAL)
                                != null)
                .check("and its blueprint, a document with graphs that runs the vanilla player update", ctx -> {
                    CompoundTag tag =
                            AssetLookup.findByRef(AnimationBlueprintResource.INSTANCE, PlayerModelAssets.BLUEPRINT);
                    if (tag == null || !tag.contains(AnimationBlueprint.MAIN_TAG) || !tag.contains("ir")) {
                        ctx.log("blueprint tag: " + (tag == null ? "missing" : tag.getAllKeys()));
                        return false;
                    }
                    AnimationBlueprint document = AnimationBlueprintResource.INSTANCE.deserializeBlueprint(tag);
                    ctx.log("java updates " + document.javaUpdates() + ", "
                            + document.variables().size() + " variables");
                    return document.javaUpdates().equals(List.of(VanillaPlayerAnimUpdate.ID_STRING))
                            && document.variables().size() == VanillaPlayerAnimUpdate.VARIABLES.size();
                })
                .check("what a picked update writes keeps its name and type, and is not deleted", ctx -> {
                    AnimationBlueprint document = AnimationBlueprintResource.INSTANCE.deserializeBlueprint(
                            AssetLookup.findByRef(AnimationBlueprintResource.INSTANCE, PlayerModelAssets.BLUEPRINT));
                    var base = document.variable(VanillaPlayerAnimUpdate.BASE);
                    boolean held = base != null
                            && !document.canRename(base, "Renamed")
                            && !document.setVariableType(base, VarType.FLOAT)
                            && !document.setReplicated(base, true)
                            && !document.removeVariable(base);
                    // unpicked, it is an ordinary variable again
                    document.setJavaUpdates(List.of());
                    boolean freed = document.canRename(base, "Renamed") && document.removeVariable(base);
                    ctx.log("held " + held + ", freed " + freed);
                    return held && freed;
                })
                .check("one of the right name and the wrong type is not held, and is reported", ctx -> {
                    AnimationBlueprint document = new AnimationBlueprint();
                    var headYaw = document.addVariable(VarType.FLOAT);
                    document.renameVariable(headYaw, VanillaPlayerAnimUpdate.HEAD_YAW);
                    document.setJavaUpdates(List.of(VanillaPlayerAnimUpdate.ID_STRING));
                    ctx.log("wrong types " + document.wrongTypes().size());
                    return document.requiredBy(headYaw) == null
                            && document.wrongTypes().size() == 1
                            && document.setVariableType(headYaw, VarType.VECTOR)
                            && document.requiredBy(headYaw) != null
                            && document.wrongTypes().isEmpty();
                })
                .check("each listed once, in its kind's registered folder, the engine's materials beside it", ctx -> {
                    List<String> elsewhere = new ArrayList<>();
                    elsewhere.addAll(outsideRegistered(SkeletonResource.INSTANCE, ESAssetKinds.SKELETON));
                    elsewhere.addAll(outsideRegistered(MeshResource.INSTANCE, ESAssetKinds.MESH));
                    elsewhere.addAll(outsideRegistered(ClipResource.INSTANCE, ESAssetKinds.CLIP));
                    elsewhere.addAll(outsideRegistered(BlendSpaceResource.INSTANCE, ESAssetKinds.BLEND_SPACE));
                    elsewhere.addAll(outsideRegistered(MaterialResource.INSTANCE, ESAssetKinds.MATERIAL));
                    elsewhere.addAll(outsideRegistered(AnimationBlueprintResource.INSTANCE, ESAssetKinds.BLUEPRINT));
                    boolean clips = registeredNames(ClipResource.INSTANCE)
                            .containsAll(PlayerModelAssets.INSTANCE.refs(ESAssetKinds.CLIP));
                    boolean kept = AssetLookup.findByRef(MaterialResource.INSTANCE, MaterialData.PLAYER) != null
                            && AssetLookup.findByRef(
                                            MaterialResource.INSTANCE, RuntimeMaterials.ARMOR.get(ArmorSlot.HEAD))
                                    != null;
                    ctx.log("listed elsewhere " + elsewhere + ", clips registered " + clips + ", kept " + kept);
                    return elsewhere.isEmpty()
                            && clips
                            && registeredNames(AnimationBlueprintResource.INSTANCE)
                                    .contains(PlayerModelAssets.BLUEPRINT)
                            && kept;
                })
                .check("listing a clip does not decode it: most were never read", ctx -> {
                    int unread = 0;
                    for (var entry : AssetLookup.listResourceEntries(ClipResource.INSTANCE)) {
                        if (entry.provider() instanceof RegisteredFolders.Folder<?>
                                && entry.getResourceName().startsWith(PlayerModelAssets.PREFIX)
                                && entry.provider().getLoadedResource(entry.path()) == null) {
                            unread++;
                        }
                    }
                    ctx.log("unread player clips " + unread);
                    return unread
                            > PlayerModelAssets.INSTANCE.refs(ESAssetKinds.CLIP).size() / 2;
                })
                .check("picking it again declares what is missing, at the defaults it gives", ctx -> {
                    AnimationBlueprint document = new AnimationBlueprint();
                    document.setJavaUpdates(
                            List.of(VanillaPlayerAnimUpdate.ID_STRING, VanillaPlayerAnimUpdate.ID_STRING));
                    var rate = document.variable(VanillaPlayerAnimUpdate.RATE);
                    return document.javaUpdates().size() == 1
                            && document.variables().size() == VanillaPlayerAnimUpdate.VARIABLES.size()
                            && rate != null
                            && EsVariableDefaults.read(rate, VarType.FLOAT)[0] == 1f;
                }));

        s.step("open the built-in blueprint", ctx -> openBuiltIn(ctx, AnimationBlueprintResource.INSTANCE, "es_player"))
                .timeoutMs(10_000)
                .waitUntil("it previews the player", ctx -> {
                    ABPEditorView view = view(ctx, ABPEditorView.class);
                    var driver = view == null ? null : view.previewPanel().driver();
                    return driver != null && driver.instance() != null;
                })
                .check("read only", ctx -> !view(ctx, ABPEditorView.class).isWritable())
                .settleMs(600)
                .screenshot("03_builtin_blueprint");
        s.step(
                        "open the built-in locomotion blend space",
                        ctx -> openBuiltIn(
                                ctx, BlendSpaceResource.INSTANCE, PlayerBlendSpaces.ref(PlayerBlendSpaces.LOCOMOTION)))
                .timeoutMs(10_000)
                .waitUntil("it opens", ctx -> view(ctx, BlendSpaceEditorView.class) != null)
                .check("on the player", ctx -> view(ctx, BlendSpaceEditorView.class)
                        .document()
                        .previewSubject()
                        .equals(PreviewSubject.prefab(PlayerPrefab.ID_STRING)))
                .settleMs(600)
                .screenshot("04_builtin_blend_space");
        s.step(
                        "open a built-in clip",
                        ctx -> openBuiltIn(ctx, ClipResource.INSTANCE, PlayerModelAssets.clipRef("sprint_forward")))
                .timeoutMs(10_000)
                .waitUntil("it opens", ctx -> view(ctx, ClipEditorView.class) != null)
                .check("on the player", ctx -> {
                    var subject = view(ctx, ClipEditorView.class).state().previewSubject();
                    ctx.log("clip previews on " + subject);
                    return subject.equals(PreviewSubject.prefab(PlayerPrefab.ID_STRING));
                })
                .settleMs(600)
                .screenshot("05_builtin_clip");
        s.timeoutMs(10_000)
                .waitUntil(
                        "the clip's preview built",
                        ctx -> view(ctx, ClipEditorView.class).preview().previewRoot() != null)
                .step(
                        "note its tree",
                        ctx -> ctx.put(
                                CLIP_TREE,
                                view(ctx, ClipEditorView.class)
                                        .preview()
                                        .previewRoot()
                                        .tree()));
        EsUiTest.clickPoint(
                s,
                "close the clip with the × on its tab",
                ctx -> EsUiTest.closeOnTab(ctx, view(ctx, ClipEditorView.class)));
        s.timeoutMs(5_000)
                .waitUntil(
                        "closed, its preview tree destroyed",
                        ctx -> view(ctx, ClipEditorView.class) == null
                                && ctx.<PrefabInstance>get(CLIP_TREE).isDestroyed());

        s.step("open the File menu", ctx -> {
            String file = Component.translatable("editor.file").getString();
            List<UIElement> hit = new ArrayList<>();
            for (var ref : ctx.query().type(TextElement.class).withText(file).list()) {
                hit.add(ref.element());
            }
            ctx.require("one File tab", hit.size() == 1);
            UIElement tab = hit.get(0);
            float x = tab.getPositionX() + tab.getSizeWidth() / 2f;
            float y = tab.getPositionY() + tab.getSizeHeight() / 2f;
            ctx.input().mouseDown(x, y, Keys.MOUSE_LEFT);
            ctx.input().mouseUp(x, y, Keys.MOUSE_LEFT);
        });
        s.settleMs(200);
        EsUiTest.hoverMenuBranch(
                s,
                "open New",
                Component.translatable("ldlib.gui.editor.menu.new").getString());
        s.settleMs(200);
        EsUiTest.hoverMenuBranch(
                s,
                "open Prefab",
                Component.translatable(ESPrefabProject.TYPE.name).getString());
        s.settleMs(200).screenshot("01_new_prefab_menu");
        EsUiTest.clickMenuLeaf(
                s,
                "start from the player",
                Component.translatable("es.prefab.new.player").getString());

        s.settleMs(400)
                .waitUntil(
                        "a prefab is open",
                        ctx -> ESEditor.current() != null && ESEditor.current().prefabRoot() != null)
                .check(
                        "unsaved, a copy rather than the built-in",
                        ctx -> ESEditor.current().prefabId() == null)
                .check("with the player's tree: its blueprint and skin settings on the root", ctx -> {
                    ESObject root = ESEditor.current().prefabRoot();
                    AnimationBlueprintComponent animator = root.getComponent(AnimationBlueprintComponent.class);
                    ctx.log("root " + root.name() + ", blueprint "
                            + (animator == null ? "none" : animator.blueprintRef()));
                    return animator != null
                            && PlayerModelAssets.BLUEPRINT.equals(animator.blueprintRef())
                            && root.getComponent(PlayerSkinComponent.class) != null;
                })
                .check(
                        "worn as a skin, so Play as Player shows one player",
                        ctx -> ESEditor.current().prefabRoot().wornAs() == ESMountFlags.SKIN)
                .step("play it as the player, the Game view in front", ctx -> {
                    EsUiTest.editor(ctx).simulation.pickMode(SimulationMode.PLAY);
                    // the simulation's controls are the Game view's bar, behind the Scene tab when a prefab opens
                    var game = EsUiTest.editor(ctx).gameView;
                    if (game.getViewContainer() != null) {
                        game.getViewContainer().selectView(game);
                    }
                })
                .settleMs(300)
                .check("the run's Worn As is offered, following the prefab", ctx -> {
                    var picker =
                            ctx.query().withId("es_simulation_worn_as").one().element();
                    return picker.isDisplayed()
                            && EsUiTest.editor(ctx).simulation.wornAs() == ESObject.WORN_AS_AUTO;
                })
                .settleMs(800)
                .screenshot("02_player_template");

        // a document with no file yet has nowhere to remember the pick by: the controls' next refresh must not put it
        // back to "as the prefab says"
        s.step("pick Replace for the run's Worn As", ctx -> wornAsPicker(ctx).setValue(ESMountFlags.REPLACE, true))
                .ticks(5)
                .check("the drop-down and the run still say Replace, the prefab still unsaved", ctx -> {
                    Integer shown = wornAsPicker(ctx).getValue();
                    int run = EsUiTest.editor(ctx).simulation.wornAs();
                    ctx.log("shown " + shown + ", run " + run);
                    return ESEditor.current().prefabId() == null
                            && Integer.valueOf(ESMountFlags.REPLACE).equals(shown)
                            && run == ESMountFlags.REPLACE;
                })
                .step("back to as the prefab says", ctx -> wornAsPicker(ctx).setValue(ESObject.WORN_AS_AUTO, true));

        // Player Skin's Auto Detect, on the template's lists emptied as an author's own model would come
        s.step("select the template's root, its lists emptied", ctx -> {
                    ESEditor editor = ESEditor.current();
                    PlayerSkinComponent skin = editor.prefabRoot().getComponent(PlayerSkinComponent.class);
                    ctx.put(SKIN_BY_HAND, skinLists(skin));
                    for (List<?> list : skinListsOf(skin)) {
                        list.clear();
                    }
                    // the History begun again from here, as opening such a model would: its "Open" entry is a
                    // snapshot of the document, which otherwise still holds the lists filled by hand
                    editor.historyView.clearHistory();
                    editor.historyView.recordSerializableObject(
                            Component.translatable("editor.open"), editor.getCurrentProject());
                    editor.prefabSession().select(editor.prefabRoot());
                })
                .settleMs(300)
                .step("open the Player Skin component", ctx -> unfold(skinGroup(ctx)))
                .settleMs(300)
                .waitUntil("its Auto Detect shows", ctx -> ctx.query()
                        .withId("es_player_skin_detect")
                        .one()
                        .element()
                        .isDisplayed())
                // the open component runs below the Inspector's fold, where a click lands on nothing
                .step(
                        "scroll the Inspector to it",
                        ctx -> reveal(ctx.query()
                                .withId("es_player_skin_detect")
                                .one()
                                .element()))
                .settleMs(300)
                .screenshot("03_player_skin_inspector")
                .step(
                        "press Auto Detect",
                        ctx -> clickCenter(
                                ctx,
                                ctx.query()
                                        .withId("es_player_skin_detect")
                                        .one()
                                        .element()))
                .waitUntil("the lists are what the template had by hand", ctx -> {
                    var now = skinLists(skin(ctx));
                    ctx.log("detected " + now);
                    return now.equals(ctx.get(SKIN_BY_HAND));
                })
                .step("undo it", ctx -> EsUiTest.editor(ctx).historyView.undo())
                .waitUntil("the lists are empty again", ctx -> skinLists(skin(ctx)).values().stream()
                        .allMatch(List::isEmpty))
                .step("redo it", ctx -> EsUiTest.editor(ctx).historyView.redo())
                .waitUntil("and back", ctx -> skinLists(skin(ctx)).equals(ctx.get(SKIN_BY_HAND)));

        s.step(
                        "scroll the Inspector to Add Component",
                        ctx -> reveal(
                                ctx.query().withId("es_add_component").one().element()))
                .settleMs(300)
                .step(
                        "Add Component",
                        ctx -> clickCenter(
                                ctx,
                                ctx.query().withId("es_add_component").one().element()))
                .waitUntil("the picker open", ctx -> !ctx.query()
                        .withId("es_add_component_search")
                        .list()
                        .isEmpty())
                .typeInto("#es_add_component_search", "spring")
                .waitUntil(
                        "Spring Arm found",
                        ctx -> !ctx.query().withId("es_found_spring_arm").list().isEmpty())
                .step(
                        "pick it out, once",
                        ctx -> clickCenter(
                                ctx,
                                ctx.query().withId("es_found_spring_arm").one().element()))
                .waitUntil("its description shows, its summary first", ctx -> {
                    String summary = Component.translatable("es.component.spring_arm.tooltip")
                            .getString();
                    var shown = ctx.query()
                            .type(TextElement.class)
                            .withText(summary)
                            .list();
                    return !shown.isEmpty() && shown.get(0).element().isDisplayed();
                })
                .settleMs(300)
                .screenshot("04_add_component_description")
                .key(org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE, 0)
                .settleMs(200);
    }

    private static final String SKIN_BY_HAND = "es.player_builtins.skin_by_hand";
    private static final String CLIP_TREE = "es.player_builtins.clip_tree";

    @SuppressWarnings("unchecked")
    private static Selector<Integer> wornAsPicker(TestContext ctx) {
        return (Selector<Integer>)
                ctx.query().withId("es_simulation_worn_as").one().element();
    }

    private static PlayerSkinComponent skin(TestContext ctx) {
        return ESEditor.current().prefabRoot().getComponent(PlayerSkinComponent.class);
    }

    private static List<List<?>> skinListsOf(PlayerSkinComponent skin) {
        List<List<?>> out = new ArrayList<>(List.of(skin.skin(), skin.wideArms(), skin.slimArms()));
        for (var part : net.minecraft.world.entity.player.PlayerModelPart.values()) {
            if (part != net.minecraft.world.entity.player.PlayerModelPart.CAPE) {
                out.add(skin.part(part));
            }
        }
        return out;
    }

    /** Each list as the names of what it holds, in order of the lists. */
    private static java.util.Map<Integer, List<String>> skinLists(PlayerSkinComponent skin) {
        java.util.Map<Integer, List<String>> out = new java.util.LinkedHashMap<>();
        ESObject root = ESEditor.current().prefabRoot();
        List<List<?>> lists = skinListsOf(skin);
        for (int i = 0; i < lists.size(); i++) {
            List<String> names = new ArrayList<>();
            for (Object ref : lists.get(i)) {
                ESObject object = ((com.lowdragmc.entitystudio.runtime.prefab.ESObjectRef) ref).resolve(root);
                names.add(object == null ? "?" : object.name());
            }
            names.sort(null);
            out.put(i, names);
        }
        return out;
    }

    /** The Inspector's group for the Player Skin component: the one its icon is in. */
    private static com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup skinGroup(TestContext ctx) {
        UIElement at = ctx.query().withId("es_component_icon_player_skin").one().element();
        while (at != null && !(at instanceof com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup)) {
            at = at.getParent();
        }
        return (com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup) at;
    }

    private static void unfold(com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup group) {
        if (group != null && group.isCollapse()) {
            group.setCollapse(false);
        }
    }

    private static void reveal(UIElement target) {
        for (UIElement at = target.getParent(); at != null; at = at.getParent()) {
            if (at instanceof ScrollerView scroller) {
                scroller.scrollToChild(target);
                return;
            }
        }
    }

    private static void clickCenter(TestContext ctx, UIElement element) {
        float x = element.getPositionX() + element.getSizeWidth() / 2f;
        float y = element.getPositionY() + element.getSizeHeight() / 2f;
        ctx.input().moveTo(x, y);
        ctx.input().mouseDown(x, y, Keys.MOUSE_LEFT);
        ctx.input().mouseUp(x, y, Keys.MOUSE_LEFT);
    }

    /**
     * Where {@code kind}'s player assets are listed in {@code resource} other than its registered folder. A model the
     * project imported may be of the same name, and is another asset.
     */
    private static List<String> outsideRegistered(Resource<?> resource, ESAssetKind<?> kind) {
        List<String> names = kind == ESAssetKinds.BLUEPRINT
                ? List.of(PlayerModelAssets.BLUEPRINT)
                : PlayerModelAssets.INSTANCE.refs(kind);
        List<String> found = new ArrayList<>();
        for (var entry : AssetLookup.listResourceEntries(resource)) {
            boolean registered = entry.provider() instanceof RegisteredFolders.Folder<?>;
            boolean imported = entry.provider() instanceof CacheResourceProvider<?>;
            if (!registered && !imported && names.contains(entry.getResourceName())) {
                found.add(entry.provider().getName() + "/" + entry.getResourceName());
            }
        }
        return found;
    }

    /** The names in {@code resource}'s registered folder. */
    private static List<String> registeredNames(Resource<?> resource) {
        List<String> names = new ArrayList<>();
        for (var entry : AssetLookup.listResourceEntries(resource)) {
            if (entry.provider() instanceof RegisteredFolders.Folder<?>) {
                names.add(entry.getResourceName());
            }
        }
        return names;
    }

    /** Opens a built-in as a double-click on its tile does: its own provider's container, its edit action. */
    private static <T> void openBuiltIn(TestContext ctx, Resource<T> resource, String name) {
        ResourceInstance<T> instance = resource.getResourceInstance();
        for (var providers : instance.getBuiltinProviders().values()) {
            for (IResourceProvider<T> provider : providers) {
                for (var entry : provider) {
                    if (name.equals(provider.getResourceName(entry.getKey()))) {
                        var container = resource.createResourceProviderContainer(provider);
                        container.setEditor(EsUiTest.editor(ctx));
                        container.editResource(entry.getKey());
                        return;
                    }
                }
            }
        }
        throw new IllegalStateException("no built-in " + resource.getName() + " called " + name);
    }

    @Nullable
    private static <V extends View> V view(TestContext ctx, Class<V> type) {
        for (View view : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (type.isInstance(view)) {
                return type.cast(view);
            }
        }
        return null;
    }
}
