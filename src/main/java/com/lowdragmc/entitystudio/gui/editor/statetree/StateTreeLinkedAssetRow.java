package com.lowdragmc.entitystudio.gui.editor.statetree;

import com.lowdragmc.entitystudio.gui.editor.configurator.AssetRefConfigurator;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.DraggedAsset;
import com.lowdragmc.entitystudio.gui.editor.resource.StateTreeResource;
import com.lowdragmc.entitystudio.runtime.asset.StateTreeCodec;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>A Linked Asset state's tree</b> — Unreal's Linked Asset row ({@code StateTreeStateDetails.cpp:245-285}): the asset row
 * every reference has — the tree's name and thumbnail, Show in Assets, Copy, Paste and None on its menu, a tree dragged onto
 * it — with what Unreal's asks of its trees: only those of this tree's kind (its schema) are offered
 * ({@link StateTreeAssetPicker}), taken off a drag or pasted; the picker's Create New makes one of this kind; Edit opens the
 * tree in its own editor (Unreal's double click on the thumbnail).
 */
final class StateTreeLinkedAssetRow extends AssetRefConfigurator<CompoundTag> {

    private final StateTreeEditorView host;
    private final Button edit;
    /** The value {@link #edit} was last shown or hidden for. */
    @Nullable
    private String editFor;

    StateTreeLinkedAssetRow(StateTreeEditorView host, Supplier<String> getter, Consumer<String> setter) {
        super("es.state_tree.editor.details.linked_asset", getter, setter, StateTreeResource.INSTANCE, CompoundTag.class,
                ref -> Icons.WIDGET_GROUP);
        this.host = host;
        setTips("es.state_tree.editor.details.linked_asset.tips");
        setCanDropPredicate(object -> object instanceof DraggedAsset dragged && dragged.value() instanceof CompoundTag payload
                && StateTreeResource.INSTANCE.getResourceInstance().getResource(dragged.path()) != null
                && ofThisKind(payload));
        edit = new Button();
        edit.noText().buttonStyle(style -> {
            style.baseTexture(Icons.EDIT_FILE);
            style.hoverTexture(Icons.EDIT_FILE.copy().setColor(ColorPattern.LIGHT_GRAY.color));
            style.pressedTexture(Icons.EDIT_FILE.copy().setColor(ColorPattern.LIGHT_GRAY.color));
        });
        edit.layout(l -> {
            l.width(14);
            l.height(14);
        });
        edit.style(style -> style.tooltips(Component.translatable("es.state_tree.editor.details.linked_asset.edit")));
        edit.setOnClick(e -> host.openTree(getValue()));
        edit.setId("es_st_linked_asset_edit");
        edit.setDisplay(false);
        inlineContainer.addChild(edit);
    }

    @Override
    public void screenTick() {
        super.screenTick();
        if (!Objects.equals(editFor, getValue())) {
            editFor = getValue();
            edit.setDisplay(AssetLookup.findByRef(StateTreeResource.INSTANCE, editFor) != null);
        }
    }

    /** Edit only opens the tree: it works in a tree that cannot be written too. */
    @Override
    protected boolean onlyOpens(com.lowdragmc.lowdraglib2.gui.ui.UIElement child) {
        return child == edit;
    }

    /** Whether a tree is of this tree's kind — every tree is, for a tree with no schema. */
    private boolean ofThisKind(CompoundTag payload) {
        String kind = StateTreeCodec.schemaTypeOf(host.document().data().schema);
        return kind.isEmpty() || kind.equals(StateTreeCodec.schemaTypeOf(payload));
    }

    @Override
    protected void showSelectorDialog(UIEvent event) {
        StateTreeAssetPicker.show(this, event.x, event.y, this::ofThisKind, getValue(), picked -> {
            switch (picked.action) {
                case CREATE -> host.newTree(host.document().data().schema, this::updateValueActively);
                case EDIT -> host.openTree(picked.ref);
                case CLEAR -> updateValueActively("");
                case PICK -> updateValueActively(picked.ref);
            }
        });
    }

    /** A tree pasted is taken only when it is of this tree's kind; None always. */
    @Override
    protected void onPaste(String pasted) {
        CompoundTag payload = pasted == null || pasted.isEmpty() ? null
                : AssetLookup.findByRef(StateTreeResource.INSTANCE, pasted);
        if (pasted == null || pasted.isEmpty() || payload != null && ofThisKind(payload)) {
            super.onPaste(pasted);
        }
    }
}
