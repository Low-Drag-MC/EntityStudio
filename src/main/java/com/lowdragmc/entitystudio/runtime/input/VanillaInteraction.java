package com.lowdragmc.entitystudio.runtime.input;

import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.Nullable;

/**
 * One thing vanilla does when the player clicks (or turns the wheel, {@link #SCROLL_HOTBAR}), so a prefab can turn it
 * off — otherwise the left click that swings a sword also breaks the block, because vanilla's click handling runs
 * before anything of ours. Suppressed through the {@linkplain InputContextDef input context} that is live while the
 * prefab is on.
 *
 * <p>Each value is one (button, what it points at) pair, because that is what the one place a client can still stop
 * a click knows. Vanilla fires {@code InputEvent.InteractionKeyMappingTriggered} before it sends anything; every later
 * hook ({@code PlayerInteractEvent.RightClickBlock}, {@code AttackEntityEvent}, {@code EntityInteract}) runs after
 * the packet is on the wire, so suppressing there would stop only the client's copy and the server would do it
 * anyway: the block comes back a tick later.
 *
 * <p>So the hit result is the whole vocabulary. Breaking a block and attacking an entity are separable (vanilla has
 * not branched yet, and this reads {@code Minecraft.hitResult} itself), but using a block and using an item are one
 * click at a block: vanilla tries the block and falls through. Suppressing {@link #USE_BLOCK} therefore also stops
 * the item use at a block; {@link #USE_ITEM} is the same click aimed at nothing.
 *
 * <p>Client-side, as in Unreal (the input component is on the {@code APlayerController}; a server never hears about
 * a key): a context resolves through {@code ESAssets.client()}, which a dedicated server cannot read, and a
 * cancelled click is never sent, so nothing needs undoing on either end.
 *
 * <p>An interaction already under way is not interrupted: only the click that starts one is suppressed, so a bow
 * being drawn when the prefab arrives finishes on release.
 */
public enum VanillaInteraction {

    /** Left click at a block: start, and keep, breaking it. */
    BREAK_BLOCK("es.input.suppress.break_block"),

    /** Left click at an entity: vanilla's melee attack, damage and knockback included. */
    ATTACK_ENTITY("es.input.suppress.attack_entity"),

    /**
     * Left click at nothing — vanilla's empty swing ({@code LeftClickEmpty}). Its own value because it is the common
     * case for a character whose light attack is the left button.
     */
    SWING_AT_NOTHING("es.input.suppress.swing_at_nothing"),

    /** Right click at a block: opening it, and placing against it. Also the item use at a block (see the class note). */
    USE_BLOCK("es.input.suppress.use_block"),

    /** Right click at an entity: mounting, trading, feeding, leashing. */
    INTERACT_ENTITY("es.input.suppress.interact_entity"),

    /** Right click at nothing: eating, drinking, drawing a bow, throwing. */
    USE_ITEM("es.input.suppress.use_item"),

    /** Middle click: the creative "give me that block". */
    PICK_BLOCK("es.input.suppress.pick_block"),

    /**
     * The wheel turning the hotbar to the next or previous slot. Not a click: stopped at
     * {@code InputEvent.MouseScrollingEvent}, which vanilla fires before it changes the slot, so the server never
     * hears of it. A spectator's wheel (its flying speed, its menu) is left alone.
     */
    SCROLL_HOTBAR("es.input.suppress.scroll_hotbar");

    private final String label;

    VanillaInteraction(String label) {
        this.label = label;
    }

    /**
     * The translation key for this interaction's row in the inspector. A literal per constant, not derived from
     * {@link #name()}: {@code LangCoverageTest} scans literals and would miss a computed key.
     */
    public String label() {
        return label;
    }

    /**
     * What a left click is about to do, from what the player is pointing at. {@code null} is vanilla's "no hit
     * result", which it treats as a miss.
     */
    public static VanillaInteraction forAttack(@Nullable HitResult.Type hit) {
        if (hit == HitResult.Type.ENTITY) {
            return ATTACK_ENTITY;
        }
        return hit == HitResult.Type.BLOCK ? BREAK_BLOCK : SWING_AT_NOTHING;
    }

    /** What a right click is about to do. See the class note on the block/item fall-through. */
    public static VanillaInteraction forUse(@Nullable HitResult.Type hit) {
        if (hit == HitResult.Type.ENTITY) {
            return INTERACT_ENTITY;
        }
        return hit == HitResult.Type.BLOCK ? USE_BLOCK : USE_ITEM;
    }
}
