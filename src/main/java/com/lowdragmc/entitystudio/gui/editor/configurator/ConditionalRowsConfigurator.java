package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * <b>Rows drawn only while the condition they mean something under holds</b> — Unreal's {@code EditConditionHides}
 * on a condition that is not a choice of one enum, which {@code ConfiguratorSelectorConfigurator} already covers: a
 * checkbox ({@code bClearStackOnOverflow} only under {@code bDenyOverflowApplication}, {@code GameplayEffect.h:2309}),
 * a number ({@code bExecutePeriodicEffectOnApplication} and the period inhibition policy only for an effect with a
 * period, {@code GameplayEffectDetails.cpp:54-60}).
 *
 * <p>Asked every screen tick, as a row that updates itself reads its value: the condition changes wherever it is
 * written — its own row, an undo, a paste — and the rows follow. Built afresh each time they come back, so they read
 * what they edit as it is then. What they hold is not touched when they go: the value stays, as Unreal's does.
 */
public class ConditionalRowsConfigurator extends ConfiguratorGroup {

    private final BooleanSupplier shown;
    private final Consumer<ConfiguratorGroup> rows;
    private boolean built;

    /**
     * @param shown whether the rows are drawn — asked every screen tick
     * @param rows  adds the rows to the group it is handed
     */
    public ConditionalRowsConfigurator(BooleanSupplier shown, Consumer<ConfiguratorGroup> rows) {
        super("", false);
        this.shown = shown;
        this.rows = rows;
        hideTitle();
        reload(shown.getAsBoolean());
    }

    private void reload(boolean now) {
        built = now;
        removeAllConfigurators();
        if (now) {
            rows.accept(this);
        }
        // ⚠️ The rows' box goes, not this element: an element that is not displayed is not ticked
        // (UIElement.screenTick), and this one has to go on asking
        configuratorContainer.setDisplay(now && !getConfigurators().isEmpty());
    }

    @Override
    public void screenTick() {
        super.screenTick();
        boolean now = shown.getAsBoolean();
        if (now != built) {
            reload(now);
        }
    }
}
