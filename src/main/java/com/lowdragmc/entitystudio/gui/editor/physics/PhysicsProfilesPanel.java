package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.gui.editor.configurator.CommitTextRow;
import com.lowdragmc.entitystudio.gui.editor.configurator.ConfiguratorLayouts;
import com.lowdragmc.entitystudio.gui.editor.configurator.PanelConfigurator;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Inspector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.FlexDirection;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Profiles</b> — UE's Profiles tab ({@code PhysicsAssetDetailsCustomization.cpp}): the physical animation profiles, then
 * the constraint profiles, each with the one being edited (UE's Current Profile), its name, New / Duplicate / Delete, and
 * Assign / Unassign / Select for what is selected. Which one is being edited belongs to the editor, not the asset — UE keeps
 * it transient — so choosing one is no undo step; everything else is one.
 */
public class PhysicsProfilesPanel extends UIElement {

    /** One half of the tab: its profile names, the one being edited, and what its buttons do */
    private record Kind(
            String key,
            Supplier<List<String>> names,
            Supplier<@Nullable String> current,
            Consumer<@Nullable String> choose,
            Predicate<String> rename,
            Action create,
            Action duplicate,
            Action delete,
            Action assign,
            Action unassign,
            Action select) {}

    /** A button's command and when it may be pressed (UE's CanExecute) */
    private record Action(BooleanSupplier run, BooleanSupplier can) {}

    private final PhysicsAssetEditorState state;
    private final Inspector inspector = new Inspector();
    private final Kind animation;
    private final Kind constraint;
    /** Every button's enabling, looked at each tick */
    private final List<Runnable> enablers = new ArrayList<>();

    private String builtSignature;

    public PhysicsProfilesPanel(PhysicsAssetEditorState state, PhysicsAssetCommands commands) {
        this.state = state;
        animation = new Kind(
                "animation",
                () -> state.asset().physicalAnimationProfiles,
                state::animationProfile,
                commands::setAnimationProfile,
                commands::renameAnimationProfile,
                new Action(commands::newAnimationProfile, () -> state.writable),
                new Action(
                        commands::duplicateAnimationProfile, () -> state.writable && state.animationProfile() != null),
                new Action(commands::deleteAnimationProfile, () -> state.writable && state.animationProfile() != null),
                new Action(commands::assignBodies, commands::canAssignBodies),
                new Action(commands::unassignBodies, commands::canUnassignBodies),
                new Action(commands::selectBodiesInProfile, () -> state.animationProfile() != null));
        constraint = new Kind(
                "constraint",
                () -> state.asset().constraintProfiles,
                state::constraintProfile,
                commands::setConstraintProfile,
                commands::renameConstraintProfile,
                new Action(commands::newConstraintProfile, () -> state.writable),
                new Action(
                        commands::duplicateConstraintProfile,
                        () -> state.writable && state.constraintProfile() != null),
                new Action(
                        commands::deleteConstraintProfile, () -> state.writable && state.constraintProfile() != null),
                new Action(commands::assignConstraints, commands::canAssignConstraints),
                new Action(commands::unassignConstraints, commands::canUnassignConstraints),
                new Action(commands::selectConstraintsInProfile, () -> state.constraintProfile() != null));
        addClass("es-physics-profiles");
        layout(l -> l.widthPercent(100).heightPercent(100));
        inspector.layout(l -> l.widthPercent(100).heightPercent(100));
        addChild(inspector);
        addEventListener(UIEvents.TICK, e -> refresh());
    }

    public void refresh() {
        String signature = signature();
        if (!signature.equals(builtSignature) && !isChildFocused()) {
            rebuild(signature);
        }
        enablers.forEach(Runnable::run);
    }

    /** What the rows are built of: the lists to choose from and whether a name row shows. */
    private String signature() {
        PhysicsAsset asset = state.asset();
        return state.writable + "|" + asset.physicalAnimationProfiles + "|" + (state.animationProfile() != null) + "|"
                + asset.constraintProfiles + "|" + (state.constraintProfile() != null);
    }

    private void rebuild(String signature) {
        builtSignature = signature;
        enablers.clear();
        inspector.inspect(IConfigurable.create(father -> {
            father.addConfigurator(section(animation));
            father.addConfigurator(section(constraint));
        }));
    }

    private ConfiguratorGroup section(Kind kind) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.physics.profiles." + kind.key, false);
        group.addConfigurator(currentRow(kind));
        if (state.writable && kind.current.get() != null) {
            group.addConfigurator(nameRow(kind));
        }
        group.addConfigurator(buttons(
                button(kind, "new", kind.create),
                button(kind, "duplicate", kind.duplicate),
                button(kind, "delete", kind.delete)));
        group.addConfigurator(buttons(
                button(kind, "assign", kind.assign),
                button(kind, "unassign", kind.unassign),
                button(kind, "select", kind.select)));
        return group;
    }

    /** UE's Current Profile: None, then the asset's profiles in their order. */
    private Configurator currentRow(Kind kind) {
        List<String> options = new ArrayList<>();
        options.add("");
        options.addAll(kind.names.get());
        var row = new SelectorConfigurator<>(
                "es.physics.profiles.current",
                () -> {
                    String current = kind.current.get();
                    return current == null ? "" : current;
                },
                chosen -> kind.choose.accept(chosen == null || chosen.isEmpty() ? null : chosen),
                "",
                true,
                options,
                name -> name.isEmpty() ? "es.physics.profiles.none" : name);
        row.setTips("es.physics.profiles." + kind.key + ".current.tips");
        row.setId("es_physics_profile_" + kind.key + "_current");
        return ConfiguratorLayouts.shrinkLabel(row);
    }

    /**
     * UE's Rename: the current profile's name, renamed once it is typed (Enter or leaving the field, as UE commits); one the
     * list already has is refused (UE's "Profile already exists") and the field shows the name again.
     */
    private Configurator nameRow(Kind kind) {
        TextField field = CommitTextRow.field(
                () -> {
                    String current = kind.current.get();
                    return current == null ? "" : current;
                },
                kind.rename::test);
        field.setId("es_physics_profile_" + kind.key + "_name_field");
        Configurator row = new Configurator("es.physics.profiles.name");
        row.addInlineChild(field);
        row.setTips("es.physics.profiles.name.tips");
        row.setId("es_physics_profile_" + kind.key + "_name");
        return ConfiguratorLayouts.shrinkLabel(row);
    }

    private Button button(Kind kind, String action, Action does) {
        Button button = new Button();
        button.setText("es.physics.profiles." + action)
                .setOnClick(e -> does.run.getAsBoolean())
                .setId("es_physics_profile_" + kind.key + "_" + action);
        button.style(style ->
                style.tooltips(Component.translatable("es.physics.profiles." + kind.key + "." + action + ".tips")));
        button.layout(l -> l.flex(1));
        boolean[] shown = {true};
        enablers.add(() -> {
            boolean can = does.can.getAsBoolean();
            if (can != shown[0]) {
                shown[0] = can;
                button.setActive(can);
            }
        });
        return button;
    }

    private static Configurator buttons(Button... buttons) {
        UIElement row = new UIElement();
        row.layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(2));
        row.addChildren(buttons);
        return new PanelConfigurator(row);
    }
}
