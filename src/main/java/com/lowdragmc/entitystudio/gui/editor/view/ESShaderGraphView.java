package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.kilagraph.rendertype.gui.RenderTypeGraphView;
import com.lowdragmc.lowdraglib2.gui.ui.Style;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import dev.vfyjxf.taffy.style.TaffyDisplay;
import java.util.List;
import java.util.Set;

/**
 * Graph editor view for {@code ESShaderGraph}: keeps KilaGraph's live preview and editable render-state defaults
 * ({@code blend}, {@code depthTest}, {@code depthWrite}, {@code cull}) while hiding the MC {@code RenderType}-only
 * rows ({@code preset}, {@code vertex_format}, {@code primitive}, {@code target}, {@code outline},
 * {@code sort_upload}).
 */
public class ESShaderGraphView extends RenderTypeGraphView {

    /** Row indices inside {@code RenderTypeSettingsTool}'s content column that ES pins automatically. */
    private static final Set<Integer> HIDDEN_SETTING_ROWS = Set.of(0, 1, 2, 5, 8, 9);

    public ESShaderGraphView() {
        super();
        hideFixedSettingRows();
    }

    private void hideFixedSettingRows() {
        for (UIElement child : getSettingsTool().getChildren()) {
            if (child instanceof ScrollerView scroller) {
                List<UIElement> containerChildren = scroller.viewContainer.getChildren();
                if (!containerChildren.isEmpty()) {
                    List<UIElement> rows = containerChildren.get(0).getChildren();
                    for (int i = 0; i < rows.size(); i++) {
                        if (HIDDEN_SETTING_ROWS.contains(i)) {
                            Style.importantPipeline(rows.get(i).getLayout(), l -> l.display(TaffyDisplay.NONE));
                        }
                    }
                }
                break;
            }
        }
    }
}
