package com.lowdragmc.entitystudio.runtime.ai.perception;

/**
 * A sense asset's class defaults, kept beside its graph — the three {@code EditDefaultsOnly} flags Unreal shows in
 * the Details panel of a {@code UAISense_Blueprint}.
 *
 * @param notifyType                     whether its listeners are told every stimulus or only a change
 * @param wantsNewPawnNotification       whether its {@code On New Pawn} is told of every living body that comes in
 * @param autoRegistersAllPawnsAsSources whether every living body is a source of it
 */
public record ScriptSenseSettings(
        AISense.NotifyType notifyType, boolean wantsNewPawnNotification, boolean autoRegistersAllPawnsAsSources) {

    /** Unreal's defaults: every stimulus told, nothing else. */
    public static final ScriptSenseSettings NONE =
            new ScriptSenseSettings(AISense.NotifyType.ON_EVERY_PERCEPTION, false, false);

    public ScriptSenseSettings {
        notifyType = notifyType == null ? AISense.NotifyType.ON_EVERY_PERCEPTION : notifyType;
    }
}
