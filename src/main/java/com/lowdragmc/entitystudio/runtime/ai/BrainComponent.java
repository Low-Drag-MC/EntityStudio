package com.lowdragmc.entitystudio.runtime.ai;

/**
 * What decides what an AI does — the part of Unreal's {@code UBrainComponent} an AI controller drives. The state tree
 * component is one, as Unreal's {@code UStateTreeComponent} is. An AI controller finds the one beside it as Unreal's
 * does ({@code FindComponentByClass<UBrainComponent>}).
 */
public interface BrainComponent {

    /** Unreal's {@code StartLogic}. */
    void startLogic();

    /** Unreal's {@code RestartLogic}. */
    void restartLogic();

    /** Unreal's {@code StopLogic}: stopped until started again. */
    void stopLogic(String reason);

    /** Unreal's {@code Cleanup} — what an AI controller letting its body go asks of it. */
    void cleanup();

    /** Unreal's {@code PauseLogic}. */
    void pauseLogic(String reason);

    /** Unreal's {@code ResumeLogic}. */
    void resumeLogic(String reason);

    /** Unreal's {@code IsRunning}. */
    boolean isRunning();

    /** Unreal's {@code IsPaused}. */
    boolean isPaused();
}
