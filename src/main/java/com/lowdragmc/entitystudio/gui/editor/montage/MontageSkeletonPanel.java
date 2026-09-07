package com.lowdragmc.entitystudio.gui.editor.montage;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.skeleton.SkeletonTreePanel;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.ScrollerMode;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The montage editor's Skeleton pane: the previewed rig's bones, to be dragged onto a notify's
 * Bone field — Unreal's Skeleton Tree tab beside the montage, for the same reason.
 *
 * <p>The rig is the <b>preview's</b>, as the clip editor's tab is: a montage names bones through
 * the skeleton its clips are bound to, and the preview is where that skeleton is resolved. Nothing
 * here edits anything; the tree ({@link SkeletonTreePanel}) is a source of names.
 */
public class MontageSkeletonPanel extends UIElement {

    private final MontagePreviewPanel preview;
    private final SkeletonTreePanel tree;
    private final Label header = new Label();
    private final Label empty = new Label();
    private final ScrollerView scroller = new ScrollerView();
    @Nullable
    private Skeleton counted;

    public MontageSkeletonPanel(MontagePreviewPanel preview) {
        this.preview = preview;
        addClass("es-montage-skeleton");
        layout(l -> l.widthPercent(100).heightPercent(100).flexDirection(FlexDirection.COLUMN));

        empty.setValue(Component.translatable("es.montage.skeleton.none"));
        empty.textStyle(style -> style.textColor(SkeletonTreePanel.TEXT_DIM)
                .textWrap(TextWrap.WRAP).adaptiveWidth(false).adaptiveHeight(true));
        empty.layout(l -> l.widthPercent(100).paddingAll(4));
        addChild(empty);

        header.textStyle(style -> style.textColor(0xFFFFFFFF));
        header.layout(l -> l.widthPercent(100).paddingHorizontal(2).paddingVertical(2));

        tree = new SkeletonTreePanel(preview::previewedSkeleton, "es_montage_bone_");

        Label hint = new Label();
        hint.setValue(Component.translatable("es.montage.skeleton.drag_hint"));
        hint.textStyle(style -> style.textColor(SkeletonTreePanel.TEXT_DIM)
                .textWrap(TextWrap.WRAP).adaptiveWidth(false).adaptiveHeight(true));
        hint.layout(l -> l.widthPercent(100).paddingHorizontal(2).paddingVertical(1));

        UIElement body = new UIElement();
        body.layout(l -> l.widthPercent(100).flexDirection(FlexDirection.COLUMN));
        body.addChild(header);
        body.addChild(tree);
        body.addChild(hint);
        scroller.scrollerStyle(style -> style.mode(ScrollerMode.BOTH));
        scroller.layout(l -> l.widthPercent(100).flex(1));
        scroller.addScrollViewChild(body);
        addChild(scroller);

        addEventListener(UIEvents.TICK, e -> tick());
        tick();
    }

    private void tick() {
        Skeleton rig = preview.previewedSkeleton();
        empty.setDisplay(rig == null);
        scroller.setDisplay(rig != null);
        if (rig != counted) {
            counted = rig;
            if (rig != null) {
                header.setValue(Component.translatable("es.skeleton.bones", rig.jointCount()));
            }
        }
    }

    /** The tree, for a test that reads its rows or drags one off it. */
    public SkeletonTreePanel tree() {
        return tree;
    }
}
