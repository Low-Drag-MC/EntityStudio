package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.ChainPresets;
import com.lowdragmc.entitystudio.core.physics.PhysicsChain;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ChainPresetResource;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.editor.resource.BuiltinPath;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEventListener;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>A new chain, asked for in one place</b>: where it starts (the bones selected in the tree to begin with), which preset's
 * settings it takes and its name — and, while it cannot be made, why, said under them rather than in a greyed button's hover.
 */
final class NewChainDialog {

    private NewChainDialog() {
    }

    private static final float WIDTH = 240, HEIGHT = 260;
    /** One open at a time: a second, from the viewport's menu, would make a second chain from the same bones */
    @Nullable
    private static Dialog open;

    /** @param settings null for the defaults */
    record Choice(String name, Component shown, @Nullable PhysicsChain settings) {
    }

    /** The built-in presets, then the saved ones; the defaults first of all. */
    static List<Choice> choices() {
        List<Choice> choices = new ArrayList<>();
        choices.add(new Choice("", Component.translatable("es.physics.chain.preset.defaults"), null));
        for (ChainPresets.Preset preset : ChainPresets.ALL) {
            choices.add(new Choice(preset.name(), Component.translatable(preset.nameKey()), preset.settings().get()));
        }
        for (var entry : AssetLookup.listResourceEntries(ChainPresetResource.INSTANCE)) {
            ChainPreset saved = entry.getResource();
            if (!(entry.path() instanceof BuiltinPath) && saved != null) {
                choices.add(new Choice(entry.getResourceName(), Component.literal(entry.getResourceName()), saved.settings));
            }
        }
        return choices;
    }

    static void show(UIElement from, PhysicsAssetCommands commands) {
        ModularUI ui = from.getModularUI();
        if (ui == null || open != null && open.getModularUI() != null) {
            return;
        }
        List<String> roots = new ArrayList<>(commands.chainRoots());
        String[] name = {roots.isEmpty() ? "" : roots.getFirst()};
        Map<String, Choice> choices = new LinkedHashMap<>();
        choices().forEach(choice -> choices.put(choice.name(), choice));
        String[] preset = {""};

        Dialog dialog = new Dialog();
        dialog.setId("es_physics_chain_new_dialog");
        dialog.setTitle("es.physics.chain.new_dialog.title");
        UIElement root = ui.ui.rootElement;
        // as tall as what it holds, so centred upright only once laid out. ⚠️ Added before windowMode: LDLib2 runs the
        // last added listener first, and windowMode's places the window on its first layout too
        dialog.addEventListener(UIEvents.LAYOUT_CHANGED, e -> {
            dialog.overlay.getLayout().top((root.getSizeHeight() - dialog.overlay.getSizeHeight()) / 2);
            e.currentElement.removeEventListener(UIEvents.LAYOUT_CHANGED, e.currentListener);
        });
        // over the whole editor, and the editor still usable under it: bones are picked in the tree while it is open
        dialog.windowMode(root.getPositionX() + (root.getSizeWidth() - WIDTH) / 2,
                root.getPositionY() + (root.getSizeHeight() - HEIGHT) / 2, WIDTH, HEIGHT);
        dialog.overlay.getLayout().heightAuto();
        // ⚠️ unset, not 0: any flex shorthand makes the basis 0, and the window then shrinks its own parts away
        dialog.contentContainer.getLayout().flex(Float.NaN);
        dialog.allowInteraction();
        // ⚠️ allowInteraction centres the dialog's own box, but windowMode places the window from the parent's origin:
        // back to the origin, or it opens at the right edge; and its own box, no longer the window's, takes no clicks
        dialog.getLayout().alignSelf(AlignItems.FLEX_START);
        dialog.setAllowHitTest(false);
        dialog.setClickOutsideClose(false);

        UIElement body = new UIElement();
        body.layout(l -> l.widthPercent(100).flexDirection(FlexDirection.COLUMN).gapAll(2));
        Label why = new Label();
        why.setId("es_physics_chain_new_why");
        why.textStyle(style -> style.textColor(ColorPattern.RED.color));
        why.layout(l -> l.widthPercent(100));
        Runnable[] build = new Runnable[1];
        build[0] = () -> {
            body.clearAllChildren();
            StringConfigurator nameRow = new StringConfigurator("es.physics.chain.name", () -> name[0], v -> name[0] = v,
                    "", true);
            nameRow.setId("es_physics_chain_new_name");
            body.addChild(nameRow);
            body.addChild(BoneListRows.group("es.physics.chain.starts", "es.physics.chain.starts.empty", () -> roots,
                    list -> {
                        roots.clear();
                        roots.addAll(list);
                        build[0].run();
                    }, commands::rig, commands::chainRoots, true, "es_physics_chain_new_bones"));
            SelectorConfigurator<String> presetRow = new SelectorConfigurator<>("es.physics.chain.preset", () -> preset[0],
                    v -> preset[0] = v == null ? "" : v, "", true, new ArrayList<>(choices.keySet()),
                    key -> choices.containsKey(key) ? choices.get(key).shown().getString() : key);
            presetRow.setTips("es.physics.chain.preset.tips");
            presetRow.setId("es_physics_chain_new_preset");
            body.addChild(presetRow);
            body.addChild(why);
        };
        build[0].run();
        dialog.addContent(body);

        Button create = new Button();
        create.setId("es_physics_chain_create");
        create.setText("es.physics.chain.create").setOnClick(e -> {
            if (commands.whyNotChain(roots) != null) {
                return;
            }
            Choice choice = choices.getOrDefault(preset[0], choices.get(""));
            commands.newChain(List.copyOf(roots), name[0], choice.name(), choice.settings());
            dialog.close();
        });
        Button cancel = new Button();
        cancel.setText("es.physics.chain.cancel").setOnClick(e -> dialog.close()).setId("es_physics_chain_cancel");
        Runnable refresh = () -> {
            Component reason = commands.whyNotChain(roots);
            create.setActive(reason == null);
            why.setText(reason == null ? Component.empty() : reason);
            why.setDisplay(reason != null);
        };
        // now as well: the first layout is what it is centred on
        refresh.run();
        // ⚠️ from the body's tick, not the button's: LDLib2 does not tick an element that is not active
        body.addEventListener(UIEvents.TICK, e -> refresh.run());
        dialog.addButton(create);
        dialog.addButton(cancel);
        // it is not inside the editor that opened it: closing that document closes this too
        UIEventListener closeWithEditor = e -> dialog.close();
        from.addEventListener(UIEvents.REMOVED, closeWithEditor);
        dialog.addEventListener(UIEvents.REMOVED, e -> {
            from.removeEventListener(UIEvents.REMOVED, closeWithEditor);
            if (open == dialog) {
                open = null;
            }
            // the keys back to the document: shown on the root, the dialog took them out of it. ⚠️ The document, not the
            // panel that opened it: a panel holding the focus does not rebuild, and the new chain would not be listed
            UIElement document = from;
            while (document != null && !(document instanceof PhysicsAssetEditorView)) {
                document = document.getParent();
            }
            if (document != null && document.getModularUI() != null) {
                document.focus();
            }
        });
        open = dialog;
        dialog.show(ui);
    }
}
