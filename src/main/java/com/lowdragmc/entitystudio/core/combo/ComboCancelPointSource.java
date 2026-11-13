package com.lowdragmc.entitystudio.core.combo;

/**
 * A combo move's cancel point on its montage, as the combo graph reads it ({@link ComboWindows#cancelPoint}) —
 * implemented by the notify that marks one ({@code ComboCancelPointNotify}), which {@code core} cannot name.
 */
public interface ComboCancelPointSource {

    /**
     * What a move playing the montage picks it by ({@code ComboMove.cancelPointName}) — empty for one no move needs to
     * tell apart from another.
     */
    String cancelPointName();
}
