package com.lowdragmc.entitystudio.runtime.prefab;

/**
 * Told when something deciding how a mesh renderer is drawn changes: its mesh, materials, parameter values, custom
 * primitive data, shadow, light sampling, sections shown. What the client's static batch drawing it in its stead
 * listens with (doc 86); a type of this package so the server-loaded renderer names no client class.
 */
public interface DrawStateListener {

    void drawStateChanged(MeshRendererBase renderer);
}
