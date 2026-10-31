package com.lowdragmc.entitystudio.gui.editor.physics;

import net.minecraft.network.chat.Component;

/** Counted text for the physics asset editor: a key's {@code .one} for exactly one, so English reads "1 shape", not "1 shapes". */
final class PhysicsText {

    private PhysicsText() {
    }

    /** {@code key.one} when {@code count} is 1, else {@code key}; the count is the first argument of both. */
    static Component counted(String key, int count, Object... rest) {
        Object[] args = new Object[rest.length + 1];
        args[0] = count;
        System.arraycopy(rest, 0, args, 1, rest.length);
        return Component.translatable(count == 1 ? key + ".one" : key, args);
    }
}
