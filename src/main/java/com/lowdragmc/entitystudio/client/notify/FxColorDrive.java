package com.lowdragmc.entitystudio.client.notify;

import com.lowdragmc.entitystudio.client.fx.FxPropertyTypes;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.math.HDRColor;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunction;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.NumberFunctionConfig;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.color.Color;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.color.Gradient;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.color.HDRColorFunction;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.color.HDRConstantColor;
import com.lowdragmc.photon.client.gameobject.emitter.data.number.color.HDRGradient;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector4f;

/**
 * <b>A colour animated over a notify window — as Photon's own colour or gradient</b>, the colour half
 * of {@link FxDrive} (doc 27 §10.2.1).
 *
 * <p>A Photon colour slot ({@code startColor}, {@code colorOverLifetime.color}, a beam's colour…)
 * holds a {@code NumberFunction}, and the ones that mean "a colour" are exactly the four this offers:
 * {@link Color} and {@link HDRConstantColor} (one colour, a swatch) and {@link Gradient} and
 * {@link HDRGradient} (a strip of stops). The <b>author edits them with Photon's own control</b> —
 * the field below is annotated the way every emitter's colour field is, so LDLib2's configurator
 * parser hands it to {@code NumberFunctionConfigurator} and each function draws its own editor
 * ({@code Gradient.createConfigurator} → {@code GradientColorConfigurator}).
 *
 * <p>⭐ <b>Why a gradient needs no conversion at all:</b> {@code Gradient.get(t)} is
 * {@code gradientColor.getColor(t)} — a function of {@code 0..1}. The window's progress <i>is</i>
 * that {@code t}. So "a colour over the window" is Photon's gradient, sampled where the window has
 * got to, with nothing in between.
 *
 * <p>⚠️ This replaced four float curves, one per channel. The author threw that out — <i>"curve 设置
 * 颜色太反直觉了吧。你不能都直接复用 photon 的组件吗？"</i> — and they were right: a colour is not four
 * numbers an author wants to keyframe, and Photon already has the widget for it.
 *
 * <p>⚠️ <b>Client only, and never loaded headless.</b> {@code NumberFunction}'s static initialiser
 * builds a codec from a Minecraft registry, so this class must not be touched outside a running
 * game. {@link FxDrive#load} reaches it only for a tag that says {@code color}; the numeric half
 * ({@link FxPropertyDrive}) names no Photon type at all.
 *
 * <p>Mutable, unlike its numeric sibling: Photon's gradient control edits the function <b>in
 * place</b> and then hands it back, so a record would be copied out from under the widget.
 */
public final class FxColorDrive implements FxDrive {

    /** Photon's own seed argument; a colour function that is not random ignores it. */
    private static final Supplier<Float> NO_SEED = () -> 0f;

    private final String object;
    private final String property;

    /**
     * ⚠️ The annotation is what makes this Photon's widget rather than ours: the same
     * {@code @NumberFunctionConfig} an emitter's own colour field carries, so the row gets the type
     * dropdown and each type's editor for free.
     *
     * <p>The four types are the colour ones that mean something over a <b>window</b>. Photon's random
     * colours are deliberately not among them: they are per-particle randomness, and sampled once a
     * tick by a window they would read as a colour that flickers.
     *
     * <p>{@code defaultValue} is an ARGB int in disguise ({@code Color.loadConfig} casts it), and
     * {@code -1} is opaque white — what a freshly switched type starts at before
     * {@link #seeded} replaces it with the slot's own colour.
     *
     * <p>⚠️ {@code persisted = false} for the same reason {@code TimedPhotonFxNotify.attach} carries
     * it: a {@code NumberFunction} has no default codec that works outside a running game, so it is
     * written by hand in {@link #save} and anything that walked this class for persisted fields would
     * fail with "No payload found for NumberFunction".
     */
    @Configurable(name = "es.notify.drive_color", tips = "es.notify.drive_color.tips", persisted = false)
    @NumberFunctionConfig(
            types = {Color.class, Gradient.class, HDRConstantColor.class, HDRGradient.class},
            defaultValue = -1)
    @Nullable
    private NumberFunction color;

    public FxColorDrive(String object, String property, @Nullable NumberFunction color) {
        this.object = object == null ? "" : object;
        this.property = property == null ? "" : property;
        this.color = color;
    }

    /**
     * A drive holding the slot's <b>own authored colour</b>, so adding a row changes nothing until the
     * author touches it — and of the kind the slot is, so an HDR slot keeps its intensity rather than
     * being quietly dimmed to 1 by a plain colour.
     */
    public static FxColorDrive seeded(String object, String property, HDRColor authored, boolean hdr) {
        return new FxColorDrive(
                object, property, hdr ? new HDRConstantColor(authored.copy()) : new Color(authored.toARGB()));
    }

    @Override
    public String object() {
        return object;
    }

    @Override
    public String property() {
        return property;
    }

    @Nullable
    public NumberFunction color() {
        return color;
    }

    @Override
    public boolean isComplete() {
        return !object.isEmpty() && !property.isEmpty() && color != null;
    }

    /**
     * Five for an HDR colour, four otherwise — see {@link FxDrive#channelCount}.
     *
     * <p>⚠️ The counts are {@link FxPropertyTypes}', not ours: the door this is pushed through
     * ({@code PhotonFxInstance.drive}) checks the width against those same two constants, and a
     * second copy of the number here would reject every colour the day one of them moved.
     */
    @Override
    public int channelCount() {
        return color instanceof HDRColorFunction ? FxPropertyTypes.HDR_COLOR_CHANNELS : FxPropertyTypes.COLOR_CHANNELS;
    }

    @Override
    public FxColorDrive retargeted(String object, String property) {
        return new FxColorDrive(object, property, color);
    }

    /**
     * Samples the colour where the window has got to and writes it.
     *
     * <p>An HDR function is sampled unclamped and split back into a colour plus an intensity, which
     * is Photon's own storage convention ({@code ColorPropertyType.captureHDRColor}); anything else
     * is an ARGB.
     *
     * <p>⚠️ What reaches the slot is a <b>static</b> colour for this moment, not the gradient itself.
     * A gradient in a colour slot means "over each particle's own life", which is a different thing
     * from "over this window" — and writing one there would hand the emitter our envelope to spend
     * per particle. Photon does the same when its timeline samples a colour
     * ({@code ColorAnimatedProperty.sampleFunction}).
     */
    @Override
    public boolean push(FxHandle fx, float progress, float[] out) {
        if (!isComplete() || out.length < channelCount()) {
            return false;
        }
        HDRColor sampled = sample(progress);
        out[0] = sampled.getR();
        out[1] = sampled.getG();
        out[2] = sampled.getB();
        out[3] = sampled.getA();
        if (channelCount() > FxPropertyTypes.COLOR_CHANNELS) {
            out[FxPropertyTypes.COLOR_CHANNELS] = sampled.getIntensity();
        }
        return fx.drive(object, property, out, channelCount());
    }

    /** The colour at {@code progress} through the window. */
    public HDRColor sample(float progress) {
        if (color instanceof HDRColorFunction hdr) {
            Vector4f premultiplied = new Vector4f();
            hdr.sampleHDR(progress, NO_SEED, premultiplied);
            return HDRColor.fromPremultiplied(premultiplied);
        }
        Number argb = color == null ? null : color.get(progress, NO_SEED);
        return argb == null ? HDRColor.white() : HDRColor.fromARGB(argb.intValue());
    }

    // ---- the file

    /**
     * ⚠️ The function is written through Photon's own codec, as {@code attach} is: it is registered
     * by Photon's plugin and only on a client, so nothing else can read or write one.
     */
    @Override
    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString(KIND, COLOR_KIND);
        tag.putString("object", object);
        tag.putString("property", property);
        if (color != null) {
            NumberFunction.CODEC
                    .encodeStart(NbtOps.INSTANCE, color)
                    .result()
                    .ifPresent(encoded -> tag.put("color", encoded));
        }
        return tag;
    }

    static FxColorDrive load(CompoundTag tag) {
        NumberFunction color = tag.contains("color")
                ? NumberFunction.CODEC
                        .parse(NbtOps.INSTANCE, tag.get("color"))
                        .result()
                        .orElse(null)
                : null;
        return new FxColorDrive(tag.getString("object"), tag.getString("property"), color);
    }
}
