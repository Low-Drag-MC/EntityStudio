package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.gui.editor.ESPlayback;
import com.lowdragmc.entitystudio.runtime.prefab.ITransportTarget;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.TaffyDisplay;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The animation preview transport bar — play/pause + stop, a scrub slider over the clip's
 * duration, a time readout and the clip name. It targets the {@link AnimationComponent} of the
 * selected object (or its nearest ancestor's, resolved by {@code ESEditor.onObjectSelected});
 * without a target it shows a hint instead.
 *
 * <p>The slider is a custom scrub bar (track + fill + drag listeners) because LDLib2 2.2.32 has
 * no Slider element; the drag handling follows the same startDrag/DRAG_SOURCE_UPDATE pattern
 * LDLib2's own draggable elements use. Dragging maps the mouse x to a time and calls
 * {@link AnimationComponent#setTime} (scrubbing, works while paused); while playing the fill
 * follows {@link AnimationComponent#getTime} from a TICK listener.
 */
public class AnimationTransportView extends View {
    /** Drag payload marking a scrub drag as ours. */
    private static final Object SCRUB_DRAG = new Object();

    public final UIElement transportRow = new UIElement();
    /**
     * The Scene's global simulation gate (see {@link com.lowdragmc.entitystudio.gui.editor.ESPlayback}).
     * Separate from the per-object transport beside it: this one decides whether the scene is
     * running at all, the others drive whichever object is selected.
     */
    public final Button simulateButton = new Button();
    private final UIElement simulateRow = new UIElement();
    public final Button playButton = new Button();
    public final Button stopButton = new Button();
    public final UIElement scrubBar = new UIElement();
    public final UIElement scrubFill = new UIElement();
    public final TextElement timeLabel = new TextElement();
    public final TextElement clipLabel = new TextElement();
    public final TextElement hintLabel = new TextElement();

    @Nullable
    private ITransportTarget target;
    private boolean scrubbing;

    public AnimationTransportView() {
        super("entitystudio.view.transport", Icons.FILE);
        getLayout().widthPercent(100);
        getLayout().heightPercent(100);
        getLayout().flexDirection(FlexDirection.COLUMN);
        getLayout().paddingAll(3);

        // hint shown while no animated object is selected
        hintLabel.setText("entitystudio.transport.hint");
        hintLabel.textStyle(style -> style
                .textAlignHorizontal(Horizontal.CENTER)
                .textAlignVertical(Vertical.CENTER)
                .textColor(ColorPattern.GRAY.color));
        hintLabel.layout(layout -> {
            layout.widthPercent(100);
            layout.flex(1);
        });

        // transport row: play/pause | stop | scrub bar (remaining width) | time | clip name
        transportRow.layout(layout -> {
            layout.flexDirection(FlexDirection.ROW);
            layout.alignItems(AlignItems.CENTER);
            layout.gapAll(4);
            layout.widthPercent(100);
            layout.height(14);
        });

        // Scene-wide gate. Stopped is the EDITING state (Unreal only ticks Animation Blueprints
        // under Simulate/PIE), so the scene starts still and every animated object in the
        // hierarchy starts and stops together instead of all free-running from load.
        simulateButton.setOnClick(e -> ESPlayback.toggle())
                .layout(layout -> {
                    layout.width(84);
                    layout.height(12);
                });
        simulateButton.addEventListener(UIEvents.TICK, e -> simulateButton.setText(
                ESPlayback.isPlaying() ? "entitystudio.transport.stop_scene"
                        : "entitystudio.transport.play_scene"));
        simulateRow.layout(layout -> {
            layout.flexDirection(FlexDirection.ROW);
            layout.alignItems(AlignItems.CENTER);
            layout.gapAll(4);
            layout.widthPercent(100);
            layout.height(14);
        });
        simulateRow.addChild(simulateButton);

        playButton.setText("▶", false).setOnClick(e -> {
            if (target == null) return;
            if (target.isPlaying()) {
                target.pause();
            } else {
                target.play();
            }
        }).layout(layout -> {
            layout.width(16);
            layout.height(12);
        });

        stopButton.setText("■", false).setOnClick(e -> {
            if (target != null) {
                target.stop();
            }
        }).layout(layout -> {
            layout.width(16);
            layout.height(12);
        });

        scrubBar.layout(layout -> {
            layout.flex(1);
            layout.height(8);
        }).style(style -> style.backgroundTexture(ColorPattern.DARK_GRAY.rectTexture()));
        scrubFill.layout(layout -> {
            layout.heightPercent(100);
            layout.widthPercent(0);
        }).style(style -> style.backgroundTexture(ColorPattern.LIGHT_GRAY.rectTexture()));
        scrubBar.addChild(scrubFill);
        // click = jump, then keep the drag alive so it flows straight into scrubbing
        scrubBar.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button != 0 || target == null || !target.isScrubbable() || target.duration() <= 0) return;
            scrubTo(e);
            scrubBar.startDrag(SCRUB_DRAG, null);
            scrubbing = true;
            e.stopPropagation();
        });
        scrubBar.addEventListener(UIEvents.DRAG_SOURCE_UPDATE, e -> {
            if (scrubbing && e.dragHandler.getDraggingObject() == SCRUB_DRAG) {
                scrubTo(e);
            }
        });
        scrubBar.addEventListener(UIEvents.DRAG_END, e -> scrubbing = false);

        timeLabel.setText("0.00 / 0.00s", false);
        timeLabel.textStyle(style -> style
                .textAlignHorizontal(Horizontal.CENTER)
                .textAlignVertical(Vertical.CENTER));
        timeLabel.layout(layout -> {
            layout.width(70);
            layout.heightPercent(100);
        });

        clipLabel.setText("", false);
        clipLabel.textStyle(style -> style
                .textAlignVertical(Vertical.CENTER)
                .textColor(ColorPattern.LIGHT_GRAY.color)
                .adaptiveWidth(true));
        clipLabel.layout(layout -> layout.heightPercent(100));

        transportRow.addChildren(playButton, stopButton, scrubBar, timeLabel, clipLabel);
        addChildren(simulateRow, transportRow, hintLabel);
        applyTargetVisibility();

        // playback follows: button glyph, fill position, time readout and clip name self-update
        addEventListener(UIEvents.TICK, this::onTick);
    }

    /** Sets the driven component; null shows the hint instead of the transport row. */
    public void setTarget(@Nullable ITransportTarget target) {
        this.target = target;
        this.scrubbing = false;
        applyTargetVisibility();
    }

    private void applyTargetVisibility() {
        transportRow.setDisplay(target != null ? TaffyDisplay.FLEX : TaffyDisplay.NONE);
        hintLabel.setDisplay(target != null ? TaffyDisplay.NONE : TaffyDisplay.FLEX);
    }

    /** Maps the event's mouse x within the scrub bar to a time and applies it. */
    private void scrubTo(UIEvent event) {
        if (target == null || !target.isScrubbable()) return;
        float duration = target.duration();
        float width = scrubBar.getContentWidth();
        if (duration <= 0 || width <= 0) return;
        float localX = scrubBar.getLocalMouse(event.x, event.y).x - scrubBar.getContentX();
        float progress = Math.max(0, Math.min(1, localX / width));
        target.seek(progress * duration);
    }

    private void onTick(UIEvent event) {
        if (target == null) return;
        playButton.setText(target.isPlaying() ? "⏸" : "▶", false);
        clipLabel.setText(Component.literal(target.displayLabel()));
        if (target.isScrubbable() && target.duration() > 0) {
            float duration = target.duration();
            float time = Math.min(target.time(), duration);
            float progress = Math.max(0, Math.min(1, time / duration));
            scrubFill.getLayout().widthPercent(progress * 100);
            timeLabel.setText(Component.literal(String.format("%.2f / %.2fs", time, duration)));
        } else {
            // non-scrubbable target (animation graph): the timeline stays inert
            scrubFill.getLayout().widthPercent(0);
            timeLabel.setText(Component.literal("--"));
        }
    }
}
