package com.lowdragmc.entitystudio.core.material;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * The registry of {@link MaterialType}s — every kind of material a slot can reference (design doc 48
 * §5.2). {@link #SHADER} is the kind an import writes; an add-on registers its own from common setup
 * and says what it draws on the client.
 */
public final class MaterialTypes {

    private static final Map<String, MaterialType<?>> BY_ID = new ConcurrentHashMap<>();
    private static final List<MaterialType<?>> ORDERED = new CopyOnWriteArrayList<>();

    /** A shader with the parameters and render state it overrides — {@link MaterialData}. */
    public static final MaterialType<MaterialData> SHADER = register(
            MaterialType.of("es:shader", MaterialData.class, MaterialDataCodec::read, MaterialDataCodec::write));

    private MaterialTypes() {}

    /**
     * Registers a kind. Registering the same one again is a no-op, so a type's own static initialiser and
     * a bootstrap may both do it.
     *
     * @throws IllegalStateException for another kind under an id already taken
     */
    public static <M extends Material> MaterialType<M> register(MaterialType<M> type) {
        MaterialType<?> existing = BY_ID.putIfAbsent(type.id(), type);
        if (existing == null) {
            ORDERED.add(type);
        } else if (existing != type) {
            throw new IllegalStateException("material type '" + type.id() + "' is already registered");
        }
        return type;
    }

    @Nullable
    public static MaterialType<?> byId(String id) {
        return BY_ID.get(id);
    }

    /** Every registered kind, in registration order — what the material editor's Type row offers. */
    public static Collection<MaterialType<?>> all() {
        return Collections.unmodifiableList(ORDERED);
    }

    /** A material's settings, by its own kind. */
    @SuppressWarnings("unchecked")
    public static <M extends Material> CompoundTag write(M material) {
        MaterialType<M> type = (MaterialType<M>) material.materialType();
        if (!type.materialClass().isInstance(material)) {
            throw new IllegalArgumentException(material + " is not a " + type.id());
        }
        return type.write(material);
    }

    /**
     * A material of the kind an asset named — or an {@link UnknownMaterial} keeping its settings for a kind this build
     * lacks.
     */
    public static Material read(String typeId, String name, CompoundTag settings) {
        MaterialType<?> type = BY_ID.get(typeId);
        return type == null ? new UnknownMaterial(name, typeId, settings) : type.read(name, settings);
    }
}
