package com.lowdragmc.entitystudio.client.render;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * What F3+B draws of ours, F3+V to change it (doc 56 §20.13). Vanilla's hitboxes are F3+B's own and always there; ours
 * are in four groups, each answering its own question, and all of them at once around a ragdoll with hair is a
 * tangle. Each press moves to the next view and says so in the chat, as vanilla's F3 combos do. Pressed with hitboxes
 * hidden, F3+V shows them in the current view. Per machine, for this session.
 */
public enum OutlineView {
    /** Everything below */
    ALL("es.outline_view.all"),
    /** Collision volumes and the attack windows swinging them: what hits and what is hit */
    COLLIDERS("es.outline_view.colliders"),
    /** Physics on a body: a pose source's bodies, a Rigid Body node's, Anim Dynamics chains */
    PHYSICS("es.outline_view.physics"),
    /**
     * Cloth: the simulated surface and what it hits ({@link ClothOutlines}), and whichever other views
     * {@code /es cloth show} has added. A view of its own, as a cape's mesh over a ragdoll's bodies is a tangle
     */
    CLOTH("es.outline_view.cloth"),
    /** Where the animation is bent to: feet placed on the ground, warp targets */
    ANIMATION("es.outline_view.animation"),
    /** Vanilla's hitboxes only */
    VANILLA("es.outline_view.vanilla");

    private static OutlineView current = ALL;

    private final String key;

    OutlineView(String key) {
        this.key = key;
    }

    public static OutlineView current() {
        return current;
    }

    public static void set(OutlineView view) {
        current = view;
    }

    public boolean colliders() {
        return this == ALL || this == COLLIDERS;
    }

    public boolean physics() {
        return this == ALL || this == PHYSICS;
    }

    public boolean animation() {
        return this == ALL || this == ANIMATION;
    }

    public boolean cloth() {
        return this == ALL || this == CLOTH;
    }

    /** F3+V: hitboxes shown in this view, else the next view; said in the chat. */
    public static Component cycle() {
        Minecraft minecraft = Minecraft.getInstance();
        var dispatcher = minecraft.getEntityRenderDispatcher();
        if (!dispatcher.shouldRenderHitBoxes()) {
            dispatcher.setRenderHitBoxes(true);
        } else {
            OutlineView[] views = values();
            current = views[(current.ordinal() + 1) % views.length];
        }
        Component message = Component.translatable(current.key);
        // vanilla's KeyboardHandler.debugFeedbackTranslated, which is private
        minecraft
                .gui
                .getChat()
                .addMessage(Component.empty()
                        .append(Component.translatable("debug.prefix")
                                .withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD))
                        .append(CommonComponents.SPACE)
                        .append(message));
        return message;
    }
}
