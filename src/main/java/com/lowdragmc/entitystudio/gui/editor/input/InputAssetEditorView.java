package com.lowdragmc.entitystudio.gui.editor.input;

import com.lowdragmc.entitystudio.gui.editor.DocumentSave;
import com.lowdragmc.entitystudio.gui.editor.configurator.ReadOnlyRows;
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
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * A document editor for one input asset. Double-click opens it, edits are the author's until Save, and closing
 * without saving throws them away.
 *
 * <p>A view, not the editor's shared Inspector panel written back on every keystroke, which is what it replaced:
 *
 * <ul>
 *   <li>nothing could be cancelled: the file is written by the time the author decides the number was wrong, so there
 *       is no "close without saving" and no dirty marker;</li>
 *   <li>a built-in could not be shown safely: the Inspector edits the object it is handed, and a built-in is a shared
 *       constant every prefab reads by identity. The replaced version handed it a copy with hit testing switched off,
 *       which looks exactly like an editable panel that has stopped responding;</li>
 *   <li>it fought the panel: the Inspector shows whatever is selected, so selecting an object in the Hierarchy
 *       silently replaced the asset being edited.</li>
 * </ul>
 *
 * <p>So this is {@code ClipEditorView}'s shape: a working copy, a version counter, a Save that can fail, a {@code *} in
 * the tab title, and the save-before-close prompt every document editor here shows. The Inspector widget is still used
 * inside it, over a copy this view owns, as {@code ClipDetailsPanel} uses one: what was wrong was writing through the
 * editor's panel, not rendering configurator rows.
 *
 * <p>Read-only: a built-in opens, reads, and cannot be saved. Its rows open and close but take no edit
 * ({@link ReadOnlyRows}), the Save button is inactive, the status says so, and
 * Create Editable Copy (LDLib2's "copy to" dialog over every writable provider of the type, what
 * {@code BuiltinResourceProvider.canCopy} was written for) is the supported way to fork one.
 *
 * @param <T> the asset type, which is also the editable object — see {@code InputActionDef}
 */
public class InputAssetEditorView<T extends IConfigurable> extends View implements DocumentSave {

    private static final String VIEW_NAME = "es.input.editor";

    /**
     * A detached copy, never the library's object: what makes closing without saving mean anything. The asset the
     * game is reading is untouched until {@link #save()} puts this one in its place.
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

    /** See {@link #setTitles}. */
    private Function<IResourcePath, String> titles = AssetLookup::displayName;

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
        // One listener at the root catches every edit anywhere in the tree, including inside a trigger's own fields
        // and a binding row's nested selectors. None at all when read-only, so nothing can ever be dirty: closing a
        // built-in then closes rather than asking whether to save a document that has no Save. Guarding it in onClose
        // instead would leave a "*" in the title of an asset nobody can write.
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
            changing.onRowsStale(this::inspect);
        }
    }

    private void inspect() {
        inspector.clear();
        var rows = inspector.inspect(working, writable ? configurator -> version++ : null);
        if (!writable) {
            ReadOnlyRows.apply(rows);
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
        // follows the dirty flag on the row's tick rather than being set once at build time: a saved document offering
        // a live Save button reads as "my save did nothing"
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
        // only where it means something: "Create Editable Copy" is the way out of a read-only asset; on one already
        // editable it is a second, worse route to the panel's own Copy, and suggests saving is not available here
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

    /** The rows, for a view that puts them beside something else (a material's preview). */
    protected Inspector inspector() {
        return inspector;
    }

    /** Moves on every edit: what something showing the working copy compares to know it changed. */
    protected int editVersion() {
        return version;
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

    /** What the tab is titled for a path: the asset's name, or whatever the panel listed it as. */
    public void setTitles(Function<IResourcePath, String> titles) {
        this.titles = titles;
    }

    private Component tabName() {
        String name = assetPath == null ? Component.translatable(VIEW_NAME).getString() : titles.apply(assetPath);
        if (!writable) {
            return Component.literal(name);
        }
        return Component.literal(isDirty() ? name + " *" : name);
    }

    @Override
    public boolean saveDocument() {
        return save();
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

    /**
     * Unsaved edits are the author's to keep — the same prompt every document editor here shows. Closed through
     * {@link #closeImmediately}, where the tab's Close Others and Close All close it too, so a view letting go of
     * something on close has one place to do it.
     */
    @Override
    protected void onClose() {
        if (!isDirty()) {
            closeImmediately();
            return;
        }
        Dialog.showCancelableCheck(
                        "Dialog.notify",
                        "view.save_before_close.info",
                        shouldSave -> {
                            if (shouldSave && !save()) {
                                return; // the write failed and said so; keep the document open
                            }
                            closeImmediately();
                        },
                        () -> {})
                .show(this);
    }
}
