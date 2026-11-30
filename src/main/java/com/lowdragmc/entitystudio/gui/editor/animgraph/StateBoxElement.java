package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.gui.editor.canvas.BoxElement;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.texture.ColorBorderTexture;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.IHasElementColor;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.AbstractNodeModel;
import dev.vfyjxf.taffy.style.TaffyPosition;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * One state (or the Entry pill) on the state machine canvas — a {@link BoxElement} whose label is the model's title.
 * Click selects (the graph's inspector shows rename), double-click dives into the state's body.
 *
 * <p>While the graph is being debugged, a state that carries pose weight is outlined in green, brightening with the
 * weight, so the active state and both sides of a crossfade show the way Unreal highlights the current state.
 */
public class StateBoxElement extends BoxElement<AbstractNodeModel> {

    private static final float POPUP_H = 11;
    private static final int POPUP_FILL = 0xD0101418;
    private static final int POPUP_TEXT = 0xFFE8C46A;

    private final StateMachineCanvas machine;

    public StateBoxElement(StateMachineCanvas canvas, AbstractNodeModel node, boolean entry) {
        super(canvas, node, entry, () -> titleOf(node, entry), Icons.NODE);
        this.machine = canvas;
        if (!entry) {
            addChild(buildPopup(STATE_W));
        }
    }

    private static Component titleOf(AbstractNodeModel node, boolean entry) {
        if (entry) {
            return Component.translatable("es.node.entry");
        }
        return node.getTitle() == null ? Component.translatable("es.anim.state.default_title") : node.getTitle();
    }

    /**
     * The state's share of its own machine, as Unreal lerps the border ({@code SGraphNodeAnimState}) — the number the
     * popup says, so a machine in a half-blended branch glows full on its current state rather than at half.
     */
    @Nullable
    @Override
    protected IGuiTexture border() {
        if (entry) {
            return null;
        }
        AnimGraphDebug.LiveState live = machine.liveState(node);
        return live == null ? null : new ColorBorderTexture(2, activeColor(live.weight()));
    }

    /** The Color the author gave the state in the graph's inspector, else the stock fill. */
    @Override
    protected int bodyFill() {
        if (!entry && node instanceof IHasElementColor colored && colored.hasUserColor()) {
            return colored.getElementColor();
        }
        return super.bodyFill();
    }

    /**
     * Unreal's state popup ({@code SGraphNodeAnimState::GetStateInfoPopup}): above a state that carries weight, its
     * share of the machine and how long it has been active. Shown only while something is being debugged.
     */
    private UIElement buildPopup(float width) {
        Label popup = new Label();
        popup.bindDataSource(SupplierDataSource.of(() -> Component.literal(popupText())));
        popup.textStyle(textStyle -> textStyle
                .textAlignHorizontal(Horizontal.CENTER)
                .textAlignVertical(Vertical.CENTER)
                .textColor(POPUP_TEXT));
        Style.importantPipeline(popup.getLayout(), l -> l.positionType(TaffyPosition.ABSOLUTE)
                .left(0)
                .top(-POPUP_H - 2)
                .width(width)
                .height(POPUP_H));
        popup.style(popupStyle -> popupStyle.backgroundTexture(new ColorRectTexture(POPUP_FILL)));
        // Drawn, never pressed (Unreal's is a tooltip-like overlay too): a press on it would bubble to the box
        // outside its content, read as the transition ring and start a transition drag, and it would hide
        // whatever is under it from the pointer.
        popup.setAllowHitTest(false);
        popup.setDisplay(false);
        // On the box's tick, not the popup's: a hidden element is not ticked, so the popup could never switch
        // itself back on. Only on a change: setting the display every tick re-lays out the canvas for nothing.
        addEventListener(UIEvents.TICK, e -> {
            boolean show = !popupText().isEmpty();
            if (show != popup.isDisplayed()) {
                popup.setDisplay(show);
            }
        });
        return popup;
    }

    /**
     * {@code 73% · 1.2s} for the state the machine is in, {@code 27%} for one fading out, or empty while the state
     * carries no weight or nothing is being debugged — Unreal's format, which leaves the time out when there is none.
     */
    public String popupText() {
        AnimGraphDebug.LiveState live = machine.liveState(node);
        if (live == null) {
            return "";
        }
        String weight = Math.round(live.weight() * 100f) + "%";
        return live.current() && live.seconds() > 0f
                ? weight + " · " + String.format(Locale.ROOT, "%.1fs", live.seconds())
                : weight;
    }

    /** Green, faint at a sliver of weight and solid at full — the crossfade is readable as it runs. */
    private static int activeColor(float weight) {
        int alpha = (int) (90 + 165 * Math.min(1f, weight));
        return (alpha << 24) | 0x0050C878;
    }
}
