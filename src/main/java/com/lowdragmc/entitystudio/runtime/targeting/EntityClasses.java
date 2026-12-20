package com.lowdragmc.entitystudio.runtime.targeting;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.entity.Entity;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.ModFileScanData;
import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.Type;

/**
 * Entity classes by name, as a targeting preset saves them — {@code net.minecraft.world.entity.LivingEntity} — and the
 * ones there are to pick from: every class of the game and its mods that extends {@link Entity}, and the interfaces
 * those take on ({@code Enemy}), read from the mods' scan of their own classes so nothing is loaded to list them.
 */
public final class EntityClasses {

    private static final String ENTITY = Entity.class.getName();

    private static final String CLIENT = "net.minecraft.client.";

    private static final Map<String, Optional<Class<?>>> RESOLVED = new ConcurrentHashMap<>();

    @Nullable
    private static volatile List<String> all;

    private EntityClasses() {}

    /** The class of that name; null, said once, for one this game does not have. */
    @Nullable
    public static Class<?> resolve(String name) {
        return RESOLVED.computeIfAbsent(name, EntityClasses::load).orElse(null);
    }

    private static Optional<Class<?>> load(String name) {
        try {
            return Optional.of(Class.forName(name, false, EntityClasses.class.getClassLoader()));
        } catch (ClassNotFoundException | LinkageError | RuntimeException e) {
            // RuntimeException: a client-only class asked for on a server is refused by the loader with one
            WarnOnce.warn(
                    "entity-class:" + name,
                    "a targeting preset names the class '{}', which this game does not have; it matches nothing",
                    name);
            return Optional.empty();
        }
    }

    /**
     * Every entity class and the interfaces they take on, by name, sorted by their own names; not the game's
     * client-only ones, which a preset the server reads could not name. Scanned once, by whoever asks first while the
     * others wait: a picker asks from a new thread every keystroke.
     */
    public static List<String> all() {
        List<String> found = all;
        if (found == null) {
            synchronized (EntityClasses.class) {
                found = all;
                if (found == null) {
                    found = scan();
                    all = found;
                }
            }
        }
        return found;
    }

    private static List<String> scan() {
        Map<String, ModFileScanData.ClassData> byName = new HashMap<>();
        ModList mods = ModList.get();
        if (mods != null) {
            for (ModFileScanData data : mods.getAllScanData()) {
                for (ModFileScanData.ClassData type : data.getClasses()) {
                    byName.put(type.clazz().getClassName(), type);
                }
            }
        }
        Map<String, Boolean> entity = new HashMap<>();
        entity.put(ENTITY, true);
        Set<String> found = new HashSet<>();
        found.add(ENTITY);
        for (ModFileScanData.ClassData type : byName.values()) {
            String name = type.clazz().getClassName();
            if (name.equals(ENTITY)
                    || anonymous(name)
                    || name.startsWith(CLIENT)
                    || !extendsEntity(name, byName, entity)) {
                continue;
            }
            found.add(name);
            for (Type taken : type.interfaces()) {
                String face = taken.getClassName();
                if (!face.startsWith("java.") && !face.startsWith(CLIENT)) {
                    found.add(face);
                }
            }
        }
        List<String> sorted = new ArrayList<>(found);
        sorted.sort((a, b) -> {
            int bySimple = simpleName(a).compareToIgnoreCase(simpleName(b));
            return bySimple != 0 ? bySimple : a.compareTo(b);
        });
        return List.copyOf(sorted);
    }

    /** Up the parents, as far as the scan knows them. */
    private static boolean extendsEntity(
            String name, Map<String, ModFileScanData.ClassData> byName, Map<String, Boolean> known) {
        List<String> walked = new ArrayList<>();
        String at = name;
        Boolean answer = null;
        while (at != null) {
            answer = known.get(at);
            if (answer != null) {
                break;
            }
            walked.add(at);
            ModFileScanData.ClassData type = byName.get(at);
            at = type == null || type.parent() == null ? null : type.parent().getClassName();
        }
        boolean is = answer != null && answer;
        for (String each : walked) {
            known.put(each, is);
        }
        return is;
    }

    private static boolean anonymous(String name) {
        int dollar = name.lastIndexOf('$');
        return dollar >= 0 && dollar + 1 < name.length() && Character.isDigit(name.charAt(dollar + 1));
    }

    /** The name without its package, nested classes' owners kept: {@code AbstractHorse}, {@code Boat.Type}. */
    public static String simpleName(String name) {
        int dot = name.lastIndexOf('.');
        return (dot < 0 ? name : name.substring(dot + 1)).replace('$', '.');
    }

    /** The package, empty for none. */
    public static String packageName(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(0, dot);
    }
}
