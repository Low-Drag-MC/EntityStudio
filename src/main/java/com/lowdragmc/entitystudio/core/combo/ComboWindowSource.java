package com.lowdragmc.entitystudio.core.combo;

/**
 * <b>A combo window on a montage</b>, as the combo graph reads it ({@link ComboWindows}) — implemented by the notify that
 * draws one ({@code ComboWindowNotify}), which {@code core} cannot name.
 */
public interface ComboWindowSource {

    /** What the links that need a press inside it name it by ({@link ComboLink#window}). */
    String windowName();
}
