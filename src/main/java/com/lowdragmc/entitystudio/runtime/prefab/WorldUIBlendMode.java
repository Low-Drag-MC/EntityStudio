package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.util.StringRepresentable;

/**
 * How a world UI's pixels are combined with what is already there — Unreal's
 * {@code EWidgetBlendMode}, same three answers.
 *
 * <p>All three draw through vanilla's text shader, which does not shade by the normal, so an
 * interface is the same colour in every mode. With {@code depthTest} on, all three also write depth
 * wherever they draw; off, none of them does.
 */
public enum WorldUIBlendMode implements StringRepresentable {

    /**
     * Every pixel of the canvas is drawn, solid. Wherever the interface drew nothing the background colour shows at
     * full strength whatever its alpha, as Unreal forces it to one for this mode; with the default transparent-black
     * background, a black panel.
     */
    OPAQUE("opaque"),

    /**
     * Pixels under a tenth alpha are dropped, the rest drawn solid: a cut-out. The background colour never shows
     * whatever its alpha, as Unreal forces it to zero here (a cut-out with a solid backing is just an opaque panel).
     *
     * <p>No soft edges: an antialiased edge comes out hard, and a half-transparent element solid and darker, since
     * the canvas stores colour premultiplied by alpha. In exchange it never needs sorting against another world UI.
     */
    MASKED("masked"),

    /**
     * Blended by alpha: soft edges. The default.
     *
     * <p>Vanilla's text render type with premultiplied blending, so it still drops pixels under a tenth alpha and still
     * writes depth where it draws. Each world UI is its own batch, so where two overlap, whether the nearer blends over
     * the farther or hides it depends on draw order: the ordinary cost of translucency, and why the other two exist.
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
