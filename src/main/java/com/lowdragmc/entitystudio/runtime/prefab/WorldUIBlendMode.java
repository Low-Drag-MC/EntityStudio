package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.util.StringRepresentable;

/**
 * How a world UI's pixels are combined with what is already there — Unreal's
 * {@code EWidgetBlendMode}, same three answers.
 */
public enum WorldUIBlendMode implements StringRepresentable {

    /**
     * Every pixel of the canvas is written, transparency included.
     *
     * <p>The interface becomes a solid panel with the background colour filling whatever it did not
     * draw. Cheapest, and it writes depth, so things behind it are properly hidden.
     */
    OPAQUE("opaque"),

    /**
     * Fully transparent pixels are dropped, the rest are written solid — a cut-out.
     *
     * <p>⚠️ <b>No soft edges.</b> A pixel is in or out, so an antialiased glyph or a rounded corner
     * gets a hard, slightly ragged border. In exchange it writes depth like any solid surface and
     * never sorts wrongly against another one.
     */
    MASKED("masked"),

    /**
     * Blended by alpha — soft edges, and the default.
     *
     * <p>⚠️ Does <b>not</b> write depth, so two world UIs overlapping are drawn in whatever order
     * the buffer flushed them. That is the ordinary cost of translucency in this engine and the
     * reason the other two exist.
     */
    TRANSPARENT("transparent");

    private final String name;

    WorldUIBlendMode(String name) {
        this.name = name;
    }

    @Override
    public String getSerializedName() {
        return name;
    }
}
