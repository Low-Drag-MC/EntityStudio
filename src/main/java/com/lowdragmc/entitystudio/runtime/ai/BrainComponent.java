package com.lowdragmc.entitystudio.runtime.ai;

/**
 * <b>What decides what an AI does</b> — Unreal's {@code UBrainComponent} ({@code BrainComponent.h}), the part of it an AI
 * controller drives: the state tree component is one, as Unreal's {@code UStateTreeComponent} is. An AI controller finds the
 * one beside it as Unreal's finds its own ({@code FindComponentByClass<UBrainComponent>}).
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
