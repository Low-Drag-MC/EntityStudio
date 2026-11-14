package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.skeleton.DraggedRigItem;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.gui.ColorPattern;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * A bone field: a text box that also takes a bone dragged off any skeleton tree, and says when the rig it is checked
 * against has no bone of that name.
 *
 * <p>Drawn for every {@code BoneName} field by {@link BoneNameAccessor}. Which rig to check against a field cannot know
 * (the same notify is inspected beside a clip's preview and a montage's), so the inspecting editor says, through
 * {@link #checkAgainst}; until then the name is only text.
 *
 * <p>An unknown name is still accepted: a clip authored for a rig this preview does not show is not wrong, only not
 * checkable here. Unreal's Persona likewise shows red for a socket the preview mesh lacks and keeps the name.
 */
public class BoneNameConfigurator extends StringConfigurator {

    @Nullable
    private Supplier<Skeleton> rig;

    private boolean unknown;

    public BoneNameConfigurator(
            String name, Supplier<String> supplier, Consumer<String> onUpdate, boolean forceUpdate) {
        super(
                name,
                () -> supplier.get() == null ? "" : supplier.get(),
                value -> onUpdate.accept(value == null ? "" : value),
                "",
                forceUpdate);
    }

    /** The rig the name is checked against every tick; null checks nothing. */
    public BoneNameConfigurator checkAgainst(@Nullable Supplier<Skeleton> rig) {
        this.rig = rig;
        return this;
    }

    @Override
    protected boolean canDropObject(@Nullable Object object) {
        return DraggedRigItem.boneOf(object) != null;
    }

    /**
     * {@code setValue(…, true)}, which pushes the name into the box and writes it: {@code updateValueActively} alone
     * writes without telling the box, and a box built without {@code forceUpdate} would go on showing the old name (see
     * {@code BlendProfileOptions}).
     */
    @Override
    protected void onDropObject(@Nullable Object object) {
        String bone = DraggedRigItem.boneOf(object);
        if (bone != null) {
            setValue(bone, true);
        }
    }

    @Override
    public void screenTick() {
        super.screenTick();
        boolean now = isUnknown();
        if (now != unknown) {
            unknown = now;
            textField.textFieldStyle(style -> style.textColor(now ? ColorPattern.RED.color : ColorPattern.WHITE.color));
        }
    }

    /** Whether the name is one the rig it is checked against has not got. Empty names the body and is never unknown. */
    public boolean isUnknown() {
        String name = getValue();
        Skeleton skeleton = rig == null ? null : rig.get();
        return name != null && !name.isEmpty() && skeleton != null && skeleton.indexOf(name) < 0;
    }
}
