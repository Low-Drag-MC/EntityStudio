package com.lowdragmc.entitystudio.gui.editor.configurator;

import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.utils.LocalizationUtils;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What an enum constant is called in a dropdown</b> — as a lang key for the selector to translate. A row may name
 * its constants itself ({@code <row key>.<CONSTANT>}, where one field's choices read differently from another's);
 * otherwise the enum's own {@code <enum class>.<CONSTANT>}, which is LDLib2's rule for every enum it draws
 * ({@link EnumAccessor#getEnumDisplayKey}) and Unreal's for a {@code UENUM} (its display names are keyed by the enum's
 * path); with neither, the constant's name.
 */
public final class EnumLabels {

    private EnumLabels() {
    }

    public static String key(@Nullable String rowKey, Enum<?> constant) {
        if (rowKey != null) {
            String own = rowKey + "." + constant.name();
            if (LocalizationUtils.exist(own)) {
                return own;
            }
        }
        return EnumAccessor.getEnumDisplayKey(constant);
    }
}
