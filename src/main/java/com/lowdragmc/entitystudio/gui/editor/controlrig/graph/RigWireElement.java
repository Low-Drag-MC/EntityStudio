package com.lowdragmc.entitystudio.gui.editor.controlrig.graph;

import com.lowdragmc.lowdraglib2.client.shader.LDLibRenderTypes;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.WireElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.wire.WireModel;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;

/**
 * A wire of a rig graph that shows whether execution went along it, while that is being shown (the rig is stopped,
 * or its times are on): an execution wire between two nodes that both ran is drawn over with a glow, so the way
 * the rig took through a branch, and how far it got before a stop, is read off the wires.
 *
 * <p>The stock wire underneath is left alone, as an Animation Blueprint's pose wire is: colours, selection and
 * hit-testing stay the framework's, and a graph with nothing running looks like a stock one.
 */
public class RigWireElement extends WireElement {

    private static final int GLOW = 0x00FFFFFF;
    private static final int SELECTED_GLOW = ColorPattern.BLUE.color & 0x00FFFFFF;
    private static final int ALPHA = 150;

    private final Supplier<RigGraphRun> run;

    public RigWireElement(WireModel wireModel, Supplier<RigGraphRun> run) {
        super(wireModel);
        this.run = run;
        addClass("es-rig-wire");
    }

    @Override
    public void drawBackgroundAdditional(@NotNull GUIContext guiContext) {
        super.drawBackgroundAdditional(guiContext);
        if (drawPoints.isEmpty() || !wentAlong()) {
            return;
        }
        // a selected wire glows in the selection's colour and still reads as selected
        int glow = isSelected() || isUnderRegionSelection() ? SELECTED_GLOW : GLOW;
        int color = glow | (ALPHA << 24);
        DrawerHelper.drawTexLines(guiContext.graphics, LDLibRenderTypes.graphWire(), drawPoints, color, color, 9f);
    }

    /** Whether execution went from this wire's one end to its other on the frame being shown. */
    public boolean wentAlong() {
        RigGraphRun shown = run.get();
        if (shown == null || !shown.dimsWhatDidNotRun()) {
            return false;
        }
        var from = getModel().getFromPort();
        var to = getModel().getToPort();
        if (from == null
                || to == null
                || !TypeHandles.EXECUTION_FLOW.equals(from.getDataTypeHandle())
                || from.getNodeModel() == null
                || to.getNodeModel() == null) {
            return false;
        }
        return shown.ran(from.getNodeModel().getUid())
                && shown.ran(to.getNodeModel().getUid());
    }
}
