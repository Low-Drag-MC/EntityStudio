package com.lowdragmc.entitystudio.gui.editor.cliplink;

import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;

/**
 * Link Settings: how a linked clip is written from its sequence, kept on the sequence's side of the link as Unreal keeps
 * its export settings there ({@code ModifyLevelSequenceLinkSettings}, ControlRigEditorModule.cpp:1547-1617). Saved when
 * the dialog is, not as each row changes, so Cancel leaves the link as it was.
 */
final class ClipLinkSettingsDialog {

    private static final float WIDTH = 230;

    private ClipLinkSettingsDialog() {}

    static void show(Editor editor, IResourcePath sequence) {
        ClipLink.OnSequence link = ClipLinks.onSequence(sequence);
        if (link == null) {
            return;
        }
        ClipLink.Settings[] settings = {link.settings()};
        Dialog dialog = new Dialog();
        dialog.setId("es_clip_link_settings");
        dialog.setTitle("es.clip_link.settings.title");
        dialog.overlay.getLayout().width(WIDTH);

        UIElement body = new UIElement();
        body.layout(l -> l.widthPercent(100).flexDirection(FlexDirection.COLUMN).gapAll(2));
        Label about = new Label();
        about.textStyle(
                style -> style.textWrap(TextWrap.WRAP).adaptiveHeight(true).textColor(ColorPattern.LIGHT_GRAY.color));
        about.setText(Component.translatable(
                "es.clip_link.settings.about",
                ClipLinks.nameOf(IResourcePath.parse(link.clip())),
                ClipLinks.nameOf(sequence)));
        about.layout(l -> l.widthPercent(100));

        NumberConfigurator rate = new NumberConfigurator(
                "es.clip_link.settings.frame_rate",
                () -> settings[0].frameRate(),
                value -> settings[0] = settings[0].withFrameRate(value.intValue()),
                ClipLink.Settings.DEFAULT_RATE,
                true);
        rate.setRange(1, 240);
        rate.setTips("es.clip_link.settings.frame_rate.tips");
        rate.setId("es_clip_link_settings_rate");

        BooleanConfigurator reduce = new BooleanConfigurator(
                "es.clip_link.settings.reduce",
                () -> settings[0].reduceKeys(),
                value -> settings[0] = settings[0].withReduceKeys(value),
                false,
                true);
        reduce.setTips("es.clip_link.settings.reduce.tips");
        reduce.setId("es_clip_link_settings_reduce");

        NumberConfigurator tolerance = new NumberConfigurator(
                "es.clip_link.settings.tolerance",
                () -> settings[0].tolerance(),
                value -> settings[0] = settings[0].withTolerance(value.floatValue()),
                ClipLink.Settings.DEFAULT_TOLERANCE,
                true);
        tolerance.setRange(0f, 1f);
        tolerance.setWheel(0.0005f);
        tolerance.setTips("es.clip_link.settings.tolerance.tips");
        tolerance.setId("es_clip_link_settings_tolerance");

        BooleanConfigurator onSave = new BooleanConfigurator(
                "es.clip_link.settings.on_save",
                () -> settings[0].writeOnSave(),
                value -> settings[0] = settings[0].withWriteOnSave(value),
                true,
                true);
        onSave.setTips("es.clip_link.settings.on_save.tips");
        onSave.setId("es_clip_link_settings_on_save");

        body.addChildren(about, rate, reduce, tolerance, onSave);
        // the tolerance only means something while keys are reduced
        tolerance.setDisplay(settings[0].reduceKeys());
        body.addEventListener(UIEvents.TICK, e -> tolerance.setDisplay(settings[0].reduceKeys()));
        dialog.addContent(body);

        Button save = new Button();
        save.setText("es.clip_link.settings.save")
                .setOnClick(e -> {
                    ClipLinks.changeSettings(sequence, settings[0]);
                    dialog.close();
                })
                .setId("es_clip_link_settings_save");
        Button cancel = new Button();
        cancel.setText("ldlib.gui.tips.cancel").setOnClick(e -> dialog.close());
        dialog.addButton(save);
        dialog.addButton(cancel);
        dialog.show(editor);
    }
}
