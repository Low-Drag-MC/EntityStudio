package com.lowdragmc.entitystudio.client.fx;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/** A place in the level that is nobody's: it stays, and is always there. */
record PlaceAnchor(Matrix4fc place, float size) implements FxAnchor {

    PlaceAnchor {
        place = new Matrix4f(place);
    }

    @Override
    public boolean world(Matrix4f dest, float partialTicks) {
        dest.set(place);
        return true;
    }

    @Override
    public boolean alive() {
        return true;
    }
}
