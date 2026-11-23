package com.lowdragmc.entitystudio.runtime.camera;

import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * One number of a camera shake over the shake's length: plain, or — set up in an editor — one of Photon's number
 * functions (a curve, a random range), kept as Photon saves it.
 *
 * <p>Photon's functions exist on a client alone (their registry is a client's), so a server carries one unread and
 * never asks what it comes to; the client that plays the shake works it out ({@link #install}). Where nothing can — a
 * server, a test with no game — a function comes to 0.
 *
 * @param constant the number; 0 for a function
 * @param function a Photon {@code NumberFunction} as its {@code serializeWrapper} saves it; null for a plain number.
 *                 Not to be changed: copy it
 */
public record ShakeValue(float constant, @Nullable CompoundTag function) {

    public static final ShakeValue ZERO = new ShakeValue(0f, null);

    /** Works out saved functions: the client's. */
    @FunctionalInterface
    public interface Functions {
        /**
         * @param progress 0..1 through the shake
         * @param chance   0..1, the same at every moment of one playing: what a random range is picked by
         */
        float at(CompoundTag function, float progress, float chance);
    }

    @Nullable
    private static volatile Functions functions;

    /** From the client's setup; null takes it away again. */
    public static void install(@Nullable Functions installed) {
        functions = installed;
    }

    public ShakeValue {
        if (function != null) {
            constant = 0f;
            function = function.copy();
        } else if (!Float.isFinite(constant)) {
            constant = 0f;
        }
    }

    public static ShakeValue of(float number) {
        return number == 0f ? ZERO : new ShakeValue(number, null);
    }

    /** @param saved a Photon {@code NumberFunction} as its {@code serializeWrapper} saves it; copied */
    public static ShakeValue function(CompoundTag saved) {
        return new ShakeValue(0f, saved);
    }

    public boolean isConstant() {
        return function == null;
    }

    /**
     * What it comes to {@code progress} of the way through the shake.
     *
     * @param chance 0..1, the same at every moment of one playing
     */
    public float at(float progress, float chance) {
        if (function == null) {
            return constant;
        }
        Functions installed = functions;
        if (installed == null) {
            return 0f;
        }
        float value = installed.at(function, progress, chance);
        return Float.isFinite(value) ? value : 0f;
    }

    /** A plain number as a float, a function as its tag: {@link #read} tells them apart by the tag's type. */
    public void write(CompoundTag tag, String key) {
        if (function != null) {
            tag.put(key, function.copy());
        } else {
            tag.putFloat(key, constant);
        }
    }

    public static ShakeValue read(CompoundTag tag, String key) {
        return tag.get(key) instanceof CompoundTag saved ? function(saved) : of(tag.getFloat(key));
    }
}
