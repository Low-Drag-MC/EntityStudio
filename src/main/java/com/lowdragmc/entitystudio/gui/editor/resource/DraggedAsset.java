package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;

/**
 * Drag payload for asset tiles that carry their provider path along with the decoded value —
 * required whenever the dragged value is a fresh copy (e.g. Source Model drawer tiles decode
 * cache files on the fly), because a reference target can't reverse-map a copy back to its
 * library entry by identity.
 */
public record DraggedAsset(Object value, IResourcePath path) {
}
