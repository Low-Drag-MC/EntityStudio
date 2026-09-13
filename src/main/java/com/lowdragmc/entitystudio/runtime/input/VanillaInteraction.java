package com.lowdragmc.entitystudio.runtime.input;

import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.Nullable;

/**
 * <b>One thing vanilla does when the player clicks</b>, so that a prefab can turn it off.
 *
 * <p>A character wearing a prefab is animating a sword swing and breaking a block with the same left
 * click, and nothing in the animation framework has anything to say about that: vanilla's click
 * handling is in front of everything we do. These are the names an author suppresses, declared on the
 * {@linkplain InputContextDef input context} that is live while the prefab is on.
 *
 * <h2>Why exactly these, and why they are shaped this way</h2>
 *
 * <p><b>Each value is one (button, what it is pointing at) pair</b>, because that is exactly what the
 * one place a client can still stop a click knows. Vanilla fires
 * {@code InputEvent.InteractionKeyMappingTriggered} before it looks at the hit result and before it
 * has sent anything ({@code Minecraft.startAttack} / {@code startUseItem} / {@code pickBlock}), and
 * every later hook — {@code PlayerInteractEvent.RightClickBlock}, {@code AttackEntityEvent},
 * {@code EntityInteract} — is reached <b>after</b> the packet is already on the wire
 * ({@code MultiPlayerGameMode.attack} sends first; {@code startPrediction} returns the packet whether
 * or not the event cancelled anything). So a client-side suppression that hooked those would stop the
 * client's own copy of the interaction and let the server perform it anyway: the block would come back
 * a tick later, and the desync would point at the network.
 *
 * <p>⚠️ <b>The hit result is therefore the whole vocabulary.</b> "Break a block" and "attack an
 * entity" are separable because vanilla's dispatcher has not branched yet and this can read
 * {@code Minecraft.hitResult} itself — but "use an item" and "use a block" are <i>one</i> click when
 * the player is pointing at a block, because vanilla decides between them by trying the block first
 * and falling through. Suppressing {@link #USE_BLOCK} therefore also stops the item use vanilla would
 * have fallen through to <b>at a block</b>; {@link #USE_ITEM} is the same click aimed at nothing,
 * which is how a potion is drunk or a snowball thrown. Said here rather than left to be discovered.
 *
 * <p>⚠️ <b>Client-side, and that is not a shortcut.</b> An input context resolves through
 * {@code PrefabAssets.client()} and a dedicated server cannot read one, so suppression is decided on
 * the machine with the keyboard — which is also where Unreal decides it (the input component on the
 * {@code APlayerController}; a server never hears about a key). Cancelling the click means the packet
 * is never sent, so nothing has to be undone on either end.
 *
 * <p>⚠️ <b>An interaction already under way is not interrupted.</b> A bow being drawn when the prefab
 * arrives finishes on release, because what is suppressed is the click that <i>starts</i> something.
 * Yanking a use out from under the player would be a second kind of state to unwind and nobody has
 * asked for it.
 */
public enum VanillaInteraction {

    /** Left click at a block: start, and keep, breaking it. */
    BREAK_BLOCK("es.input.suppress.break_block"),

    /** Left click at an entity: vanilla's melee attack, damage and knockback included. */
    ATTACK_ENTITY("es.input.suppress.attack_entity"),

    /**
     * Left click at nothing — vanilla's empty swing ({@code LeftClickEmpty}).
     *
     * <p>Its own value because it is the common case for a character whose light attack <i>is</i> the
     * left button: the swing that misses is the one an author most wants vanilla to keep out of.
     */
    SWING_AT_NOTHING("es.input.suppress.swing_at_nothing"),

    /**
     * Right click at a block: opening it, and placing against it.
     *
     * <p>⚠️ Also the item use vanilla falls through to at a block — see the class note.
     */
    USE_BLOCK("es.input.suppress.use_block"),

    /** Right click at an entity: mounting, trading, feeding, leashing. */
    INTERACT_ENTITY("es.input.suppress.interact_entity"),

    /** Right click at nothing: eating, drinking, drawing a bow, throwing. */
    USE_ITEM("es.input.suppress.use_item"),

    /** Middle click: the creative "give me that block". */
    PICK_BLOCK("es.input.suppress.pick_block");

    private final String label;

    VanillaInteraction(String label) {
        this.label = label;
    }

    /**
     * The translation key for this interaction's row in the inspector.
     *
     * <p>⚠️ A literal per constant rather than a name derived from {@link #name()}: a computed key is
     * invisible to {@code LangCoverageTest}, which scans literals, so a derived one would be a row
     * drawn to an author as {@code es.input.suppress.whatever} with every test green.
     */
    public String label() {
        return label;
    }

    /**
     * What a left click is about to do, from what the player is pointing at.
     *
     * <p>{@code null} is vanilla's own "no hit result", which it logs about and treats as a miss.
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
