package com.lowdragmc.entitystudio.core.material;

import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The registry of {@link ShaderDescription}s — every shader a material can run on, the built-ins
 * included (design doc 48 §5.3). An add-on registers its description here from common setup and its
 * GLSL on the client ({@code client/material/ShaderPrograms}); the material editor's Shader row and
 * the renderer both read only this.
 */
public final class Shaders {

    private static final Map<String, ShaderDescription> BY_ID = new ConcurrentHashMap<>();
    private static final List<ShaderDescription> ORDERED = new CopyOnWriteArrayList<>();

    private Shaders() {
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
        return BY_ID.get(id);
    }

    /**
     * The shader a material's reference means, <b>never null</b>: a reference to nothing — an empty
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
