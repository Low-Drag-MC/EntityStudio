package com.lowdragmc.entitystudio.core.notify;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The registry of {@link NotifyType}s — the set of classes Unreal's notify class picker would list
 * ({@code PersonaUtils::MakeNewNotifyPicker}, {@code PersonaUtils.cpp:198-260}).
 *
 * <p><b>Two bootstraps, on purpose.</b> The kinds that need nothing but {@code core} and
 * {@code runtime} — named, montage, script — are registered on both sides at mod construction
 * ({@code RuntimeNotifyTypes}). The kinds that play a sound or an effect are <b>client classes</b>
 * and are registered by the client only: a dedicated server never learns their ids, loads a montage
 * that carries them as {@link UnknownNotify}s, and never touches a particle engine it does not
 * have. That is the client/server split the user asked for, and it is why nothing here is an enum.
 *
 * <p>Registration is idempotent by id, so a type's own static initialiser and a bootstrap may both
 * register it in either order. Reads are lock-free; the ordered list is what the menus show, in
 * registration order.
 */
public final class NotifyTypes {

    private static final Map<String, NotifyType<?>> BY_ID = new ConcurrentHashMap<>();
    private static final List<NotifyType<?>> ORDERED = new CopyOnWriteArrayList<>();

    private NotifyTypes() {
    }

    /**
     * Registers a type; returns the one already registered under that id if there is one.
     *
     * @throws IllegalStateException if the id is taken by a type of another kind — two builds
     *                               disagreeing on whether {@code es:x} is a window is not a thing
     *                               that can be papered over
     */
    public static <N extends Notify> NotifyType<N> register(NotifyType<N> type) {
        NotifyType<?> existing = BY_ID.putIfAbsent(type.id(), type);
        if (existing == null) {
            ORDERED.add(type);
            return type;
        }
        if (existing.kind() != type.kind()) {
            throw new IllegalStateException("notify type '" + type.id() + "' is already registered as "
                    + existing.kind() + ", cannot re-register as " + type.kind());
        }
        @SuppressWarnings("unchecked")
        NotifyType<N> same = (NotifyType<N>) existing;
        return same;
    }

    @Nullable
    public static NotifyType<?> byId(String id) {
        return BY_ID.get(id);
    }

    public static boolean has(String id) {
        return BY_ID.containsKey(id);
    }

    /** Every registered type, in registration order. */
    public static Collection<NotifyType<?>> all() {
        return Collections.unmodifiableList(ORDERED);
    }

    /** The types the editor offers on {@code source} for one kind — what one "Add Notify..." submenu lists. */
    public static List<NotifyType<?>> placeable(NotifySource source, NotifyKind kind) {
        List<NotifyType<?>> found = new ArrayList<>();
        for (NotifyType<?> type : ORDERED) {
            if (type.kind() == kind && type.canBePlaced(source)) {
                found.add(type);
            }
        }
        return found;
    }

    /** Every registered id, in registration order — for the tests that pin the built-in set. */
    public static List<String> ids() {
        List<String> ids = new ArrayList<>(ORDERED.size());
        for (NotifyType<?> type : ORDERED) {
            ids.add(type.id());
        }
        return ids;
    }
}
