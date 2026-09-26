package com.lowdragmc.entitystudio.core.material;

/**
 * What a texture parameter points at: a texture by name, an <b>engine source</b>, or nothing.
 *
 * <p>An engine source is a texture the game supplies at draw time rather than a file — the
 * {@linkplain #PLAYER_SKIN skin of whoever is wearing the mesh} is the first. It is written here
 * as an id the client resolves per draw ({@code client/render/TextureSources}); the data says
 * <i>which</i> source, never what it currently is, because on two players it is two textures and
 * on two clients looking at the same body it may be two different ones again.
 *
 * <p>Unreal has no exact counterpart at the asset level — a skin there is a texture parameter a
 * {@code MaterialInstanceDynamic} sets per actor; Unity does it with a {@code MaterialPropertyBlock}.
 * Both put the decision in code. This puts it in the asset, so a built-in "player" material can
 * exist and be dragged onto a slot.
 */
public record TextureBinding(String ref) {

    /** No texture: the shader's default for the parameter (white, or nothing, as it declares). */
    public static final TextureBinding NONE = new TextureBinding("");

    /** The engine source id for the wearer's own skin. */
    public static final String PLAYER_SKIN_ID = "es:player_skin";
    public static final TextureBinding PLAYER_SKIN = new TextureBinding(PLAYER_SKIN_ID);

    /**
     * The engine source id for the picture of the World UI on the renderer's own object — the mesh
     * shows the interface, Unreal's widget render target on a material.
     */
    public static final String WORLD_UI_ID = "es:world_ui";
    public static final TextureBinding WORLD_UI = new TextureBinding(WORLD_UI_ID);

    /**
     * The engine source id for plain white — a material whose colour is its {@code Tint} alone, as an Unreal
     * material with a constant for its base colour: a reticle a script turns green or red.
     */
    public static final String WHITE_ID = "es:white";
    public static final TextureBinding WHITE = new TextureBinding(WHITE_ID);

    /** The prefix every engine source id carries; a name is anything else. */
    public static final String ENGINE_PREFIX = "es:";

    public TextureBinding {
        ref = ref == null ? "" : ref;
    }

    public static TextureBinding of(String ref) {
        return ref == null || ref.isEmpty() ? NONE : new TextureBinding(ref);
    }

    public boolean isEmpty() {
        return ref.isEmpty();
    }

    /** Supplied by the game at draw time rather than loaded by name. */
    public boolean isEngineSource() {
        return ref.startsWith(ENGINE_PREFIX);
    }

    public boolean isPlayerSkin() {
        return PLAYER_SKIN_ID.equals(ref);
    }

    public boolean isWorldUi() {
        return WORLD_UI_ID.equals(ref);
    }

    public boolean isWhite() {
        return WHITE_ID.equals(ref);
    }
}
