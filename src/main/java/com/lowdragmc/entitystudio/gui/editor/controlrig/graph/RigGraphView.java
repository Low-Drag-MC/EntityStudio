package com.lowdragmc.entitystudio.gui.editor.controlrig.graph;

import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.DockSlot;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphPanel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.ModelElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.Model;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.jetbrains.annotations.Nullable;

/**
 * The canvas of a rig graph: the editor's own, with the rig's nodes in its Add Node menu ({@link RigNodeLibrary})
 * and a mark on every node the rig's last compiling had something to say about.
 *
 * <p>No variables panel of its own at any level: the rig's variables are the rig's, listed once beside its
 * elements, as an Animation Blueprint's are.
 */
public class RigGraphView extends GraphView {

    /** What the menu's entries for the rig's own variables and functions were last made for. */
    @Nullable
    private Object ownEntries;

    @Override
    protected void initPanels() {
        var inspectorPanel = new GraphPanel(this, inspector);
        var previewPanel = new GraphPanel(this, preview);
        getPanelLayer().addChildren(inspectorPanel, previewPanel);
        dockManager.register(inspectorPanel, DockSlot.TOP_RIGHT);
        dockManager.register(previewPanel, DockSlot.BOTTOM_RIGHT);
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
    }

    /**
     * A node that the rig's compiling complained of is drawn with a mark: an edge in the complaint's colour and a
     * badge at its corner, which says what the complaint is while the pointer is over it. A texture over the node
     * rather than something added to it, since a node's own parts are made again whenever it changes shape.
     */
    @Override
    public ModelElement createAndAddModelElement(@Nullable Model model) {
        ModelElement element = super.createAndAddModelElement(model);
        if (element != null && model instanceof AbstractNodeModel node) {
            UUID uid = node.getUid();
            element.style(style -> style.overlayTexture(new MessageMark(() -> messageOf(uid))));
        }
        return element;
    }

    @Nullable
    private RigGraphHost.NodeMessage messageOf(UUID node) {
        return getGraph() instanceof RigEditorGraph graph ? graph.host().messageOf(node) : null;
    }

    /** The mark itself. */
    private static final class MessageMark implements IGuiTexture {

        private static final int ERROR = 0xFFE5484D;
        private static final int WARNING = 0xFFE5B84D;
        private static final int BADGE = 9;

        private final Supplier<RigGraphHost.NodeMessage> message;

        MessageMark(Supplier<RigGraphHost.NodeMessage> message) {
            this.message = message;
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
            RigGraphHost.NodeMessage said = message.get();
            if (said == null) {
                return;
            }
            int color = said.error() ? ERROR : WARNING;
            int left = (int) x;
            int top = (int) y;
            int right = (int) (x + width);
            int bottom = (int) (y + height);
            graphics.fill(left, top, right, top + 1, color);
            graphics.fill(left, bottom - 1, right, bottom, color);
            graphics.fill(left, top, left + 1, bottom, color);
            graphics.fill(right - 1, top, right, bottom, color);
            // the badge, on the corner and half outside it so it covers nothing of the title
            int badgeLeft = right - BADGE + 3;
            int badgeTop = top - 3;
            graphics.fill(badgeLeft, badgeTop, badgeLeft + BADGE, badgeTop + BADGE, color);
            var font = Minecraft.getInstance().font;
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
    }
}
