package com.lowdragmc.entitystudio.runtime.script;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * <b>A node setting's value, plus whether the author promoted it to a pin</b> — Unreal's {@code Pin}
 * dropdown in an anim node's Details (design doc 39 §8).
 *
 * <p>⚠️ Beside {@link GraphAuthoring} rather than beside the editor node that declares one, and the
 * architecture guard is what says so: this is the <b>shape a setting is stored in</b>, so every
 * authoring path has to know it — including the ones a dedicated server runs, which may not name
 * anything under {@code gui}. The UI that draws the switch stays in the editor
 * ({@code gui.editor.animgraph.nodes.PinnableOptions}); only the value lives here.
 *
 * <p>⚠️⚠️⚠️ <b>One option, not two.</b> The first version of this kept the flag in a second option
 * called {@code <id>$pin}. That was wrong in every direction it could be: two rows in the Details for
 * one idea, a stray boolean on the node's own header, two values to keep in step, and two things to
 * undo. A setting that can be pinned is <i>one</i> setting whose value happens to carry a mode — so
 * it is one option, with one codec and one configurator, exactly like {@code BoneName} is.
 *
 * <p>The value is kept while pinned and while not, which is what makes the switch lossless: turning
 * Pin off hands the setting back rather than resetting it, and a pinned-but-unwired port compiles to
 * the same thing the setting did.
 */
public record PinnableValue<T>(boolean pin, T value) {

    /** Not pinned, holding {@code value} — what {@code withDefaultValue} is given. */
    public static <T> PinnableValue<T> of(T value) {
        return new PinnableValue<>(false, value);
    }

    public PinnableValue<T> withPin(boolean pinned) {
        return new PinnableValue<>(pinned, value);
    }

    public PinnableValue<T> withValue(T newValue) {
        return new PinnableValue<>(pin, newValue);
    }

    /** Wraps a value codec. One shape on disk — a pinnable setting is always this record. */
    public static <T> Codec<PinnableValue<T>> codec(Codec<T> value) {
        return RecordCodecBuilder.create(instance -> instance.group(
                        Codec.BOOL.fieldOf("pin").forGetter(PinnableValue::pin),
                        value.fieldOf("value").forGetter(PinnableValue::value))
                .apply(instance, PinnableValue::new));
    }

    /** The value inside, or {@code raw} itself when it is not one of these. */
    public static Object unwrap(Object raw) {
        return raw instanceof PinnableValue<?> pinnable ? pinnable.value() : raw;
    }

    /** Whether {@code raw} is a pinned setting. Anything that is not one of these is not pinned. */
    public static boolean isPinned(Object raw) {
        return raw instanceof PinnableValue<?> pinnable && pinnable.pin();
    }
}
