package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigAsset;
import com.lowdragmc.entitystudio.core.controlrig.RigEvents;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigNodeKinds;
import com.lowdragmc.entitystudio.gui.editor.controlrig.ControlRigContainer;
import com.lowdragmc.entitystudio.gui.editor.controlrig.ControlRigDocument;
import com.lowdragmc.entitystudio.gui.editor.controlrig.ControlRigEditorView;
import com.lowdragmc.entitystudio.gui.editor.controlrig.graph.RigGraphNode;
import com.lowdragmc.entitystudio.gui.editor.example.CharacterExample;
import com.lowdragmc.entitystudio.gui.editor.example.SpiderExample;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ControlRigResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.asset.ControlRigCodec;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.test.DevAssets;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.itemlibrary.ItemLibraryItem;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.node.NodeElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ElementBounds;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * A rig made from nothing in the editor, the way an author makes a first one: a new rig asset, a model to try it on,
 * the model's bones brought in, a control added, three nodes put down from the graph's menu and joined so that a
 * bone goes where the control is. Then the control is moved in the viewport as a drag moves it, and the bone has to
 * have gone with it; and saved, the file is that rig.
 *
 * <p>The nodes are put down through the menu as an author does it (a right click, a search, a double click), which
 * is the only way to know the node library is in the menu at all. Joining them is the graph toolkit's own gesture
 * and is made in code.
 */
@LDLRegisterClient(
        name = "es_control_rig_new",
        group = "entitystudio_editor",
        registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ControlRigNewScenario implements UIScenario {

    private static final String NAME = "RigFromNothing";
    private static final RigElementKey BONE = RigElementKey.bone("leg_1_ik_L");
    private static final RigElementKey CONTROL = RigElementKey.control("Control");
    private static final String EDIT = "es.control_rig.edit.settings";

    @Override
    public void configure(ScenarioOptions options) {
        options.skipUnless(DevAssets.present(), DevAssets.MISSING);
        options.tags("entitystudio", "editor", "animation", "control_rig")
                .guiScale(2)
                .scenarioTimeoutMs(300_000)
                .settleAfterAssertions(false);
    }

    @Nullable
    private static ControlRigEditorView view(TestContext ctx) {
        for (var view : EsUiTest.editor(ctx).rootWindow.getAllViews()) {
            if (view instanceof ControlRigEditorView rig) {
                return rig;
            }
        }
        return null;
    }

    private static GraphView graphView(TestContext ctx) {
        return view(ctx).mainEditor().getCurrentView();
    }

    /** The nodes of the main graph that are of a kind and of what it is a node of. */
    private static List<NodeModel> nodes(TestContext ctx, String kind, String ref) {
        List<NodeModel> found = new ArrayList<>();
        for (var each : view(ctx).document().mainGraph().graphModel.getNodeModels()) {
            if (each instanceof NodeModel node
                    && each instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof RigGraphNode rig
                    && rig.kind().equals(kind)
                    && rig.ref().equals(ref)) {
                found.add(node);
            }
        }
        return found;
    }

    private static NodeModel node(TestContext ctx, String kind, String ref) {
        List<NodeModel> found = nodes(ctx, kind, ref);
        ctx.require("one " + kind + " " + ref + " in the graph, not " + found.size(), found.size() == 1);
        return found.getFirst();
    }

    /** The spider's source model, by the reference the library has it under. */
    private static String spider(TestContext ctx) {
        for (var entry : AssetLookup.listRefs(SourceModelResource.INSTANCE)) {
            if (entry.getValue().equals("spider")) {
                return entry.getKey();
            }
        }
        ctx.require("the library has the spider's source model", false);
        throw new IllegalStateException();
    }

    // ------------------------------------------------------------------------------------------- the node menu

    /** The drawn row of the node menu's entry titled {@code title}, or null while there is none. */
    @Nullable
    private static UIElement menuRow(TestContext ctx, String title) {
        for (var entry : graphView(ctx).itemLibrary.searchTree.getNodeUIs().entrySet()) {
            ItemLibraryItem item = entry.getKey().getKey();
            if (item != null && title.equals(item.getDisplayName().getString())) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static float[] centre(UIElement element) {
        ElementBounds bounds = ElementBounds.of(element);
        return new float[] {bounds.centerX(), bounds.centerY()};
    }

    /** A point of the canvas that no node and none of its floating panels covers; see {@code EventGraphScenario}. */
    private static float[] emptyCanvasPoint(TestContext ctx) {
        GraphView view = graphView(ctx);
        List<UIElement> covering = new ArrayList<>();
        collectNodes(view, covering);
        covering.add(view.blackboard);
        covering.add(view.inspector);
        covering.add(view.preview);
        for (float down = 0.15f; down <= 0.85f; down += 0.05f) {
            for (float across = 0.15f; across <= 0.85f; across += 0.05f) {
                float x = view.getPositionX() + view.getSizeWidth() * across;
                float y = view.getPositionY() + view.getSizeHeight() * down;
                boolean clear = true;
                for (UIElement element : covering) {
                    if (element == null || !element.isDisplayed()) {
                        continue;
                    }
                    ElementBounds bounds = ElementBounds.of(element);
                    if (x > bounds.x() - 10
                            && x < bounds.right() + 10
                            && y > bounds.y() - 10
                            && y < bounds.bottom() + 10) {
                        clear = false;
                        break;
                    }
                }
                if (clear) {
                    return new float[] {x, y};
                }
            }
        }
        ctx.require("some of the canvas is empty", false);
        throw new IllegalStateException();
    }

    private static void collectNodes(UIElement element, List<UIElement> out) {
        if (element instanceof NodeElement) {
            out.add(element);
        }
        for (UIElement child : element.getChildren()) {
            collectNodes(child, out);
        }
    }

    /** Puts a node down from the canvas's menu: a right click, Add Node, a search, a double click on what it found. */
    private static void place(ScenarioBuilder s, String search, String title, String kind, String ref) {
        EsUiTest.rightClickPoint(
                s, "right-click the empty canvas for " + title, ControlRigNewScenario::emptyCanvasPoint);
        EsUiTest.clickMenuLeaf(s, "Add Node, for " + title, "Add Node");
        s.waitUntil(
                        "the node menu is open for " + title,
                        ctx -> graphView(ctx).itemLibrary.getParent() != null)
                .type(search)
                .waitUntil("typing '" + search + "' finds " + title, ctx -> menuRow(ctx, title) != null);
        EsUiTest.doubleClick(s, "place " + title, ctx -> centre(menuRow(ctx, title)));
        s.waitUntil(
                "the menu closed and " + title + " is in the graph",
                ctx -> graphView(ctx).itemLibrary.getParent() == null
                        && nodes(ctx, kind, ref).size() == 1);
    }

    // ------------------------------------------------------------------------------------------------ the rig

    @Nullable
    private static Trs running(TestContext ctx, RigElementKey key) {
        ControlRig rig = view(ctx).preview().liveRig();
        RigHierarchy h = rig == null ? null : rig.hierarchy();
        var element = h == null ? null : h.findTransform(key);
        return element == null ? null : h.getGlobalTransform(element, new Trs());
    }

    @Override
    public void define(ScenarioBuilder s) {
        EsUiTest.openEditorWithProject(s);
        EsUiTest.reimportSources(s);
        s.timeoutMs(60_000).waitUntil("the library can see the spider", ctx -> SpiderExample.clipsReady());
        s.settleMs(1000).step("make a new rig, as the Resources panel's New does", ctx -> {
            String ref =
                    CharacterExample.writeAsset(ControlRigResource.INSTANCE, NAME, ControlRigContainer.newPayload());
            ctx.log("rig " + ref);
            EsUiTest.openByRef(ctx, ControlRigResource.INSTANCE, NAME);
        });
        s.timeoutMs(20_000).waitUntil("the rig editor is open", ctx -> view(ctx) != null);
        s.settleMs(1500).step("let it settle", ctx -> {});
        s.check("on a rig with nothing in it, nothing to say and nothing to save", ctx -> {
            ControlRigEditorView view = view(ctx);
            ControlRigDocument document = view.document();
            return document.asset().hierarchy().size() == 0
                    && document.variables().isEmpty()
                    && document.messages().isEmpty()
                    && view.preview().liveRig() == null
                    && !view.mainEditor().isDirty();
        });
        s.screenshot("01_new_rig");

        s.step("choose the spider to try it on, as the row in Rig Settings does", ctx -> view(ctx)
                .edit(EDIT, null, () -> view(ctx).document().setPreviewSubject(PreviewSubject.source(spider(ctx)))));
        s.timeoutMs(30_000)
                .waitUntil(
                        "the viewport runs the rig on the spider",
                        ctx -> view(ctx).preview().liveRig() != null);
        s.check("with the spider's bones, which are not yet the rig's own", ctx -> {
            ControlRigDocument document = view(ctx).document();
            return document.hierarchy().contains(BONE) && !document.isAuthored(BONE);
        });
        s.step(
                "bring the model's bones into the rig",
                ctx -> ctx.require(
                        "there is a model to take them from",
                        view(ctx).hierarchyPanel().importBonesFromPreview()));
        s.check("they are the rig's own now", ctx -> {
            ControlRigDocument document = view(ctx).document();
            ctx.log("bones " + document.asset().hierarchy().count(RigElementType.BONE));
            return document.isAuthored(BONE) && document.asset().hierarchy().count(RigElementType.BONE) > 10;
        });
        s.step(
                "add a control",
                ctx -> ctx.require(
                        "made", CONTROL.equals(view(ctx).hierarchyPanel().addElement(RigElementType.CONTROL, null))));
        s.timeoutMs(10_000).waitUntil("the viewport runs the rig with it", ctx -> running(ctx, CONTROL) != null);

        // ---- three nodes from the menu
        place(s, "forwards solve", "Forwards Solve", RigNodeKinds.EVENT, RigEvents.FORWARDS_SOLVE);
        place(s, "set transform", "Set Transform", RigNodeKinds.UNIT, "hierarchy.set_transform");
        place(s, "get transform", "Get Transform", RigNodeKinds.UNIT, "hierarchy.get_transform");
        s.settleMs(400).screenshot("02_three_nodes_placed");

        s.step("join them: the bone goes where the control is", ctx -> {
            ControlRigEditorView view = view(ctx);
            NodeModel event = node(ctx, RigNodeKinds.EVENT, RigEvents.FORWARDS_SOLVE);
            NodeModel set = node(ctx, RigNodeKinds.UNIT, "hierarchy.set_transform");
            NodeModel get = node(ctx, RigNodeKinds.UNIT, "hierarchy.get_transform");
            view.edit("es.control_rig.edit.element", null, () -> {
                CustomGraphModelImpl model =
                        (CustomGraphModelImpl) view.document().mainGraph().graphModel;
                GraphAuthoring.setInputConstant(get, "item", CONTROL);
                GraphAuthoring.setInputConstant(set, "item", BONE);
                GraphAuthoring.wire(model, event, RigNodeKinds.THEN, set, RigNodeKinds.EXECUTE);
                GraphAuthoring.wire(model, get, "transform", set, "transform");
            });
            graphView(ctx).rebuildGraphUI();
        });
        s.check("the rig compiles clean", ctx -> {
            ctx.log("messages " + view(ctx).document().messages());
            return view(ctx).document().messages().isEmpty()
                    && view(ctx).document().definition() != null;
        });
        s.timeoutMs(10_000).waitUntil("the viewport runs the rig as it now stands", ctx -> {
            ControlRig rig = view(ctx).preview().liveRig();
            return rig != null && rig.definition() == view(ctx).document().definition();
        });

        s.step("move the control, as a drag in the viewport does", ctx -> {
            ControlRig rig = view(ctx).preview().liveRig();
            Trs to = new Trs();
            to.translation.set(1.5f, 2f, 0.5f);
            rig.setControlGlobalTransform(rig.hierarchy().findControl(CONTROL.name()), to, null);
        });
        s.timeoutMs(5_000).waitUntil("the bone went where the control is", ctx -> {
            Trs bone = running(ctx, BONE);
            Trs control = running(ctx, CONTROL);
            return bone != null
                    && control != null
                    && control.translation.distance(1.5f, 2f, 0.5f) < 1e-3f
                    && bone.translation.distance(control.translation) < 1e-3f;
        });
        s.step("select the control, to see its handle on it", ctx -> view(ctx).selectElement(CONTROL, null));
        s.settleMs(600).step("let the frame draw", ctx -> {});
        s.screenshot("03_bone_follows_control");

        s.step("save", ctx -> view(ctx).mainEditor().notifySaved());
        s.settleMs(800).step("let the save land", ctx -> {});
        s.check("saved, the file is that rig: its bones, its control, its three nodes and their two wires", ctx -> {
            CompoundTag file = AssetLookup.findByRef(ControlRigResource.INSTANCE, NAME);
            ctx.require("the file is there", file != null);
            ControlRigAsset saved = ControlRigCodec.readAsset(file);
            ctx.log("saved " + saved.hierarchy().size() + " elements, "
                    + saved.graph().nodes().size() + " nodes, "
                    + saved.graph().links().size() + " wires");
            return !view(ctx).mainEditor().isDirty()
                    && saved.hierarchy().contains(CONTROL)
                    && saved.hierarchy().contains(BONE)
                    && saved.graph().nodes().size() == 3
                    && saved.graph().links().size() == 2
                    && saved.define().graphMessages().isEmpty();
        });
    }
}
