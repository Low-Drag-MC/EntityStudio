package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.ArrayList;
import java.util.List;

/**
 * One curve, as a row of a list — Unreal's {@code TArray<FName>} of curve names ({@code FilteredCurves} on the
 * Inertialization and Dead Blending nodes). A row list like {@link WarpBoneRow}'s, so it adds, removes and re-orders
 * like every other list on a node.
 */
public final class CurveNameRow {

    /** The curve this row names. */
    @Configurable(name = "es.curve_name_row.curve", tips = "es.curve_name_row.curve.tips")
    public String curve = "";

    public static CurveNameRow parse(String text) {
        return SettingsRowCodec.parse(text, new CurveNameRow());
    }

    public static String write(CurveNameRow row) {
        return SettingsRowCodec.write(row);
    }

    /** The non-blank names of a packed list ({@code ;}-separated rows). */
    public static List<String> names(String packed) {
        List<String> names = new ArrayList<>();
        if (packed == null || packed.isBlank()) {
            return names;
        }
        for (String part : packed.split(";")) {
            if (!part.isBlank()) {
                String name = parse(part.trim()).curve.trim();
                if (!name.isEmpty()) {
                    names.add(name);
                }
            }
        }
        return names;
    }
}
