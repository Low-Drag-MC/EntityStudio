package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.physics.PhysicsChain;
import com.lowdragmc.entitystudio.gui.editor.curve.CurveFieldConfigurator;
import com.lowdragmc.entitystudio.gui.editor.curve.HeldCurve;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import java.lang.reflect.Field;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

/**
 * A chain's settings as rows — a chain's on the Chains page, and a chain preset's in its own tab — so the two read the same
 * and a preset is tuned with the rows it will be loaded into.
 */
final class ChainSettingsRows {

    /** In the page's order; the second swing only where the limits are ellipses */
    private static final String[] ROWS = {
        "shapeType",
        "thickness",
        "mass",
        "limitShape",
        "swing",
        "swing2",
        "twist",
        "stiffness",
        "stiffnessDamping",
        "gravityScale",
        "linearDamping",
        "angularDamping",
        "collidesWithOthers"
    };

    private static final String[] CURVES = {"thicknessAlong", "massAlong", "swingAlong", "twistAlong", "stiffnessAlong"
    };

    private ChainSettingsRows() {}

    /**
     * The settings' rows into {@code group}, read from and written to whatever {@code chain} gives each time.
     *
     * @param idSuffix tells this chain's rows from another's on one page
     */
    static void settings(
            ConfiguratorGroup group, Supplier<PhysicsChain> chain, FieldRows.Edits edits, String idSuffix) {
        for (String row : ROWS) {
            if (row.equals("swing2") && chain.get().limitShape != PhysicsChain.LimitShape.ELLIPSE) {
                continue;
            }
            group.addConfigurator(FieldRows.row(PhysicsChain.class, row, () -> List.of(chain.get()), edits, idSuffix));
        }
    }

    static ConfiguratorGroup curves(Supplier<PhysicsChain> chain, FieldRows.Edits edits, String idSuffix) {
        return PhysicsDetailsPanel.group(null, "es.physics.chain.along", true, along -> {
            for (String curve : CURVES) {
                along.addConfigurator(curveRow(chain, curve, edits, idSuffix));
            }
        });
    }

    /**
     * A setting's curve along the chain, the one every curve has (doc 53): edited in place on a working copy, each gesture
     * kept into the chain as one edit.
     */
    private static Configurator curveRow(
            Supplier<PhysicsChain> chain, String fieldName, FieldRows.Edits edits, String idSuffix) {
        Field field = FieldRows.field(PhysicsChain.class, fieldName);
        Configurable configurable = field.getAnnotation(Configurable.class);
        Component name = Component.translatable("es.physics.edit.set", Component.translatable(configurable.name()));
        // one a row: a working copy kept past a rebuild would write its steps under a row no longer shown, all one step
        CurveFieldConfigurator[] row = new CurveFieldConfigurator[1];
        HeldCurve held = HeldCurve.ofCopy(
                () -> read(field, chain.get()),
                curve -> edits.edit(name, row[0].editStep(), () -> write(field, chain.get(), curve)));
        row[0] = new CurveFieldConfigurator(configurable.name(), held::get, held::set);
        row[0].setTips(configurable.tips());
        row[0].setId("es_physics_chain_" + fieldName + "_" + idSuffix);
        return row[0];
    }

    private static RichCurve read(Field field, PhysicsChain chain) {
        try {
            return (RichCurve) field.get(chain);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(field.getName(), e);
        }
    }

    private static void write(Field field, PhysicsChain chain, RichCurve curve) {
        try {
            field.set(chain, curve);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(field.getName(), e);
        }
    }
}
