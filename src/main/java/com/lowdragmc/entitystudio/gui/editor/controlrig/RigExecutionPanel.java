package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.RigDebugger;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

/**
 * The rig's program as it runs: every instruction the graphs were compiled into, in the order they run, each with
 * the node it was written for, how often it ran on the last frame and how long it takes. Where the rig is stopped
 * is marked; a click on a line brings its node into view, and its menu stops the rig at that very instruction,
 * which is finer than stopping at a node (a node is several instructions, and a function's node is compiled once
 * for every call of it).
 *
 * <p>One line of status above the list says what the list is of: the rig running and what a frame of it costs, the
 * rig stopped and where, or nothing running at all.
 *
 * <p>The lines are drawn, not made: a rig is hundreds of instructions, whose numbers change every frame, and only
 * the few in view are worth the work.
 */
final class RigExecutionPanel extends UIElement {

    static final String STATUS_ID = "es_rig_execution_status";
    static final String ROWS_ID = "es_rig_execution_rows";

    private static final int ROW = 11;
    private static final long REFRESH = 200;

    private static final int TEXT = 0xFFE0E0E0;
    private static final int DIM = 0xFF7C7C84;
    private static final int NODE = 0xFF9CDCFE;
    private static final int HALTED_ROW = 0x80FFA63D;
    private static final int HOVER_ROW = 0x30FFFFFF;

    private final RigRunViewer host;
    private final Label status = new Label();
    private final ScrollerView scroller = new ScrollerView();
    private final UIElement rows = new UIElement();

    private List<RigDebugger.Instruction> instructions = List.of();
    private String[] nodeNames = new String[0];
    private int haltedInstruction = -1;
    private int followedHalt = -1;
    private long refreshedAt;
    private int shownCount = -1;

    RigExecutionPanel(RigRunViewer host) {
        this.host = host;
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
            l.flexDirection(FlexDirection.COLUMN);
        });
        status.textStyle(style -> style.adaptiveWidth(false).textColor(TEXT));
        status.layout(l -> {
            l.widthPercent(100);
            l.height(ROW);
            l.paddingHorizontal(2);
            l.flexShrink(0);
        });
        status.setId(STATUS_ID);
        scroller.layout(l -> {
            l.widthPercent(100);
            l.flex(1);
            l.minHeight(0);
        });
        rows.layout(l -> {
            l.widthPercent(100);
            l.height(0);
        });
        rows.setId(ROWS_ID);
        rows.style(style -> style.backgroundTexture(this::drawRows));
        rows.addEventListener(UIEvents.MOUSE_DOWN, this::onMouseDown);
        scroller.addScrollViewChild(rows);
        // What the pane is and what can be done in it, said in the pane: a list of numbers with nothing over the
        // columns is not something anyone knows how to read, or that it can be clicked.
        Label how = new Label();
        how.setText("es.control_rig.execution.how");
        how.textStyle(style -> style.textWrap(TextWrap.WRAP)
                .adaptiveWidth(false)
                .adaptiveHeight(true)
                .textColor(DIM));
        how.layout(l -> {
            l.widthPercent(100);
            l.paddingHorizontal(2);
            l.flexShrink(0);
        });
        UIElement columns = new UIElement();
        columns.layout(l -> {
            l.widthPercent(100);
            l.height(ROW);
            l.flexShrink(0);
        });
        columns.style(style -> style.backgroundTexture(this::drawColumns));
        addChildren(status, how, columns, scroller);
        addEventListener(UIEvents.TICK, e -> refresh());
    }

    /** What each column of the list is, over the list: at the places {@link #drawRows} writes them. */
    private void drawColumns(
            GuiGraphics graphics,
            float mouseX,
            float mouseY,
            float x,
            float y,
            float width,
            float height,
            float partialTicks) {
        Font font = Minecraft.getInstance().font;
        int left = (int) x;
        int right = (int) (x + width);
        int top = (int) y + 1;
        int nodeLeft = left + Math.max(150, (int) (width * 0.42f));
        graphics.drawString(font, "#", left + 26 - font.width("#"), top, DIM, false);
        graphics.drawString(font, I18n.get("es.control_rig.execution.column.instruction"), left + 32, top, DIM, false);
        graphics.drawString(font, I18n.get("es.control_rig.execution.column.node"), nodeLeft, top, DIM, false);
        String runs = I18n.get("es.control_rig.execution.column.runs");
        graphics.drawString(font, runs, right - 58 - font.width(runs), top, DIM, false);
        String time = I18n.get("es.control_rig.execution.column.time");
        graphics.drawString(font, time, right - 4 - font.width(time), top, DIM, false);
    }

    private void refresh() {
        // nothing is read while the pane is behind another: the list is a few hundred lines made five times a second
        if (!isDisplayed()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - refreshedAt < REFRESH) {
            return;
        }
        refreshedAt = now;
        RigDebugSession debug = host.debug();
        RigDebugger debugger = debug.debugger();
        instructions = debug.isShown() ? debugger.instructions() : List.of();
        haltedInstruction = debug.isShown() ? debugger.haltedInstruction() : -1;
        if (nodeNames.length != instructions.size()) {
            nodeNames = new String[instructions.size()];
        } else {
            Arrays.fill(nodeNames, null);
        }
        if (instructions.size() != shownCount) {
            shownCount = instructions.size();
            int height = shownCount * ROW;
            rows.layout(l -> l.height(height));
        }
        status.setText(statusText(debug, debugger));
        // where the rig has stopped is brought into view when it stops somewhere else, and left alone after
        // that: the list is the author's to scroll
        if (haltedInstruction != followedHalt) {
            followedHalt = haltedInstruction;
            if (haltedInstruction >= 0) {
                float hidden = shownCount * ROW - scroller.viewPort.getSizeHeight();
                if (hidden > 0) {
                    float top = haltedInstruction * ROW - scroller.viewPort.getSizeHeight() / 2f + ROW / 2f;
                    scroller.verticalScroller.setValue(Math.clamp(top / hidden, 0f, 1f), true);
                }
            }
        }
    }

    private Component statusText(RigDebugSession debug, RigDebugger debugger) {
        if (!debug.isShown()) {
            return Component.translatable("es.control_rig.execution.nothing");
        }
        if (debugger.isHalted()) {
            int at = debugger.haltedInstruction();
            RigDebugger.Node node = debugger.haltedNode();
            StringBuilder where = new StringBuilder();
            if (at < 0) {
                // stopped where an event begins, with nothing run yet: named by what would run next
                int next = debugger.nextInstruction();
                String name = next >= 0 && next < instructions.size() ? nodeName(next) : "";
                return Component.translatable(
                        "es.control_rig.execution.stopped_before", name.isEmpty() ? "#" + next : name);
            }
            for (RigDebugger.Node caller : debugger.callStack(at)) {
                where.append(nameOf(caller)).append(" › ");
            }
            where.append(node == null ? "#" + at : nameOf(node));
            return Component.translatable("es.control_rig.execution.stopped", where.toString());
        }
        if (debugger.isStopping()) {
            // asked to stop somewhere the rig does not get to
            return Component.translatable("es.control_rig.execution.not_reached");
        }
        return Component.translatable(
                "es.control_rig.execution.running",
                instructions.size(),
                RigDebugSession.microseconds(debugger.totalAverageNanos()));
    }

    /** What a node of the running rig is called where it is drawn, with its function before it when it is in one. */
    private String nameOf(RigDebugger.Node node) {
        ControlRigDocument.Drawn at = host.document().drawnAt(node);
        String title = null;
        if (at != null && at.graph().graphModel.getModel(at.node()) instanceof AbstractNodeModel model) {
            Component shown = model.getTitle();
            title = shown == null ? null : shown.getString();
        }
        if (title == null || title.isEmpty()) {
            title = "#" + node.id();
        }
        return node.function().isEmpty() ? title : node.function() + " / " + title;
    }

    private String nodeName(int row) {
        String known = nodeNames[row];
        if (known == null) {
            RigDebugger.Node node = instructions.get(row).node();
            known = node == null ? "" : nameOf(node);
            nodeNames[row] = known;
        }
        return known;
    }

    private void drawRows(
            GuiGraphics graphics,
            float mouseX,
            float mouseY,
            float x,
            float y,
            float width,
            float height,
            float partialTicks) {
        List<RigDebugger.Instruction> list = instructions;
        if (list.isEmpty() || nodeNames.length != list.size()) {
            return;
        }
        // only the lines in view: the scroller moves this element, and its own window says what part shows
        float viewTop = scroller.viewPort.getPositionY();
        float viewBottom = viewTop + scroller.viewPort.getSizeHeight();
        int first = Math.max(0, (int) ((viewTop - y) / ROW));
        int last = Math.min(list.size() - 1, (int) ((viewBottom - y) / ROW));
        Font font = Minecraft.getInstance().font;
        int left = (int) x;
        int right = (int) (x + width);
        int timeRight = right - 4;
        int runsRight = right - 58;
        int nodeLeft = left + Math.max(150, (int) (width * 0.42f));
        for (int row = first; row <= last; row++) {
            RigDebugger.Instruction each = list.get(row);
            int top = (int) (y + row * ROW);
            boolean hovered = mouseX >= left && mouseX < right && mouseY >= top && mouseY < top + ROW;
            if (row == haltedInstruction) {
                graphics.fill(left, top, right, top + ROW, HALTED_ROW);
            } else if (hovered) {
                graphics.fill(left, top, right, top + ROW, HOVER_ROW);
            }
            boolean ran = each.runs() > 0;
            int color = ran ? TEXT : DIM;
            String index = Integer.toString(each.index());
            graphics.drawString(font, index, left + 26 - font.width(index), top + 1, DIM, false);
            graphics.drawString(font, clip(font, each.label(), nodeLeft - left - 36), left + 32, top + 1, color, false);
            String name = nodeName(row);
            if (!name.isEmpty()) {
                graphics.drawString(
                        font, clip(font, name, runsRight - 34 - nodeLeft), nodeLeft, top + 1, ran ? NODE : DIM, false);
            }
            if (each.runs() > 0) {
                String runs = "×" + each.runs();
                graphics.drawString(font, runs, runsRight - font.width(runs), top + 1, color, false);
            }
            if (each.averageNanos() > 0) {
                String time = RigDebugSession.microseconds(each.averageNanos());
                graphics.drawString(font, time, timeRight - font.width(time), top + 1, color, false);
            }
        }
    }

    private static String clip(Font font, String text, int width) {
        if (width <= 0) {
            return "";
        }
        return font.width(text) <= width ? text : font.plainSubstrByWidth(text, Math.max(0, width - 6)) + "…";
    }

    private int rowAt(float y) {
        int row = (int) ((y - rows.getPositionY()) / ROW);
        return row >= 0 && row < instructions.size() ? row : -1;
    }

    private void onMouseDown(UIEvent event) {
        int row = rowAt(event.y);
        if (row < 0) {
            return;
        }
        RigDebugger.Instruction instruction = instructions.get(row);
        if (event.button == 0) {
            if (instruction.node() != null) {
                host.reveal(instruction.node());
            }
            return;
        }
        if (event.button != 1) {
            return;
        }
        Editor editor = getFirstAncestorOfType(Editor.class);
        if (editor == null) {
            return;
        }
        RigDebugSession debug = host.debug();
        TreeBuilder.Menu menu = TreeBuilder.Menu.start()
                .leaf(
                        Component.translatable("es.control_rig.execution.run_to", instruction.index()),
                        () -> debug.runToInstruction(instruction.index()));
        if (debug.isHalted()) {
            menu.leaf(Component.translatable("es.control_rig.debug.step"), debug::stepForwards);
        }
        if (debug.isStopping()) {
            menu.leaf(Component.translatable("es.control_rig.debug.resume"), debug::resume);
        }
        editor.openMenu(event.x, event.y, menu);
    }
}
