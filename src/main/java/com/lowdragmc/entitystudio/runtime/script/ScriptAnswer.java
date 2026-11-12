package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A run that is asked a question and has to answer it</b> — what Unreal's function overrides with a return
 * value are, {@code K2_ShouldAbilityRespondToEvent} and {@code K2_CanActivateAbility} among them: Java runs an entry with
 * one of these as the run's {@code extra}, the entry reads the question off it, and a {@code Return Node} on the way out
 * writes the answer.
 *
 * <p>The extra rather than a pin, as {@code Hit} and a montage's callback are: the run is the frame, and nothing in
 * KilaGraph has to know a graph can give anything back (design doc 44 §3.2).
 *
 * <p>⚠️ <b>The first {@code Return Node} reached answers</b>, as Unreal's function ends there. Unlike Unreal's, the
 * flow does not stop: a Sequence's later pins and a loop's later rounds still run, and only their Return Nodes are
 * ignored — so nothing with an effect belongs after one.
 *
 * <p>⚠️ A run that never reaches a {@code Return Node} has not answered, and the asker decides what that means —
 * Unreal's function returns its result pin's default, so a refusal for a yes/no.
 */
public final class ScriptAnswer {

    @Nullable
    private final Object question;

    @Nullable
    private Object answer;

    private final GameplayTagContainer relevantTags = new GameplayTagContainer();
    private boolean answered;

    public ScriptAnswer(@Nullable Object question) {
        this.question = question;
    }

    /** What the run is being asked about — the event, for Should Ability Respond To Event. */
    @Nullable
    public Object question() {
        return question;
    }

    /** The answer a {@code Return Node} gave — the first one reached; any after it are ignored. */
    public void answer(@Nullable Object value) {
        answer(value, null);
    }

    /**
     * The same, with the tags it gave as why — the {@code Relevant Tags} Unreal's {@code K2_CanActivateAbility} hands
     * back by reference: the first {@code Return Node}'s, as its answer is.
     */
    public void answer(@Nullable Object value, @Nullable GameplayTagContainer tags) {
        if (!answered) {
            answer = value;
            answered = true;
            relevantTags.addAll(tags);
        }
    }

    /** The answer as a yes/no — no when the run never answered, or answered something else. */
    public boolean yes() {
        return answered && Boolean.TRUE.equals(answer);
    }

    /** The tags the answer gave as why — empty when it gave none, or never answered. */
    public GameplayTagContainer relevantTags() {
        return relevantTags.immutable();
    }
}
