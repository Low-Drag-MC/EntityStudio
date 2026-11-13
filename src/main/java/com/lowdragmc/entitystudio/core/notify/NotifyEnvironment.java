package com.lowdragmc.entitystudio.core.notify;

import java.util.HashMap;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * What is true of the place a dispatcher delivers into, as opposed to what is true of one
 * delivery (that is the {@link NotifyContext}): is this an editor preview, a client; where are the
 * bones; and which side-specific services are on offer.
 *
 * <p>"Is this a dedicated server" is not here. That question is answered where it is acted on —
 * {@link NotifyQueue#setDedicatedServer}, which drops an event that opted out at the moment of
 * crossing. A copy on the environment was only ever written and never read, and two places to set
 * one flag is one place to forget it.
 *
 * <p>Services are how a notify reaches side-specific things {@code core} may not name. For example a
 * preview panel puts its dummy world and particle manager under a client-side key before anything
 * plays; the effect notify plays in the level of the tree it is on, and asks {@link #service} for
 * that key only for a delivery with no tree. Nothing in {@code core} knows what the key's class is,
 * and a dedicated server never has one to offer — nor the type that would ask.
 *
 * <p>Mutable, because what it describes changes after the dispatcher is built: a component learns
 * whether its server is dedicated when it is mounted, a preview binds its scene after the
 * document opens.
 */
public final class NotifyEnvironment {

    private boolean editorPreview;
    private boolean clientSide;
    private BoneLocator bones = BoneLocator.NONE;
    private final Map<Class<?>, Object> services = new HashMap<>();

    /** A preview is playing this: an event whose {@link NotifyEvent#fireInEditor()} is off is skipped. */
    public boolean editorPreview() {
        return editorPreview;
    }

    public void setEditorPreview(boolean editorPreview) {
        this.editorPreview = editorPreview;
    }

    /** Whether this dispatcher runs on a client (a logical client: the integrated server is not one). */
    public boolean clientSide() {
        return clientSide;
    }

    public void setClientSide(boolean clientSide) {
        this.clientSide = clientSide;
    }

    public BoneLocator bones() {
        return bones;
    }

    public void setBones(@Nullable BoneLocator bones) {
        this.bones = bones == null ? BoneLocator.NONE : bones;
    }

    /** A side-specific service, or null when this place does not offer it. */
    @Nullable
    public <T> T service(Class<T> type) {
        Object found = services.get(type);
        return found == null ? null : type.cast(found);
    }

    public <T> void putService(Class<T> type, @Nullable T service) {
        if (service == null) {
            services.remove(type);
        } else {
            services.put(type, service);
        }
    }
}
