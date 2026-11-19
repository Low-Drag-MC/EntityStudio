package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineHost;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The Details pane: whatever a timeline row pushed — a key, a shot, a track's settings, a slot — or, with nothing
 * picked, what the sequence itself is: how long, and at what frame rate its timeline counts.
 */
public class SequenceDetailsPanel extends UIElement implements TimelineHost.Details {

    private final SequenceEditorState state;
    private final SequenceEditorView view;
    private final Inspector inspector = new Inspector();

    @Nullable
    private IConfigurable pushed;

    private boolean rebuildPending;

    public SequenceDetailsPanel(SequenceEditorState state, SequenceEditorView view) {
        this.state = state;
        this.view = view;
        addClass("es-clip-details");
        setId("es_sequence_details");
        layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        inspector.layout(l -> {
            l.widthPercent(100);
            l.heightPercent(100);
        });
        addChild(inspector);
        addEventListener(UIEvents.TICK, e -> {
            if (rebuildPending) {
                rebuildPending = false;
                rebuild();
            }
        });
        rebuild();
        state.addReloadListener(() -> rebuildPending = true);
    }

    /** Rebuilt on the next tick rather than immediately: often called from inside a mouse handler. */
    @Override
    public void inspect(IConfigurable configurable) {
        pushed = configurable;
        rebuildPending = true;
    }

    @Override
    public void inspectDefault() {
        pushed = null;
        rebuildPending = true;
    }

    private void rebuild() {
        inspector.inspect(
                pushed != null
                        ? pushed
                        : IConfigurable.create(group -> {
                            NumberConfigurator duration = new NumberConfigurator(
                                    "es.sequence.duration",
                                    () -> state.document.duration(),
                                    value -> view.edit(
                                            "es.sequence.edit.duration",
                                            () -> state.document.setDuration(value.floatValue())),
                                    state.document.duration(),
                                    true);
                            duration.setRange(0.05f, 3600f);
                            duration.setWheel(0.5f);
                            duration.setTips(Component.translatable("es.sequence.duration.tips"));
                            group.addConfigurator(duration);
                            NumberConfigurator frameRate = new NumberConfigurator(
                                    "es.sequence.frame_rate",
                                    () -> state.document.frameRate(),
                                    value -> view.edit("es.sequence.edit.frame_rate", () -> {
                                        state.document.setFrameRate(value.floatValue());
                                        state.setFrameRate(Math.round(state.document.frameRate()));
                                    }),
                                    state.document.frameRate(),
                                    true);
                            frameRate.setRange(1f, 240f);
                            frameRate.setWheel(1f);
                            frameRate.setTips(Component.translatable("es.sequence.frame_rate.tips"));
                            group.addConfigurator(frameRate);
                        }));
    }
}
