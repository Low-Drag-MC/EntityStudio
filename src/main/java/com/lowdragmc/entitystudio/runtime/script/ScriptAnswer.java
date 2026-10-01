package com.lowdragmc.entitystudio.runtime.script;

import org.jetbrains.annotations.Nullable;

/**
 * <b>A run that is asked a question and has to answer it</b> — what Unreal's function overrides with a return
 * value are, {@code K2_ShouldAbilityRespondToEvent} among them: Java runs an entry with one of these as the run's
 * {@code extra}, the entry reads the question off it, and a {@code Return Node} on the way out writes the answer.
 *
 * <p>The extra rather than a pin, as {@code Hit} and a montage's callback are: the run is the frame, and nothing in
 * KilaGraph has to know a graph can give anything back (design doc 44 §3.2).
 *
 * <p>⚠️ A run that never reaches a {@code Return Node} has not answered, and the asker decides what that means —
 * Unreal's function returns its result pin's default, so a refusal for a yes/no.
 */
public final class ScriptAnswer {

    @Nullable
    private final Object question;
    @Nullable
    private Object answer;
    private boolean answered;

    public ScriptAnswer(@Nullable Object question) {
        this.question = question;
    }

    /** What the run is being asked about — the event, for Should Ability Respond To Event. */
    @Nullable
    public Object question() {
        return question;
    }

    /** The answer a {@code Return Node} gave; the last one, if a run reached more than one. */
    public void answer(@Nullable Object value) {
        answer = value;
        answered = true;
    }

    public boolean answered() {
        return answered;
    }

    @Nullable
    public Object value() {
        return answer;
    }

    /** The answer as a yes/no — no when the run never answered, or answered something else. */
    public boolean yes() {
        return answered && Boolean.TRUE.equals(answer);
    }
}
