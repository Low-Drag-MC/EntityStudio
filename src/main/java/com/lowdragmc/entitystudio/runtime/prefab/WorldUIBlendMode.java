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
     * Every pixel of the canvas is drawn, solid.
     *
     * <p>Wherever the interface drew nothing, the background colour shows — at full strength,
     * whatever its own alpha says, as Unreal forces it to one for this mode
     * ({@code UWidgetComponent::UpdateRenderTarget}). With the default transparent-black background
     * that is a black panel behind the interface.
     */
    OPAQUE("opaque"),

    /**
     * Pixels under a tenth alpha are dropped, the rest are drawn solid — a cut-out.
     *
     * <p>The background colour never shows, whatever its own alpha says: Unreal forces it to zero
     * for this mode, for the same reason — a cut-out with a solid backing is just an opaque panel.
     *
     * <p>⚠️ <b>No soft edges.</b> A pixel is in or out, so an antialiased edge comes out hard, and a
     * half-transparent element comes out solid — and darker, since the canvas stores colour already
     * multiplied by its alpha. In exchange it never needs sorting against another world UI.
     */
    MASKED("masked"),

    /**
     * Blended by alpha — soft edges, and the default.
     *
     * <p>⚠️ Vanilla's text render type with pre-multiplied blending, so it still drops pixels under a
     * tenth alpha and still writes depth where it draws. Each world UI is its own batch, so where two
     * overlap, whether the nearer one blends over the farther or hides it depends on which was drawn
     * first. The ordinary cost of translucency here, and the reason the other two exist.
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
