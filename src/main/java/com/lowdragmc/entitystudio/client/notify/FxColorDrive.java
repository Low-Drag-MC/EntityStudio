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
 * A colour animated over a notify window as Photon's own colour or gradient — the colour half of {@link FxDrive}
 * (doc 27 §10.2.1).
 *
 * <p>A Photon colour slot ({@code startColor}, {@code colorOverLifetime.color}, a beam's colour…) holds a
 * {@code NumberFunction}, and the ones that mean "a colour" are the four this offers: {@link Color} and
 * {@link HDRConstantColor} (one colour) and {@link Gradient} and {@link HDRGradient} (a strip of stops). The author
 * edits them with Photon's own control: the field below is annotated as every emitter's colour field is, so LDLib2's
 * configurator parser hands it to {@code NumberFunctionConfigurator} and each function draws its own editor.
 *
 * <p>A gradient needs no conversion: {@code Gradient.get(t)} is a function of {@code 0..1}, and the window's progress
 * is that {@code t}.
 *
 * <p>This replaced four float curves, one per channel, on the owner's ruling ("curve 设置颜色太反直觉了吧。你不能都直接复用
 * photon 的组件吗？"): a colour is not four numbers an author wants to keyframe, and Photon already has the widget.
 *
 * <p>Client only, never loaded headless: {@code NumberFunction}'s static initialiser builds a codec from a Minecraft
 * registry. {@link FxDrive#load} reaches this only for a tag that says {@code color}; {@link FxPropertyDrive} names no
 * Photon type at all.
 *
 * <p>Mutable, unlike its numeric sibling: Photon's gradient control edits the function in place and then hands it
 * back, so a record would be copied out from under the widget.
 */
public final class FxColorDrive implements FxDrive {

    /** Photon's own seed argument; a colour function that is not random ignores it. */
    private static final Supplier<Float> NO_SEED = () -> 0f;

    private final String object;
    private final String property;

    /**
     * The same {@code @NumberFunctionConfig} an emitter's own colour field carries, so the row gets Photon's type
     * dropdown and each type's editor.
     *
     * <p>The four types are the colours that mean something over a window. Photon's random colours are deliberately
     * left out: they are per-particle randomness, and sampled by a window as it advances they would read as a colour
     * that flickers.
     *
     * <p>{@code defaultValue} is an ARGB int ({@code Color.loadConfig} casts it); {@code -1} is opaque white, what a
     * freshly switched type starts at.
     *
     * <p>{@code persisted = false} for the same reason as {@code TimedPhotonFxNotify.attach}: a {@code NumberFunction}
     * has no default codec that works outside a running game, so it is written by hand in {@link #save}, and anything
     * walking this class for persisted fields would fail with "No payload found for NumberFunction".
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
     * A drive holding the slot's own authored colour, so adding a row changes nothing until the author touches it —
     * and of the slot's kind, so an HDR slot keeps its intensity rather than being dimmed to 1 by a plain colour.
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
     * Five for an HDR colour, four otherwise — see {@link FxDrive#channelCount}. The counts are
     * {@link FxPropertyTypes}': {@code PhotonFxInstance.drive} checks the width against the same constants, and a
     * second copy here would reject every colour the day one of them moved.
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
     * Samples the colour where the window has got to and writes it. An HDR function is sampled unclamped and split
     * back into a colour plus an intensity, Photon's own storage convention
     * ({@code ColorPropertyType.captureHDRColor}); anything else is an ARGB.
     *
     * <p>What reaches the slot is a constant colour for this moment, not the gradient: a gradient in a colour slot
     * means "over each particle's own life", and writing one there would hand the emitter our envelope to spend per
     * particle. Photon's timeline samples a colour the same way ({@code ColorAnimatedProperty.sampleFunction}).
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
     * The function is written through Photon's own codec, as {@code attach} is: it is registered by Photon's plugin
     * and only on a client, so nothing else can read or write one.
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
