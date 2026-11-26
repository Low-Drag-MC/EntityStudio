package com.lowdragmc.entitystudio.gui.editor.movegraph;

import com.lowdragmc.entitystudio.core.animgraph.compile.CompileMessage;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.ModelElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.Model;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import org.jetbrains.annotations.Nullable;

/**
 * A movement graph's canvas: a node its last check complained about ({@link MoveGraph#problemAt}) is drawn with an
 * edge in the complaint's colour and a badge at its corner that says the complaint while the pointer is over it, as a
 * rig graph's nodes are. The diagnostics bar under the canvas lists the same messages.
 */
public class MoveGraphView extends GraphView {

    /** Over the node rather than added to it: a node's own parts are made again whenever it changes shape. */
    @Override
    public ModelElement createAndAddModelElement(@Nullable Model model) {
        ModelElement element = super.createAndAddModelElement(model);
        if (element != null && model instanceof AbstractNodeModel node) {
            element.style(style -> style.overlayTexture(new ProblemMark(node.getUid())));
        }
        return element;
    }

    @Nullable
    private CompileMessage problemAt(UUID node) {
        return getGraph() instanceof MoveGraph graph ? graph.problemAt(node) : null;
    }

    private final class ProblemMark implements IGuiTexture {

        private static final int ERROR = 0xFFE5484D;
        private static final int WARNING = 0xFFE5B84D;
        private static final int BADGE = 9;

        private final UUID node;

        ProblemMark(UUID node) {
            this.node = node;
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
            CompileMessage problem = problemAt(node);
            if (problem == null) {
                return;
            }
            int color = problem.severity() == CompileMessage.Severity.ERROR ? ERROR : WARNING;
            int left = (int) x;
            int top = (int) y;
            int right = (int) (x + width);
            int bottom = (int) (y + height);
            graphics.fill(left, top, right, top + 1, color);
            graphics.fill(left, bottom - 1, right, bottom, color);
            graphics.fill(left, top, left + 1, bottom, color);
            graphics.fill(right - 1, top, right, bottom, color);
            // on the corner and half outside it, so it covers nothing of the title
            int badgeLeft = right - BADGE + 3;
            int badgeTop = top - 3;
            Font font = Minecraft.getInstance().font;
            graphics.fill(badgeLeft, badgeTop, badgeLeft + BADGE, badgeTop + BADGE, color);
            graphics.drawString(font, "!", badgeLeft + 3, badgeTop + 1, 0xFF1B1B1F, false);
            if (mouseX >= badgeLeft && mouseX < badgeLeft + BADGE && mouseY >= badgeTop && mouseY < badgeTop + BADGE) {
                int tipLeft = badgeLeft + BADGE + 4;
                int tipTop = badgeTop - 2;
                graphics.pose().pushPose();
                graphics.pose().translate(0f, 0f, 300f);
                graphics.fill(
                        tipLeft - 3,
                        tipTop - 3,
                        tipLeft + font.width(problem.text()) + 3,
                        tipTop + font.lineHeight + 2,
                        0xF0101014);
                graphics.drawString(font, problem.text(), tipLeft, tipTop, color, false);
                graphics.pose().popPose();
            }
        }
    }
}
