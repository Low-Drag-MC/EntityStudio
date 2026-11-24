package com.lowdragmc.entitystudio.gui.editor.cliplink;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.ESIcons;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipEditorView;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Edit in Sequence, the clip's menu (doc 70 §13.14): on the clip editor's toolbar, and under a clip's right click in
 * the library panel. Edit with one control a bone, or with a rig asset that can read a clip back, picked from the list
 * of them; open the linked sequence, change how the clip is written from it, or unlink the two.
 *
 * <p>An entry that cannot be used here is shown greyed with the reason after its name, as the editor's other menus do;
 * the toolbar's also explain every entry on hover (the toolkit's menu has no place for a tooltip, so the toolbar opens
 * it with rows of its own, {@link #open}).
 *
 * @implNote Unreal's Edit in Sequencer menu on the Anim Sequence editor's toolbar
 *     ({@code FControlRigEditorModule::GenerateAnimationMenu}, ControlRigEditorModule.cpp:1050-1210): Edit With FK
 *     Control Rig, Filter Asset By Skeleton, Bake To Control Rig ▸ (rigs that can solve backwards), Open Level Sequence,
 *     Unlink Level Sequence, Modify Existing Link Settings.
 */
public final class ClipLinkMenu {

    /** Whether the rigs offered are only those that fit the clip's skeleton; for the session, as Unreal keeps it. */
    private static boolean onlyThisSkeleton = true;

    private ClipLinkMenu() {}

    /** The toolbar's dropdown: under it, the menu. */
    public static Button button(ClipEditorView view) {
        Button button = new Button();
        button.setText("es.clip_link.menu").setId("es_clip_link_menu");
        button.style(style -> style.tooltips(Component.translatable("es.clip_link.menu.tips")));
        button.setOnClick(e -> open(view, button));
        return button;
    }

    /** The library panel's right click: the same entries, one level down. */
    public static void branch(TreeBuilder.Menu menu, Editor editor, IResourcePath clip) {
        menu.branch(ESIcons.SEQUENCE, "es.clip_link.menu", sub -> fill(sub, editor, clip, null, null, null));
    }

    /** Opens the menu under {@code button}, each entry explained on hover. */
    public static void open(ClipEditorView view, UIElement button) {
        Editor editor = view.getEditor();
        IResourcePath clip = view.assetPath();
        if (editor == null || clip == null) {
            return;
        }
        TreeBuilder.Menu menu = TreeBuilder.Menu.start();
        Map<Component, Component> tips = new IdentityHashMap<>();
        fill(menu, editor, clip, view, tips, () -> openLater(view, button));
        editor.openMenu(
                        button,
                        button.getPositionX(),
                        button.getPositionY() + button.getSizeHeight(),
                        menu.build(),
                        key -> {
                            UIElement row = TreeBuilder.Menu.uiProvider(key);
                            Component tip = tips.get(key.getB());
                            if (tip != null) {
                                row.style(style -> style.tooltips(tip));
                            }
                            return row;
                        })
                .setHoverTextureProvider(TreeBuilder.Menu::hoverTextureProvider)
                .setOnNodeClicked(TreeBuilder.Menu::handle);
    }

    /** Opened again a frame later: the one a click was in closes itself after the click, handing the focus back. */
    private static void openLater(ClipEditorView view, UIElement button) {
        button.addEventListener(UIEvents.TICK, e -> {
            e.currentElement.removeEventListener(UIEvents.TICK, e.currentListener);
            open(view, button);
        });
    }

    private static void fill(
            TreeBuilder.Menu menu,
            Editor editor,
            IResourcePath clip,
            @Nullable ClipEditorView view,
            @Nullable Map<Component, Component> tips,
            @Nullable Runnable reopen) {
        ClipLinks.Subject subject = ClipLinks.subjectOf(clip);
        Skeleton skeleton = subject == null ? null : ClipLinks.skeleton(subject.skeletonRef());
        ClipLinks.Status status = ClipLinks.ofClip(clip);

        entry(
                menu,
                tips,
                ESIcons.RIG_BONE,
                skeleton == null ? "es.clip_link.edit_fk.no_skeleton" : "es.clip_link.edit_fk",
                skeleton == null ? null : () -> ClipLinks.editInSequence(editor, clip, null, view));

        // no tooltip on the branch: it would lie over the list that opens beside it, whose rows say what they do
        menu.branch(ESIcons.CONTROL_RIG, Component.translatable("es.clip_link.edit_rig"), sub -> {
            if (skeleton == null) {
                entry(sub, tips, IGuiTexture.EMPTY, "es.clip_link.edit_fk.no_skeleton", null);
                return;
            }
            List<ClipLinks.Rig> offered = ClipLinks.rigs(skeleton).stream()
                    .filter(rig -> !onlyThisSkeleton || rig.fits())
                    .toList();
            if (offered.isEmpty()) {
                entry(
                        sub,
                        tips,
                        IGuiTexture.EMPTY,
                        onlyThisSkeleton ? "es.clip_link.edit_rig.none_fit" : "es.clip_link.edit_rig.none",
                        null);
            }
            for (ClipLinks.Rig rig : offered) {
                Component name = Component.literal(rig.name());
                sub.leaf(ESIcons.CONTROL_RIG, name, () -> ClipLinks.editInSequence(editor, clip, rig.ref(), view));
                if (tips != null) {
                    tips.put(name, Component.translatable("es.clip_link.edit_rig.one.tips", rig.name()));
                }
            }
        });
        entry(
                menu,
                tips,
                onlyThisSkeleton ? Icons.CHECKBOX_MARKED : Icons.CHECKBOX_BLANK,
                "es.clip_link.only_skeleton",
                () -> {
                    onlyThisSkeleton = !onlyThisSkeleton;
                    if (reopen != null) {
                        reopen.run();
                    }
                });

        menu.crossLine();
        boolean there = status.partner() != null && status.state() != ClipLink.State.MISSING;
        entry(
                menu,
                tips,
                ESIcons.SEQUENCE,
                switch (status.state()) {
                    case NONE -> "es.clip_link.open.none";
                    case MISSING -> "es.clip_link.open.missing";
                    default -> "es.clip_link.open";
                },
                there ? () -> ClipLinks.openSequence(editor, status.partner()) : null);
        entry(
                menu,
                tips,
                Icons.SETTINGS,
                status.linked() ? "es.clip_link.settings" : "es.clip_link.settings.none",
                status.linked() ? () -> ClipLinkSettingsDialog.show(editor, status.partner()) : null);
        entry(
                menu,
                tips,
                Icons.REMOVE,
                status.state() == ClipLink.State.NONE ? "es.clip_link.unlink.none" : "es.clip_link.unlink",
                status.state() == ClipLink.State.NONE ? null : () -> ClipLinks.unlinkClip(clip));
    }

    /** An entry, greyed when {@code run} is null, explained by {@code <key>.tips} on hover where the menu can say so. */
    private static void entry(
            TreeBuilder.Menu menu,
            @Nullable Map<Component, Component> tips,
            IGuiTexture icon,
            String key,
            @Nullable Runnable run) {
        Component name = Component.translatable(key);
        if (run == null) {
            menu.disabledLeaf(icon, name);
        } else {
            menu.leaf(icon, name, run);
        }
        if (tips != null) {
            tips.put(name, Component.translatable(key + ".tips"));
        }
    }
}
