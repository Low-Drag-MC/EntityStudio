package com.lowdragmc.entitystudio.gui.editor.controlrig.graph;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigNodeShape;
import com.lowdragmc.entitystudio.gui.editor.controlrig.ControlRigEditorView;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Toggle;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.DockSlot;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphPanel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.ModelElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.command.NodeCommands;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.Model;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import dev.vfyjxf.taffy.style.TaffyDisplay;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * The canvas of a rig graph: the editor's own, with the rig's nodes in its Add Node menu ({@link RigNodeLibrary}),
 * a mark on every node the rig's last compiling had something to say about, and the rig's run drawn on its nodes
 * while the rig is running ({@link RigGraphRun}): which ran, how long each took, where it is stopped, the values
 * being watched.
 *
 * <p>No variables panel of its own at any level: the rig's variables are the rig's, listed once beside its
 * elements, as an Animation Blueprint's are.
 */
public class RigGraphView extends GraphView {

    public static final String RESUME_ID = "es_rig_debug_resume";
    public static final String STEP_ID = "es_rig_debug_step";
    public static final String TIMES_ID = "es_rig_debug_times";

    /** What the menu's entries for the rig's own variables and functions were last made for. */
    @Nullable
    private Object ownEntries;

    // Made by initHeaders, which the constructor above this one's calls: no initialisers, which would run after it
    // and put them back to nothing.
    private Button resumeButton;
    private Button stepButton;
    private Toggle timesToggle;

    @Override
    protected void initPanels() {
        var inspectorPanel = new GraphPanel(this, inspector);
        var previewPanel = new GraphPanel(this, preview);
        getPanelLayer().addChildren(inspectorPanel, previewPanel);
        dockManager.register(inspectorPanel, DockSlot.TOP_RIGHT);
        dockManager.register(previewPanel, DockSlot.BOTTOM_RIGHT);
    }

    /**
     * The bar's own buttons, and after them the run's: whether each node's time is shown, and, while the rig is
     * being stopped somewhere, going on by a node and letting it run again. On every graph's bar, since the rig is
     * stopped whichever of its graphs is being looked at.
     */
    @Override
    protected void initHeaders() {
        super.initHeaders();
        UIElement left =
                header.select(".__node-graph-view_header-left__").findFirst().orElse(null);
        if (left == null) {
            return;
        }
        timesToggle = new Toggle();
        timesToggle
                .setText("es.control_rig.debug.times")
                .setOn(false, false)
                .setOnToggleChanged(on -> {
                    RigGraphRun run = run();
                    if (run != null) {
                        run.setShowsTimes(on);
                    }
                })
                .setId(TIMES_ID);
        // as wide as its word is in the language being read: the stock label takes what its row has left, and in
        // this row that is nothing
        timesToggle.toggleLabel(label -> {
            label.textStyle(style -> style.adaptiveWidth(true));
            label.layout(l -> l.flexGrow(0).flexShrink(0).marginRight(2));
            // the word is the switch too: on a bar this crowded the box alone is a small thing to hit
            label.addEventListener(UIEvents.MOUSE_DOWN, e -> {
                if (e.button == 0) {
                    timesToggle.setOn(!timesToggle.isOn(), true);
                }
            });
        });
        Style.defaultPipeline(
                timesToggle.getLayout(), l -> l.heightPercent(100).marginLeft(6).flexShrink(0));
        Style.defaultPipeline(
                timesToggle.getStyle(), s -> s.tooltips(Component.translatable("es.control_rig.debug.times.tips")));
        resumeButton = new Button();
        resumeButton.setText("es.control_rig.debug.resume").setOnClick(e -> {
            RigGraphRun run = run();
            if (run != null) {
                run.resume();
            }
        });
        resumeButton.setId(RESUME_ID);
        Style.defaultPipeline(resumeButton.getLayout(), l -> l.marginLeft(4).flexShrink(0));
        Style.defaultPipeline(
                resumeButton.getStyle(), s -> s.tooltips(Component.translatable("es.control_rig.debug.resume.tips")));
        stepButton = new Button();
        stepButton.setText("es.control_rig.debug.step").setOnClick(e -> {
            RigGraphRun run = run();
            if (run != null) {
                run.stepForwards();
            }
        });
        stepButton.setId(STEP_ID);
        Style.defaultPipeline(stepButton.getLayout(), l -> l.flexShrink(0));
        Style.defaultPipeline(
                stepButton.getStyle(), s -> s.tooltips(Component.translatable("es.control_rig.debug.step.tips")));
        left.addChildren(timesToggle, resumeButton, stepButton);
        showRunButtons(false, false);
    }

    private void showRunButtons(boolean stopping, boolean halted) {
        if (resumeButton == null || stepButton == null) {
            return;
        }
        resumeButton.setDisplay(stopping ? TaffyDisplay.FLEX : TaffyDisplay.NONE);
        stepButton.setDisplay(stopping ? TaffyDisplay.FLEX : TaffyDisplay.NONE);
        // a step goes on from where the rig stopped: there is none to take on a frame that did not get there
        stepButton.setActive(halted);
    }

    @Override
    public GraphView loadGraph(@Nullable Graph graph) {
        super.loadGraph(graph);
        // after the load: the menu is built again for each graph loaded
        if (graph instanceof RigEditorGraph rig) {
            RigNodeLibrary.addTo(itemLibrary, rig);
            ownEntries = RigNodeLibrary.ownEntries(rig);
        }
        return this;
    }

    /**
     * The menu's entries for the rig's own variables and functions are made when the graph is loaded, and the menu
     * is not made again when it is opened: they are kept in step here, whenever the rig has other variables or
     * functions than the menu was last made for.
     */
    @Override
    public void screenTick() {
        super.screenTick();
        if (getGraph() instanceof RigEditorGraph rig) {
            Object now = RigNodeLibrary.ownEntries(rig);
            if (!now.equals(ownEntries)) {
                ownEntries = now;
                RigNodeLibrary.refresh(itemLibrary, rig);
            }
        }
        // the bar says what is so: the same run is driven from every graph's bar and from the nodes' menu
        RigGraphRun run = run();
        boolean shown = run != null && run.isShown();
        showRunButtons(shown && run.isStopping(), shown && run.isHalted());
        if (timesToggle != null) {
            timesToggle.setDisplay(run != null ? TaffyDisplay.FLEX : TaffyDisplay.NONE);
            if (run != null && timesToggle.getValue() != run.showsTimes()) {
                timesToggle.setOn(run.showsTimes(), false);
            }
        }
        describeSelected();
    }

    /**
     * The node last said of in the Details pane, and the pins it then had a value to type on with their types, so that
     * it is said of once and not every tick, and again when a wire comes or goes or a pin changes type.
     */
    @Nullable
    private Object described;

    /**
     * The node object last said of: the graph is drawn again with other node objects (an undo, a redo), and rows made
     * for the old ones write to nothing.
     */
    @Nullable
    private RigGraphNode describedNode;

    /**
     * The one node selected says what it does in the editor's Details pane, as an element selected there says what
     * it is, with a row for each value typed on it: a node's title is a word or two, and what it does and what each
     * pin is for is what somebody who has not met it needs to read. When it is not selected any more, or is gone, what
     * the pane says of it goes too.
     */
    private void describeSelected() {
        AbstractNodeModel node = soleSelected();
        RigGraphNode rig =
                node != null && ((ICustomNodeModel) node).getNode() instanceof RigGraphNode selected ? selected : null;
        if (rig == null) {
            RigGraphNode was = describedNode;
            described = null;
            describedNode = null;
            ControlRigEditorView editor = was == null ? null : getFirstAncestorOfType(ControlRigEditorView.class);
            if (editor != null) {
                editor.undescribe(was);
            }
            return;
        }
        Object now = List.of(node.getUid(), rig.detailsKey());
        RigGraphNode was = describedNode;
        if (rig == was && now.equals(described)) {
            return;
        }
        described = now;
        describedNode = rig;
        ControlRigEditorView editor = getFirstAncestorOfType(ControlRigEditorView.class);
        if (editor == null) {
            return;
        }
        if (was != null
                && was != rig
                && was.getNodeModel() != null
                && node.getUid().equals(was.getNodeModel().getUid())) {
            // the same node drawn again (an undo, a redo): not a choice of the author's, so not one that takes the pane
            editor.redrawn(was, rig, this);
        } else {
            editor.describe(rig, this);
        }
    }

    /**
     * Says the selected node again on the next tick: the Details pane let go of it to be made anew ({@code
     * ControlRigEditorView.onRestored}).
     */
    public void describeAgain() {
        described = null;
        describedNode = null;
    }

    /**
     * Drawn again from the graph as it now is (an undo, a redo, the rig put back), with what was selected selected
     * again where it is still there: the drawing is new, the selection is the author's.
     */
    @Override
    public void rebuildGraphUI() {
        List<UUID> wasSelected = new ArrayList<>();
        for (Object selected : getSelected()) {
            if (selected instanceof Model model) {
                wasSelected.add(model.getUid());
            }
        }
        super.rebuildGraphUI();
        if (wasSelected.isEmpty() || getGraph() == null) {
            return;
        }
        batchSelection(() -> {
            for (UUID uid : wasSelected) {
                Model model = getGraph().graphModel.getModel(uid);
                if (model != null) {
                    addSelected(model);
                }
            }
        });
    }

    /** The one node of the rig's selected, or null for none or several. */
    @Nullable
    public AbstractNodeModel soleSelected() {
        AbstractNodeModel sole = null;
        for (Object selected : getSelected()) {
            if (selected instanceof AbstractNodeModel node
                    && node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof RigGraphNode) {
                if (sole != null) {
                    return null;
                }
                sole = node;
            }
        }
        return sole;
    }

    /** The rig's run, when this graph belongs to a rig that something is running. */
    @Nullable
    public RigGraphRun run() {
        return getGraph() instanceof RigEditorGraph graph ? graph.host().run() : null;
    }

    /**
     * A node is drawn with what there is to say of it over it ({@link NodeMark}): a texture over the node rather
     * than something added to it, since a node's own parts are made again whenever it changes shape. An execution
     * wire shows whether execution went along it ({@link RigWireElement}); the framework makes every wire a plain
     * one, so the element is put in its place here, as an Animation Blueprint's pose wires are.
     */
    @Override
    public ModelElement createAndAddModelElement(@Nullable Model model) {
        if (model instanceof WireModel wire) {
            ModelElement existing = getModelElements().get(model);
            if (existing != null) {
                return existing;
            }
            RigWireElement element = new RigWireElement(wire, this::run);
            if (addElement(element)) {
                element.doCompleteUpdate();
            }
            return element;
        }
        ModelElement element = super.createAndAddModelElement(model);
        if (element != null && model instanceof AbstractNodeModel node) {
            element.style(style -> style.overlayTexture(new NodeMark(node)));
        }
        return element;
    }

    @Nullable
    private RigGraphHost.NodeMessage messageOf(UUID node) {
        return getGraph() instanceof RigEditorGraph graph ? graph.host().messageOf(node) : null;
    }

    // --------------------------------------------------------------------------------------------------- drops

    /**
     * Something of the rig let go over the canvas makes the node for it where it was let go ({@link RigDropNodes}):
     * a function, the node that calls it; a variable or an element, one of a short menu of nodes that read or
     * write it. Put down by the canvas's own command, so Undo takes it back as it does a node from the menu.
     */
    @Override
    protected void onGraphViewDragPerform(UIEvent event) {
        super.onGraphViewDragPerform(event);
        if (isReadOnly()
                || !(getGraph() instanceof RigEditorGraph graph)
                || !graphView.isMouseOverContent(event.x, event.y)) {
            return;
        }
        Object payload = event.dragHandler.getDraggingObject();
        Vector2f at = snapPosition(getContentViewContainer().worldToLocalLayoutOffset(new Vector2f(event.x, event.y)));
        List<RigDropNodes.Offer> offers;
        if (payload instanceof RigDropNodes.DraggedFunction function) {
            // a function may not reach itself: its own node has no place in its own graph
            if (!function.name().equals(graph.function())) {
                place(RigDropNodes.forFunction(function.name()), at);
            }
            return;
        } else if (payload instanceof RigDropNodes.DraggedVariable variable) {
            offers = RigDropNodes.forVariable(variable.name());
        } else if (payload instanceof RigElementKey key) {
            offers = RigDropNodes.forElement(key, graph.host().hierarchy());
        } else {
            return;
        }
        if (offers.isEmpty()) {
            return;
        }
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        for (RigDropNodes.Offer offer : offers) {
            menu.leaf(offer.label(), () -> place(offer, at));
        }
        Editor editor = getFirstAncestorOfType(Editor.class);
        if (editor != null) {
            editor.openMenu(event.x, event.y, menu);
        }
    }

    private void place(RigDropNodes.Offer offer, Vector2f at) {
        dispatchCommand(new NodeCommands.CreateNodeCommand().onGraph(RigNodeLibrary.itemFor(offer), at, null));
    }

    // ---------------------------------------------------------------------------------------------------- menu

    /**
     * The canvas's own menu, and under it what the run offers: stopping at the node clicked, watching one of its
     * values, and going on. Offered in a graph that cannot be edited too: looking at a rig run changes nothing of
     * it.
     */
    @Override
    protected TreeBuilder.Menu createMenu(float mouseX, float mouseY) {
        TreeBuilder.Menu menu = super.createMenu(mouseX, mouseY);
        RigGraphRun run = run();
        if (run == null || !run.isShown()) {
            return menu;
        }
        List<AbstractNodeModel> nodes = new ArrayList<>();
        for (Object selected : getSelected()) {
            if (selected instanceof AbstractNodeModel node
                    && node instanceof ICustomNodeModel custom
                    && custom.getNode() instanceof RigGraphNode) {
                nodes.add(node);
            }
        }
        boolean lined = menu.isEmpty();
        if (nodes.size() == 1) {
            AbstractNodeModel node = nodes.get(0);
            UUID uid = node.getUid();
            if (run.canRunTo(uid)) {
                lined = line(menu, lined);
                menu.leaf(Icons.PLAY, Component.translatable("es.control_rig.debug.run_to_here"), () -> run.runTo(uid));
            }
            List<RigNodeShape.Pin> outputs = new ArrayList<>();
            RigGraphNode rigNode = (RigGraphNode) ((ICustomNodeModel) node).getNode();
            for (RigNodeShape.Pin pin : rigNode.shape()) {
                if (!pin.input() && !pin.isExecution()) {
                    outputs.add(pin);
                }
            }
            if (!outputs.isEmpty()) {
                lined = line(menu, lined);
                menu.branch(Component.translatable("es.control_rig.debug.watch"), sub -> {
                    for (RigNodeShape.Pin pin : outputs) {
                        boolean watched = run.isWatched(uid, pin.name());
                        sub.leaf(
                                watched ? Icons.CHECKBOX_MARKED : Icons.CHECKBOX_BLANK,
                                RigGraphNode.pinLabel(pin),
                                () -> run.setWatched(uid, pin.name(), !watched));
                    }
                });
            }
        }
        if (run.isHalted()) {
            lined = line(menu, lined);
            menu.leaf(Component.translatable("es.control_rig.debug.step"), run::stepForwards);
        }
        if (run.isStopping()) {
            line(menu, lined);
            menu.leaf(Component.translatable("es.control_rig.debug.resume"), run::resume);
        }
        return menu;
    }

    /** A line before the run's first entry, where there are entries above it. @return true: the line is drawn */
    private static boolean line(TreeBuilder.Menu menu, boolean lined) {
        if (!lined) {
            menu.crossLine();
        }
        return true;
    }

    // ---------------------------------------------------------------------------------------------------- marks

    /**
     * What is drawn over a node. Of the rig's compiling: an edge in the complaint's colour and a badge at the
     * corner, which says what the complaint is while the pointer is over it. Of the rig's run: the same for what
     * the rig said from the node as it ran; a veil over a node that did not run, while that is being shown; an
     * edge and an arrow on the node the rig is stopped at, and an edge on the node whose function it is stopped
     * inside; the node's time under it; and above it the values being watched, or every value of the one node
     * selected.
     */
    private final class NodeMark implements IGuiTexture {

        private static final int ERROR = 0xFFE5484D;
        private static final int WARNING = 0xFFE5B84D;
        private static final int HALTED = 0xFFFFA63D;
        private static final int VEIL = 0x9C101014;
        private static final float VEIL_RAISE = 50f;
        private static final int VALUE = 0xFF9CDCFE;
        private static final int PLATE = 0xE6101014;
        private static final int BADGE = 9;

        private final AbstractNodeModel node;
        private final UUID uid;

        NodeMark(AbstractNodeModel node) {
            this.node = node;
            this.uid = node.getUid();
        }

        @Override
        public IGuiTexture copy() {
            return this;
        }

        @Override
        public void draw(
                GuiGraphics graphics,
                float mouseX,
                float mouseY,
                float x,
                float y,
                float width,
                float height,
                float partialTicks) {
            int left = (int) x;
            int top = (int) y;
            int right = (int) (x + width);
            int bottom = (int) (y + height);
            Font font = Minecraft.getInstance().font;
            RigGraphHost.NodeMessage said = messageOf(uid);
            RigGraphRun run = run();
            if (run != null && run.isShown()) {
                if (run.dimsWhatDidNotRun() && !run.ran(uid)) {
                    // raised: the words on a node's pins are drawn nearer than the node, and a veil drawn where
                    // the node is would be behind them
                    graphics.pose().pushPose();
                    graphics.pose().translate(0f, 0f, VEIL_RAISE);
                    graphics.fill(left, top, right, bottom, VEIL);
                    graphics.pose().popPose();
                }
                if (run.isHaltedAt(uid)) {
                    edge(graphics, left - 1, top - 1, right + 1, bottom + 1, 2, HALTED);
                    graphics.fill(left - BADGE - 3, top, left - 3, top + BADGE, HALTED);
                    graphics.drawString(font, "▶", left - BADGE - 1, top + 1, 0xFF1B1B1F, false);
                } else if (run.isCallingWhereHalted(uid)) {
                    edge(graphics, left, top, right, bottom, 1, HALTED);
                }
                if (said == null) {
                    said = run.saidBy(uid);
                }
                String time = run.timeLabel(uid);
                if (time != null) {
                    write(graphics, font, time, left + 2, bottom + 3, heatColor(run.heat(uid)));
                }
                // every value of the one node selected, which is how a value is looked at without asking to watch it
                boolean all = isSelected(node) && getSelected().size() == 1;
                List<String> lines = run.valueLines(uid, all);
                if (lines.isEmpty() && all) {
                    lines = run.valueLines(uid, false);
                }
                int lineHeight = font.lineHeight + 1;
                int lineTop = top - 2 - lines.size() * lineHeight;
                for (String line : lines) {
                    write(graphics, font, line, left + 2, lineTop, VALUE);
                    lineTop += lineHeight;
                }
            }
            if (said == null) {
                return;
            }
            int color = said.error() ? ERROR : WARNING;
            edge(graphics, left, top, right, bottom, 1, color);
            // the badge, on the corner and half outside it so it covers nothing of the title
            int badgeLeft = right - BADGE + 3;
            int badgeTop = top - 3;
            graphics.fill(badgeLeft, badgeTop, badgeLeft + BADGE, badgeTop + BADGE, color);
            graphics.drawString(font, "!", badgeLeft + 3, badgeTop + 1, 0xFF1B1B1F, false);
            if (mouseX >= badgeLeft && mouseX < badgeLeft + BADGE && mouseY >= badgeTop && mouseY < badgeTop + BADGE) {
                int textWidth = font.width(said.text());
                int tipLeft = badgeLeft + BADGE + 4;
                int tipTop = badgeTop - 2;
                graphics.pose().pushPose();
                graphics.pose().translate(0f, 0f, 300f);
                graphics.fill(
                        tipLeft - 3, tipTop - 3, tipLeft + textWidth + 3, tipTop + font.lineHeight + 2, 0xF0101014);
                graphics.drawString(font, said.text(), tipLeft, tipTop, color, false);
                graphics.pose().popPose();
            }
        }

        private static void edge(GuiGraphics graphics, int left, int top, int right, int bottom, int thick, int color) {
            graphics.fill(left, top, right, top + thick, color);
            graphics.fill(left, bottom - thick, right, bottom, color);
            graphics.fill(left, top, left + thick, bottom, color);
            graphics.fill(right - thick, top, right, bottom, color);
        }

        /**
         * A line of text beside the node, the size of the node's own words, on a dark plate: it lies over the
         * canvas's grid and whatever wires pass there.
         */
        private static void write(GuiGraphics graphics, Font font, String text, int left, int top, int color) {
            graphics.fill(left - 2, top - 1, left + font.width(text) + 2, top + font.lineHeight, PLATE);
            graphics.drawString(font, text, left, top, color, false);
        }

        /** Green for the quick, through yellow, to red for the slowest. */
        private static int heatColor(float heat) {
            float t = Math.max(0f, Math.min(1f, heat));
            int from = t < 0.5f ? 0x7BD88F : 0xE5B84D;
            int to = t < 0.5f ? 0xE5B84D : 0xE5484D;
            float k = t < 0.5f ? t * 2f : (t - 0.5f) * 2f;
            int r = (int) (((from >> 16) & 0xFF) + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * k);
            int g = (int) (((from >> 8) & 0xFF) + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * k);
            int b = (int) ((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * k);
            return 0xFF000000 | (r << 16) | (g << 8) | b;
        }
    }
}
