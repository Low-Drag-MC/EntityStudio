package com.lowdragmc.entitystudio.runtime.ai.perception;

/**
 * <b>A sense asset's class defaults</b> — what Unreal shows in the Details panel of a {@code UAISense_Blueprint}
 * ({@code AISense.h:24-37}, the three {@code EditDefaultsOnly} flags), kept beside its graph.
 *
 * @param notifyType                     whether its listeners are told every stimulus or only a change
 * @param wantsNewPawnNotification       whether its {@code On New Pawn} is told of every living body that comes in
 * @param autoRegistersAllPawnsAsSources whether every living body is a source of it
 */
public record ScriptSenseSettings(AISense.NotifyType notifyType, boolean wantsNewPawnNotification,
                                  boolean autoRegistersAllPawnsAsSources) {

    /** Unreal's defaults: every stimulus told, nothing else. */
    public static final ScriptSenseSettings NONE = new ScriptSenseSettings(AISense.NotifyType.ON_EVERY_PERCEPTION,
            false, false);

    public ScriptSenseSettings {
        notifyType = notifyType == null ? AISense.NotifyType.ON_EVERY_PERCEPTION : notifyType;
    }
}
