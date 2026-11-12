package com.lowdragmc.entitystudio.gui.editor.input;

import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SupplierDataSource;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.function.Predicate;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A document editor for one input asset.</b> Double-click opens it, edits are yours until you
 * press Save, and closing without saving throws them away.
 *
 * <h2>⚠️ Why this is a view again, after two rounds of not being one</h2>
 *
 * <p>The version this replaces put the asset straight into the editor's shared Inspector panel and
 * wrote it back on <b>every keystroke</b>. That is the whole objection, and it is not about taste:
 *
 * <ul>
 *   <li><b>There is no such thing as cancelling.</b> The file is already written by the time you
 *       decide the number was wrong, so "close without saving" cannot exist and neither can a dirty
 *       marker — there is nothing to be dirty.</li>
 *   <li><b>A built-in cannot be shown safely.</b> The Inspector edits the object it is handed, and a
 *       built-in is a shared constant every prefab in the game reads by identity. The last version
 *       worked around that by handing it a copy with hit-testing switched off — which looks exactly
 *       like an editable panel that has stopped responding.</li>
 *   <li><b>It fights the panel.</b> The Inspector shows whatever is selected; selecting an object in
 *       the Hierarchy silently replaces the asset you were editing.</li>
 * </ul>
 *
 * <p>So this is {@code ClipEditorView}'s shape, which the project already had for exactly these
 * reasons: a working copy, a version counter, a Save that can fail, a {@code *} in the tab title,
 * and the same save-before-close prompt every document editor here shows.
 *
 * <p><b>The Inspector <i>widget</i> is still used</b>, and that is not the same thing — it is an
 * element inside this view, over a copy this view owns, exactly as {@code ClipDetailsPanel} uses
 * one. What was wrong was writing through the editor's panel, not rendering configurator rows.
 *
 * <h2>Read-only</h2>
 *
 * <p>A built-in opens, reads, and cannot be saved: the Save button is inactive, the status says so,
 * and <b>Create Editable Copy</b> is the way out — LDLib2's own "copy to" dialog, over every
 * writable provider of the type. Editing the copy is the supported way to fork one, and it is the
 * answer {@code BuiltinResourceProvider.canCopy} was written for.
 *
 * @param <T> the asset type, which is also the editable object — see {@code InputActionDef}
 */
public class InputAssetEditorView<T extends IConfigurable> extends View {

    private static final String VIEW_NAME = "es.input.editor";
    /** A style class for what stays clickable in a read-only tab */
    public static final String LIVE_WHEN_READ_ONLY = "es-live-when-read-only";

    /**
     * ⚠️ <b>A detached copy, never the library's object.</b> This is what makes closing without
     * saving mean anything: the asset the game is reading is untouched until {@link #save()} puts
     * this one in its place.
     */
    private final T working;

    /** False for a built-in, and for anything whose provider refuses writes. */
    private final boolean writable;

    /** Answers true when the asset reached the library; a failed save must not clear the flag. */
    private final Predicate<T> onSave;

    private final Runnable onCreateCopy;

    private final Inspector inspector = new Inspector();

    /** Bumped by the Inspector's change listener; compared against {@link #savedVersion}. */
    private int version;

    private int savedVersion;

    @Nullable
    private IResourcePath assetPath;

    public InputAssetEditorView(
            T working, boolean writable, IGuiTexture icon, Predicate<T> onSave, Runnable onCreateCopy) {
        super(VIEW_NAME, icon);
        this.working = working;
        this.writable = writable;
        this.onSave = onSave;
        this.onCreateCopy = onCreateCopy;

        setDynamicName(this::tabName);
        addChild(buildToolbar());

        inspector.layout(layout -> {
            layout.widthPercent(100);
            layout.flex(1);
        });
        addChild(inspector);
        // One listener at the root catches every edit anywhere in the tree, including inside a
        // trigger's own fields and inside a binding row's nested selectors.
        // ⚠️ <b>No listener at all when it is read-only, so nothing can ever be dirty.</b> That is
        // what makes closing a built-in close, rather than asking whether to save a document that
        // has no Save. Guarding it in onClose instead would leave a tab titled with a "*" over an
        // asset nobody can write.
        inspect();
        if (working instanceof StructureChanging changing) {
            // a document whose rows depend on a choice made in one of them (a material's shader):
            // the choice is an edit, and the rows are built again from the new shape
            changing.onStructureChanged(() -> {
                if (writable) {
                    version++;
                }
                inspect();
            });
        }
    }

    private void inspect() {
        inspector.clear();
        var rows = inspector.inspect(working, writable ? configurator -> version++ : null);
        if (!writable) {
            refuseClicks(rows);
        }
    }

    /**
     * Switches an element and <b>everything under it</b> out of hit testing.
     *
     * <p>⚠️ <b>Recursive, and it has to be.</b> {@code UIElement.hitTest} descends into children
     * <i>before</i> it consults {@code isAllowHitTest}, which only decides whether <i>that</i>
     * element may be the target. Setting it on the group alone therefore blocks the group and leaves
     * every row inside it live — which is what "read-only" meant here until somebody typed into a
     * built-in and found the tab asking whether to save.
     *
     * <p>Only the configurator group, never the Inspector: the scroller is an ancestor of this
     * subtree, so it still takes the wheel and a long document can still be read.
     */
    private static void refuseClicks(UIElement element) {
        // a part that changes nothing in the asset — a chain preset's test rope — is there to be tried on a built-in
        // too
        if (element.hasClass(LIVE_WHEN_READ_ONLY)) {
            return;
        }
        element.setAllowHitTest(false);
        for (UIElement child : element.getChildren()) {
            refuseClicks(child);
        }
    }

    // ---- toolbar ----

    private UIElement buildToolbar() {
        UIElement row = new UIElement();
        row.addClass("es-input-toolbar");
        row.layout(layout -> {
            layout.widthPercent(100);
            layout.height(18);
            layout.flexDirection(FlexDirection.ROW);
            layout.alignItems(AlignItems.CENTER);
            layout.gapAll(3);
            layout.paddingHorizontal(3);
        });

        Button save = new Button();
        save.setText("es.input.save").setOnClick(e -> save()).setId("es_input_save");
        save.style(style ->
                style.tooltips(Component.translatable(writable ? "es.input.save.tips" : "es.input.save.read_only")));
        // ⚠️ Follows the dirty flag on the row's tick rather than being set once at build time — a
        // saved document offering a live Save button reads as "my save did nothing".
        row.addEventListener(UIEvents.TICK, e -> save.setActive(writable && isDirty()));

        Label status = new Label();
        status.setId("es_input_status");
        status.bindDataSource(SupplierDataSource.of(() -> Component.translatable(
                writable
                        ? (isDirty() ? "es.input.status.unsaved" : "es.input.status.saved")
                        : "es.input.status.read_only")));
        status.textStyle(style -> style.textColor(writable ? ColorPattern.LIGHT_GRAY.color : ColorPattern.YELLOW.color)
                .textAlignVertical(Vertical.CENTER));
        status.layout(layout -> layout.flex(1).heightPercent(100));

        row.addChildren(save);
        // ⚠️ Only where it means something. "Create Editable Copy" is the way OUT of a read-only
        // asset; on one you can already edit it is a second, worse route to the panel's own Copy —
        // and it invites the reading that saving is somehow not available here either.
        if (!writable) {
            Button copy = new Button();
            copy.setText("es.input.make_copy")
                    .setOnClick(e -> onCreateCopy.run())
                    .setId("es_input_make_copy");
            copy.style(style -> style.tooltips(Component.translatable("es.input.make_copy.tips")));
            row.addChild(copy);
        }
        row.addChild(status);
        return row;
    }

    // ---- document lifecycle ----

    /** The copy being edited. Not the library's object until a save succeeds. */
    public T working() {
        return working;
    }

    public boolean isDirty() {
        return version != savedVersion;
    }

    public boolean isWritable() {
        return writable;
    }

    /** The library path this was opened from; also the tab's title. */
    public void setAssetPath(@Nullable IResourcePath assetPath) {
        this.assetPath = assetPath;
    }

    private Component tabName() {
        String name =
                assetPath == null ? Component.translatable(VIEW_NAME).getString() : AssetLookup.displayName(assetPath);
        if (!writable) {
            return Component.literal(name);
        }
        return Component.literal(isDirty() ? name + " *" : name);
    }

    /** Puts the working copy into the library. No-op for a built-in. */
    public boolean save() {
        if (!writable) {
            return false;
        }
        if (!onSave.test(working)) {
            Editor editor = getEditor();
            if (editor != null) {
                Dialog.showNotification("es.input.save.failed", "es.input.save.write_error", null)
                        .show(editor);
            }
            return false;
        }
        savedVersion = version;
        return true;
    }

    // ---- closing ----

    /** Unsaved edits are the author's to keep — the same prompt every document editor here shows. */
    @Override
    protected void onClose() {
        if (!isDirty()) {
            removeSelf();
            return;
        }
        Dialog.showCancelableCheck(
                        "Dialog.notify",
                        "view.save_before_close.info",
                        shouldSave -> {
                            if (shouldSave && !save()) {
                                return; // the write failed and said so; keep the document open
                            }
                            removeSelf();
                        },
                        () -> {})
                .show(this);
    }
}
