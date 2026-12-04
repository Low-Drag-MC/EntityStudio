package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.gui.editor.configurator.ObjectRefConfigurator;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PreMount;
import com.lowdragmc.entitystudio.runtime.prefab.SpawnParameters;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * An object's Attach To (doc 76 §10.3): which of the root's Pre-mounts it goes on, shown as the prefab and the mount it
 * is pre-mounted on, and which object of that prefab, picked from its tree as a reference is. A dialog, as the
 * Pre-mounts are: picking the object builds the pre-mounted prefab, which the Inspector row has no business doing on
 * every rebuild. Applied when confirmed, as one step to undo; Cancel leaves the object as it was.
 */
public final class AttachDialog {

    private static final float WIDTH = 280, HEIGHT = 190;

    private AttachDialog() {}

    /** @param confirm the mount's id and the object's name or path, each blank for none or the root */
    public static void show(UIElement from, ESObject object, BiConsumer<String, String> confirm) {
        ModularUI ui = from.getModularUI();
        if (ui == null) {
            return;
        }
        String[] mount = {object.attachedMount()};
        String[] target = {object.attachedObjectName()};
        List<PreMount> pres = object.root().preMounts();
        // built once a mount while the dialog is open: a tree the picker lists, never mounted
        Map<String, Optional<ESObject>> built = new HashMap<>();

        Dialog dialog = new Dialog();
        dialog.setId("es_attach_dialog");
        dialog.setTitle("es.attach_to.title");
        UIElement screen = ui.ui.rootElement;
        float width = Math.min(WIDTH, screen.getSizeWidth() - 20);
        float height = Math.min(HEIGHT, screen.getSizeHeight() - 20);
        dialog.windowMode(
                        screen.getPositionX() + (screen.getSizeWidth() - width) / 2,
                        screen.getPositionY() + (screen.getSizeHeight() - height) / 2,
                        width,
                        height)
                .rememberSize("es_attach");
        dialog.setClickOutsideClose(false);
        dialog.contentContainer.getLayout().flexDirection(FlexDirection.COLUMN).alignItems(AlignItems.STRETCH);

        Label about = wrapping(Component.translatable("es.attach_to.about"));
        about.textStyle(style -> style.textColor(ColorPattern.LIGHT_GRAY.color));

        SelectorConfigurator<String> mountRow = new SelectorConfigurator<>(
                "es.attach_to.mount",
                () -> mount[0],
                value -> {
                    String chosen = value == null ? "" : value;
                    if (!chosen.equals(mount[0])) {
                        mount[0] = chosen;
                        // an object of one prefab means nothing in another's: its root until one is picked
                        target[0] = "";
                    }
                },
                "",
                true,
                mounts(pres, mount[0]),
                id -> id);
        mountRow.selector.setCandidateUIProvider(UIElementProvider.text(id -> label(pres, id)));
        mountRow.setTips("es.attach_to.mount.tips");
        mountRow.setId("es_attach_mount");
        mountRow.selector.setId("es_attach_mount_selector");

        ObjectRefConfigurator objectRow = new ObjectRefConfigurator(
                "es.attach_to.object",
                () -> {
                    ESObject tree = tree(built, pres, mount[0]);
                    return tree == null ? null : target[0].isEmpty() ? tree : tree.findByPath(target[0]);
                },
                picked -> {
                    ESObject tree = tree(built, pres, mount[0]);
                    target[0] = tree == null || picked == null ? "" : nameOf(tree, picked);
                },
                () -> tree(built, pres, mount[0]));
        objectRow.setTips("es.attach_to.object.tips");
        objectRow.setId("es_attach_object");

        Label problem = wrapping(Component.empty());
        problem.textStyle(style -> style.textColor(ColorPattern.YELLOW.color));
        problem.setId("es_attach_problem");
        problem.setDisplay(false);

        UIElement body = new UIElement();
        body.layout(l ->
                l.widthPercent(100).flex(1).flexDirection(FlexDirection.COLUMN).gapAll(2));
        body.addChildren(about, mountRow, objectRow, problem);
        dialog.addContent(body);
        body.addEventListener(UIEvents.TICK, e -> {
            objectRow.setActive(!mount[0].isEmpty() && tree(built, pres, mount[0]) != null);
            Component issue = issue(pres, mount[0], target[0], tree(built, pres, mount[0]));
            problem.setDisplay(issue != null);
            if (issue != null && !issue.getString().equals(problem.getText().getString())) {
                problem.setText(issue);
            }
            if (from.getModularUI() == null) {
                dialog.close();
            }
        });

        Button ok = new Button();
        ok.setText("ldlib.gui.tips.confirm")
                .setOnClick(e -> {
                    confirm.accept(mount[0], mount[0].isEmpty() ? "" : target[0]);
                    dialog.close();
                })
                .setId("es_attach_confirm");
        Button cancel = new Button();
        cancel.setText("ldlib.gui.tips.cancel").setOnClick(e -> dialog.close()).setId("es_attach_cancel");
        dialog.addButton(ok);
        dialog.addButton(cancel);
        dialog.show(ui);
    }

    /** Blank for none, then the Pre-mounts' ids, then whatever is set if it is none of those. */
    static List<String> mounts(List<PreMount> pres, String current) {
        List<String> ids = new ArrayList<>();
        ids.add("");
        for (PreMount pre : pres) {
            if (!pre.id().isEmpty() && !ids.contains(pre.id())) {
                ids.add(pre.id());
            }
        }
        if (!ids.contains(current)) {
            ids.add(current);
        }
        return ids;
    }

    /** A mount as the prefab pre-mounted on it and its id, {@code es:player@body}; a mount no Pre-mount names, {@code ?@id}. */
    static Component label(List<PreMount> pres, @Nullable String id) {
        if (id == null || id.isEmpty()) {
            return Component.translatable("es.object.attach_to.none");
        }
        PreMount pre = preMount(pres, id);
        return Component.literal((pre == null || pre.prefab().isEmpty() ? "?" : pre.prefab()) + "@" + id);
    }

    @Nullable
    static PreMount preMount(List<PreMount> pres, String id) {
        for (PreMount pre : pres) {
            if (pre.id().equals(id)) {
                return pre;
            }
        }
        return null;
    }

    /** The prefab pre-mounted on {@code id}, built; null when none is or it cannot be. */
    @Nullable
    private static ESObject tree(Map<String, Optional<ESObject>> built, List<PreMount> pres, String id) {
        if (id.isEmpty()) {
            return null;
        }
        return built.computeIfAbsent(id, key -> {
                    PreMount pre = preMount(pres, key);
                    ResourceLocation prefab = pre == null ? null : ResourceLocation.tryParse(pre.prefab());
                    return Optional.ofNullable(
                            prefab == null ? null : SpawnParameters.classTemplate(prefab, ESAssets.installed(true)));
                })
                .orElse(null);
    }

    /**
     * What finds {@code picked} in {@code tree} again: blank for the root, its name when that finds it, else its path —
     * a name is looked up as the first of that name, and another object may have it.
     */
    static String nameOf(ESObject tree, ESObject picked) {
        if (picked == tree || picked.root() != tree) {
            return "";
        }
        if (tree.findByPath(picked.name()) == picked) {
            return picked.name();
        }
        StringBuilder path = new StringBuilder(picked.name());
        for (ESObject at = picked.parent(); at != null && at != tree; at = at.parent()) {
            path.insert(0, at.name() + "/");
        }
        return path.toString();
    }

    /** What does not hold, as the game would take it; null when it all does. */
    @Nullable
    private static Component issue(List<PreMount> pres, String mount, String target, @Nullable ESObject tree) {
        if (pres.isEmpty()) {
            return Component.translatable("es.attach_to.no_pre_mounts");
        }
        if (mount.isEmpty()) {
            return null;
        }
        PreMount pre = preMount(pres, mount);
        if (pre == null) {
            return Component.translatable("es.attach_to.not_pre_mounted", mount);
        }
        if (tree == null) {
            return Component.translatable("es.attach_to.no_prefab", pre.prefab().isEmpty() ? "?" : pre.prefab());
        }
        if (!target.isEmpty() && tree.findByPath(target) == null) {
            return Component.translatable("es.attach_to.no_object", pre.prefab(), target);
        }
        return null;
    }

    private static Label wrapping(Component text) {
        Label line = new Label();
        line.setText(text);
        line.textStyle(style -> style.adaptiveWidth(false).adaptiveHeight(true).textWrap(TextWrap.WRAP));
        line.layout(l -> l.widthPercent(100));
        return line;
    }
}
