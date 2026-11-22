package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineHost;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetPickers;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** The Details pane: whatever a timeline row pushed, or with nothing picked the sequence's length and frame rate. */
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
                            duration.addInlineChild(fitToContent(duration));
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
                            Configurator director = AssetPickers.row(
                                    "es.sequence.director",
                                    ESAssetKinds.SCRIPT,
                                    () -> state.document.director(),
                                    value -> view.edit(
                                            "es.sequence.edit.director", () -> state.document.setDirector(value)));
                            director.setId("es_sequence_director");
                            director.setTips(Component.translatable("es.sequence.director.tips"));
                            group.addConfigurator(director);
                            group.addConfigurator(SequencePreviewSceneRows.scene(view, state.document));
                            Configurator origin = SequencePreviewSceneRows.origin(view, state.document);
                            group.addConfigurator(origin);
                            // with no scene there is nothing to lay it out on; checked every tick, as the scene is
                            // picked in this same pane
                            Runnable inScene = () -> origin.setDisplay(
                                    !state.document.previewScene().isNone());
                            inScene.run();
                            group.addEventListener(UIEvents.TICK, e -> inScene.run());
                        }));
    }

    /**
     * Sets the length to where the last key, section or shot ends, as one step of History. Greyed out with nothing
     * keyed, or the length there already: kept so from {@code row}'s tick, as a button greyed out is not ticked.
     */
    private Button fitToContent(UIElement row) {
        Button fit = new Button();
        fit.setText("es.sequence.duration.fit")
                .setOnClick(e -> view.edit(
                        "es.sequence.edit.fit_duration", () -> state.document.setDuration(state.document.contentEnd())))
                .setId("es_sequence_fit_duration");
        fit.style(style -> style.tooltips(Component.translatable("es.sequence.duration.fit.tips")));
        row.addEventListener(UIEvents.TICK, e -> {
            float end = state.document.contentEnd();
            // as the length can be set: a sequence is never shorter than its shortest
            fit.setActive(state.writable
                    && end > 0f
                    && Math.abs(Math.max(SequenceDocument.MIN_DURATION, end) - state.document.duration()) > 1e-4f);
        });
        return fit;
    }
}
