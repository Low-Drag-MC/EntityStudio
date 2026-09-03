package com.lowdragmc.entitystudio.gui.editor.montage;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineHost;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The Details pane: whatever a timeline row pushed — a section, a segment, a notify — or, when
 * nothing is selected, what the montage is. Photon's shape: whoever selects something says what to
 * show, and this pane knows about none of them.
 */
public class MontageDetailsPanel extends UIElement implements TimelineHost.Details {

    private final MontageEditorState state;
    private final Inspector inspector = new Inspector();

    @Nullable
    private IConfigurable pushed;
    private boolean rebuildPending;
    private int drawnVersion = -1;

    public MontageDetailsPanel(MontageEditorState state) {
        this.state = state;
        addClass("es-clip-details");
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

    /** What is currently pushed, or null — a test hook. */
    @Nullable
    public IConfigurable pushedConfigurable() {
        return pushed;
    }

    /** The default view follows the document; the pushed view is whoever pushed it's business. */
    public void refresh() {
        if (pushed == null && state.document.version() != drawnVersion) {
            rebuildPending = true;
        }
    }

    private void rebuild() {
        drawnVersion = state.document.version();
        inspector.inspect(pushed != null ? pushed : IConfigurable.create(group -> {
            group.addConfigurator(readOnlyRow("es.montage.name", state.document::name));
            group.addConfigurator(readOnlyRow("es.montage.length",
                    () -> String.format(java.util.Locale.ROOT, "%.3fs", state.document.duration())));
            group.addConfigurator(readOnlyRow("es.montage.summary", state.document::summary));
        }));
    }

    static Configurator readOnlyRow(String nameKey, java.util.function.Supplier<String> value) {
        Configurator row = new Configurator(nameKey);
        Label label = new Label();
        label.bindDataSource(com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource.of(
                () -> Component.literal(value.get())));
        label.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color)
                .adaptiveWidth(true)
                .textAlignVertical(com.lowdragmc.lowdraglib2.gui.ui.data.Vertical.CENTER));
        label.layout(l -> l.height(14));
        row.addInlineChild(label);
        return row;
    }
}
