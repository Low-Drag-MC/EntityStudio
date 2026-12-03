package com.lowdragmc.entitystudio.core.material;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.jetbrains.annotations.Nullable;

/**
 * The registry of {@link ShaderDescription}s — every shader a material can run on, the built-ins
 * included (design doc 48 §5.3). An add-on registers its description here from common setup and its
 * GLSL on the client ({@code client/material/ShaderPrograms}); the material editor's Shader row and
 * the renderer both read only this.
 *
 * <p>A shader graph is not registered: it is an asset, found by its reference through a {@link Source} the
 * client adds (doc 77 §3.1). A side without that source — a server — resolves a material on a graph as
 * {@link BuiltinShaders#LIT} and keeps its parameters as they were written.
 */
public final class Shaders {

    private static final Map<String, ShaderDescription> BY_ID = new ConcurrentHashMap<>();
    private static final List<ShaderDescription> ORDERED = new CopyOnWriteArrayList<>();
    private static final List<Source> SOURCES = new CopyOnWriteArrayList<>();

    private Shaders() {}

    /**
     * Shaders that are assets rather than registrations — a shader graph, by its asset reference (design doc 77 §3.1).
     * Asked, in the order added, for an id nothing is registered under; answers only ids of its own shape.
     */
    @FunctionalInterface
    public interface Source {

        /**
         * The shader {@code id} names, or null when it is not one of this source's. Asked on every lookup of a
         * material's shader, so it answers from what it holds; the same description for as long as the shader is
         * unchanged, since draws batch on its identity.
         */
        @Nullable
        ShaderDescription find(String id);
    }

    /** Adds a source asked after the registered shaders — from client setup for a client-only kind of shader. */
    public static void addSource(Source source) {
        SOURCES.add(source);
    }

    /**
     * Registers a shader. Registering the same one again is a no-op, so a description's own static
     * initialiser and a bootstrap may both do it.
     *
     * @throws IllegalStateException for another shader under an id already taken
     */
    public static ShaderDescription register(ShaderDescription shader) {
        // the built-ins first, whoever registers first: the editor offers shaders in registration order,
        // and an add-on's class loading before ours must not put its shader at the top of the list
        BuiltinShaders.bootstrap();
        ShaderDescription existing = BY_ID.putIfAbsent(shader.id(), shader);
        if (existing == null) {
            ORDERED.add(shader);
        } else if (existing != shader) {
            throw new IllegalStateException("shader '" + shader.id() + "' is already registered");
        }
        return shader;
    }

    @Nullable
    public static ShaderDescription byId(@Nullable String id) {
        if (id == null) {
            return null;
        }
        BuiltinShaders.bootstrap();
        ShaderDescription registered = BY_ID.get(id);
        if (registered != null || id.isEmpty()) {
            return registered;
        }
        for (int i = 0; i < SOURCES.size(); i++) {
            ShaderDescription found = SOURCES.get(i).find(id);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /**
     * The shader a material's reference means, never null: a reference to nothing — an empty
     * one, a shader that is not installed — reads as {@link BuiltinShaders#LIT}, so the material still
     * draws as an entity rather than not at all. What was named is kept on the material; only the
     * resolution falls back.
     */
    public static ShaderDescription resolve(@Nullable String id) {
        ShaderDescription shader = byId(id);
        return shader == null ? BuiltinShaders.LIT : shader;
    }

    /** Every registered shader, in registration order — what the editor offers. */
    public static Collection<ShaderDescription> all() {
        BuiltinShaders.bootstrap();
        return Collections.unmodifiableList(ORDERED);
    }
}
