package com.lowdragmc.entitystudio.runtime.preload;

import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKind;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.jetbrains.annotations.Nullable;

/**
 * What each asset kind and each object — a component, a notify, a state tree node — needs before its first use: what a
 * preload walks.
 *
 * <p>An object's {@code @ESAssetRef} fields are walked for it, so one that only names assets needs nothing registered.
 * Anything more — what a kind's value names in turn (a montage's clips and effects), work on the game thread (a mesh's
 * upload) — is registered here, from common setup, or from client setup for what only a client does. An add-on
 * registers for its own kinds and classes the same way.
 */
public final class Preloads {

    /** What one asset needs in turn, once loaded: called on the thread that loaded it, which may be a worker. */
    @FunctionalInterface
    public interface Walker<T> {
        void walk(T value, String ref, PreloadContext context);
    }

    /** What one object needs beyond its {@code @ESAssetRef} fields. Called with the asset's own object: read it only. */
    @FunctionalInterface
    public interface ObjectWalker<T> {
        void walk(T object, PreloadContext context);
    }

    private static final Map<ESAssetKind<?>, List<Walker<?>>> KINDS = new ConcurrentHashMap<>();
    private static final Map<Class<?>, List<ObjectWalker<?>>> OBJECTS = new ConcurrentHashMap<>();
    private static final Map<ESAssetKind<?>, Boolean> GAME_THREAD_KINDS = new ConcurrentHashMap<>();
    private static final Map<Class<?>, List<RefField>> REF_FIELDS = new ConcurrentHashMap<>();
    private static final Map<Class<?>, List<Class<?>>> SUPERTYPES = new ConcurrentHashMap<>();

    private record RefField(Field field, ESAssetKind<?> kind) {}

    private Preloads() {}

    /** Adds what an asset of {@code kind} needs in turn. Several may be registered; each is called. */
    public static <T> void kind(ESAssetKind<T> kind, Walker<? super T> walker) {
        KINDS.computeIfAbsent(kind, k -> new CopyOnWriteArrayList<>()).add(walker);
    }

    /**
     * Adds what an object of {@code type} — or of a subclass, or implementing it — needs beyond its {@code @ESAssetRef}
     * fields.
     */
    public static <T> void object(Class<T> type, ObjectWalker<? super T> walker) {
        OBJECTS.computeIfAbsent(type, k -> new CopyOnWriteArrayList<>()).add(walker);
    }

    /**
     * Loads {@code kind} on the game thread rather than a worker: a kind whose loading builds something only the game
     * thread may touch (a UI), or compiles a graph.
     */
    public static void loadOnGameThread(ESAssetKind<?> kind) {
        GAME_THREAD_KINDS.put(kind, Boolean.TRUE);
    }

    static boolean loadsOnGameThread(ESAssetKind<?> kind) {
        return GAME_THREAD_KINDS.containsKey(kind);
    }

    @SuppressWarnings("unchecked")
    static <T> void walkAsset(ESAssetKind<T> kind, Object value, String ref, PreloadContext context) {
        List<Walker<?>> walkers = KINDS.get(kind);
        if (walkers == null) {
            return;
        }
        for (Walker<?> walker : walkers) {
            ((Walker<T>) walker).walk(kind.cast(value), ref, context);
        }
    }

    /** Walks one object: its {@code @ESAssetRef} fields, then what is registered for its class and its supertypes. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void walkObject(@Nullable Object object, PreloadContext context) {
        if (object == null) {
            return;
        }
        for (RefField ref : REF_FIELDS.computeIfAbsent(object.getClass(), Preloads::scan)) {
            Object value;
            try {
                value = ref.field.get(object);
            } catch (IllegalAccessException e) {
                continue;
            }
            assetsOf(value, ref.kind, context);
        }
        for (Class<?> type : SUPERTYPES.computeIfAbsent(object.getClass(), Preloads::supertypes)) {
            List<ObjectWalker<?>> walkers = OBJECTS.get(type);
            if (walkers != null) {
                for (ObjectWalker walker : walkers) {
                    walker.walk(object, context);
                }
            }
        }
    }

    private static void assetsOf(Object value, ESAssetKind<?> kind, PreloadContext context) {
        if (value instanceof AssetRef ref) {
            context.asset(kind, ref.ref());
        } else if (value instanceof String ref) {
            context.asset(kind, ref);
        } else if (value instanceof Collection<?> values) {
            for (Object each : values) {
                assetsOf(each, kind, context);
            }
        } else if (value instanceof Object[] values) {
            for (Object each : values) {
                assetsOf(each, kind, context);
            }
        }
    }

    /** A class, its superclasses and every interface they implement, nearest first. */
    private static List<Class<?>> supertypes(Class<?> type) {
        Set<Class<?>> found = new LinkedHashSet<>();
        for (Class<?> at = type; at != null && at != Object.class; at = at.getSuperclass()) {
            found.add(at);
        }
        List<Class<?>> pending = new ArrayList<>(found);
        for (int i = 0; i < pending.size(); i++) {
            for (Class<?> implemented : pending.get(i).getInterfaces()) {
                if (found.add(implemented)) {
                    pending.add(implemented);
                }
            }
        }
        return List.copyOf(found);
    }

    /** A class's {@code @ESAssetRef} fields, its superclasses' included. */
    private static List<RefField> scan(Class<?> type) {
        List<RefField> found = new ArrayList<>();
        for (Class<?> at = type; at != null && at != Object.class; at = at.getSuperclass()) {
            for (Field field : at.getDeclaredFields()) {
                ESAssetRef annotation = field.getAnnotation(ESAssetRef.class);
                if (annotation == null || Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                // a prefab's kind is in no library's list (ESAssetKinds.byId does not know it)
                ESAssetKind<?> kind = ESAssetKinds.PREFAB_ID.equals(annotation.value())
                        ? ESAssetKinds.PREFAB
                        : ESAssetKinds.byId(annotation.value());
                if (kind == null) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                } catch (RuntimeException e) {
                    continue;
                }
                found.add(new RefField(field, kind));
            }
        }
        return List.copyOf(found);
    }
}
