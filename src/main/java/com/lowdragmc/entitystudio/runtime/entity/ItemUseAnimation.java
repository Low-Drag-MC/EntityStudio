package com.lowdragmc.entitystudio.runtime.entity;

import net.minecraft.world.item.UseAnim;

/**
 * How an item in use is held while it is used — Minecraft's own kinds ({@code UseAnim}), for a body to animate to (doc
 * 67 §6.5). {@link #OTHER} is a kind another mod adds or animates itself.
 */
public enum ItemUseAnimation {
    /** Not using anything, or something with no way of its own to be held. */
    NONE,
    EAT,
    DRINK,
    /** A shield raised. */
    BLOCK,
    BOW,
    /** A trident drawn back to throw. */
    SPEAR,
    CROSSBOW,
    SPYGLASS,
    TOOT_HORN,
    BRUSH,
    /** A kind Minecraft does not know: another mod's item, which animates itself. */
    OTHER;

    /** Minecraft's kind, as one of these. */
    public static ItemUseAnimation of(UseAnim anim) {
        return switch (anim) {
            case NONE -> NONE;
            case EAT -> EAT;
            case DRINK -> DRINK;
            case BLOCK -> BLOCK;
            case BOW -> BOW;
            case SPEAR -> SPEAR;
            case CROSSBOW -> CROSSBOW;
            case SPYGLASS -> SPYGLASS;
            case TOOT_HORN -> TOOT_HORN;
            case BRUSH -> BRUSH;
            default -> OTHER;
        };
    }
}
