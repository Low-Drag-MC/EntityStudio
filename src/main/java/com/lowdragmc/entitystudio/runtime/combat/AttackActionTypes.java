package com.lowdragmc.entitystudio.runtime.combat;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/**
 * <b>The kinds of {@link AttackAction}</b> — what the add button under an attack's More Actions lists
 * (doc 41 §14). Open: an addon registers a kind the same way a built-in would, and it appears in the
 * same menu.
 *
 * <p>By id: a saved action is its kind's id and its fields, and this is what turns the id back into an
 * object. A kind this build has not got still loads — as an {@link UnknownAttackAction} that keeps its
 * bytes and does nothing — so a window made with an addon is not damaged by opening it without one.
 *
 * <p>⚠️ <b>Register on both sides, at mod construction.</b> The actions run on the server but the asset
 * is read on both, and a kind registered from its own class's static initialiser is known only once
 * something has loaded that class — which the first window to name it will not have done.
 */
public final class AttackActionTypes {

    /**
     * One kind.
     *
     * @param id      {@code namespace:path} — what the file stores; a kind nothing registered keeps whatever
     *                the file said, since it is only ever written back
     * @param factory a fresh action with its fields at their defaults
     */
    public record Type<A extends AttackAction>(String id, Supplier<A> factory) {

        public Type {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(factory, "factory");
        }

        public A create() {
            return factory.get();
        }

        /** The lang key of the kind's name: {@code es.attack_action.<namespace>.<path>}. */
        public String langKey() {
            return "es.attack_action." + id.replace(':', '.');
        }

        /** The kind's name, in the add menu and over its rows — the id when nobody translated it. */
        public Component displayName() {
            return Component.translatableWithFallback(langKey(), id);
        }
    }

    private static final Map<String, Type<?>> BY_ID = new ConcurrentHashMap<>();
    private static final List<Type<?>> ORDERED = new CopyOnWriteArrayList<>();

    private AttackActionTypes() {
    }

    /**
     * Registers a kind; returns the one already registered under that id if it makes the same class.
     *
     * @throws IllegalArgumentException for an id that is not {@code namespace:path}
     * @throws IllegalStateException    for an id another class has — handing that kind back would save one
     *                                  class's actions under the id and load the other's, their fields lost
     */
    public static <A extends AttackAction> Type<A> register(String id, Supplier<A> factory) {
        Type<A> type = new Type<>(id, factory);
        if (id.indexOf(':') <= 0) {
            throw new IllegalArgumentException("an attack action id is namespace:path, got '" + id + "'");
        }
        Type<?> existing = BY_ID.putIfAbsent(id, type);
        if (existing == null) {
            ORDERED.add(type);
            return type;
        }
        Class<?> theirs = existing.create().getClass();
        Class<?> ours = factory.get().getClass();
        if (theirs != ours) {
            throw new IllegalStateException("the attack action id '" + id + "' is " + theirs.getName()
                    + "'s already, not " + ours.getName() + "'s");
        }
        @SuppressWarnings("unchecked")
        Type<A> same = (Type<A>) existing;
        return same;
    }

    @Nullable
    public static Type<?> byId(String id) {
        return BY_ID.get(id);
    }

    /** Every registered kind, in registration order — the add menu's order. */
    public static List<Type<?>> all() {
        return Collections.unmodifiableList(ORDERED);
    }

    /** The action {@code data} describes: of the kind {@code id} names, or one that keeps it for later. */
    static AttackAction load(String id, CompoundTag data) {
        Type<?> type = BY_ID.get(id);
        AttackAction action = type == null ? new UnknownAttackAction(id) : type.create();
        action.load(data);
        return action;
    }
}
