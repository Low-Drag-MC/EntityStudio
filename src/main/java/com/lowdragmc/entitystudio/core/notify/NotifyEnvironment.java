package com.lowdragmc.entitystudio.core.notify;

import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * What is true of the place a dispatcher delivers into, as opposed to what is true of one
 * delivery (that is the {@link NotifyContext}): is this an editor preview, a dedicated server,
 * a client; where are the bones; and which side-specific services are on offer.
 *
 * <p><b>Services are how a client-only notify reaches the things {@code core} may not name.</b>
 * The preview panel puts its dummy world and particle manager under a client-side key before
 * anything plays; the effect notify asks {@link #service} for that key and, finding nothing (a
 * real client level), uses the host entity's level instead. Nothing in {@code core} knows what
 * the key's class is, and a dedicated server never has one to offer — nor the type that would ask.
 *
 * <p>Mutable, because what it describes changes after the dispatcher is built: a component learns
 * whether its server is dedicated when it is mounted, a preview binds its scene after the
 * document opens.
 */
public final class NotifyEnvironment {

    private boolean editorPreview;
    private boolean dedicatedServer;
    private boolean clientSide;
    private BoneLocator bones = BoneLocator.NONE;
    private CurveReader curves = CurveReader.NONE;
    private final Map<Class<?>, Object> services = new HashMap<>();

    /** The pose's named curves — see {@link CurveReader}; {@link CurveReader#NONE} where nothing evaluates any. */
    public CurveReader curves() {
        return curves;
    }

    public void setCurves(@Nullable CurveReader curves) {
        this.curves = curves == null ? CurveReader.NONE : curves;
    }

    /** A preview is playing this: an event whose {@link NotifyEvent#fireInEditor()} is off is skipped. */
    public boolean editorPreview() {
        return editorPreview;
    }

    public void setEditorPreview(boolean editorPreview) {
        this.editorPreview = editorPreview;
    }

    /** Nothing is drawn or heard here: {@code NotifyQueue} drops events that opted out of it. */
    public boolean dedicatedServer() {
        return dedicatedServer;
    }

    public void setDedicatedServer(boolean dedicatedServer) {
        this.dedicatedServer = dedicatedServer;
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
