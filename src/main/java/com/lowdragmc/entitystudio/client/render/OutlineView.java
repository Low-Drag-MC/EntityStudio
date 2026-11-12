package com.lowdragmc.entitystudio.client.render;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * <b>What F3+B draws of ours, F3+V to change it</b> (doc 56 §20.13) — the user: "F3+B 显示的东西有些太多了". Vanilla's
 * hitboxes are F3+B's own and always there; ours are in three groups, each a question of its own, and seeing all of them at
 * once around a ragdoll with hair is a tangle. Each press the next; said in the chat, as vanilla's F3 combos say theirs.
 * Pressed with hitboxes hidden, F3+V shows them, in the view it is on. On this machine, for this session.
 */
public enum OutlineView {
    /** Everything below */
    ALL("es.outline_view.all"),
    /** Collision volumes and the attack windows swinging them: what hits and what is hit */
    COLLIDERS("es.outline_view.colliders"),
    /** Physics on a body: a pose source's bodies, a Rigid Body node's, Anim Dynamics chains */
    PHYSICS("es.outline_view.physics"),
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
