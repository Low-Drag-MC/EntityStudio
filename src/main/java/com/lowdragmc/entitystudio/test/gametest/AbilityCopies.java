package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;

/**
 * <b>Client copies of an ability system, for a GameTest</b> — which has no client. A copy says it is not the
 * authority, and is told what a client would be: the shared fields, then the owner's if it is the owner's copy.
 *
 * <p>⚠️ What is under test with these is what a client does with what it is sent; that the fields reach the
 * right connections is {@code ESStateSync}'s, and {@code OwnerStateGameTest}'s.
 */
final class AbilityCopies {

    private AbilityCopies() {
    }

    /** A client's copy: the owner's, or somebody else's — and it may stop being the owner's. */
    static final class Copy extends AbilitySystemComponent {
        private boolean owner;
        /** A body in a world, to read what crosses the wire against — a hit in a context; none by default. */
        @org.jetbrains.annotations.Nullable
        private net.minecraft.world.entity.Entity host;

        Copy(boolean owner) {
            this.owner = owner;
        }

        void setOwner(boolean owner) {
            this.owner = owner;
        }

        /** Gives the copy a world: a hit sent to a copy with none is dropped, as there is nothing to read it against. */
        Copy hostedBy(net.minecraft.world.entity.Entity host) {
            this.host = host;
            return this;
        }

        @Override
        public net.minecraft.world.entity.Entity hostEntity() {
            return host != null ? host : super.hostEntity();
        }

        @Override
        public boolean isAuthority() {
            return false;
        }

        @Override
        public boolean isOwnerCopy() {
            return owner;
        }
    }

    /** {@code system} in a tree of its own, loaded — no entity, so no world and a clock at 0. */
    static <T extends AbilitySystemComponent> T loaded(T system) {
        ESObject root = new ESObject();
        root.addComponent(system);
        PrefabInstance.in(ESGameTestHelpers.clipLibrary()).editor(true).adopt(root);
        return system;
    }

    /** What {@code to} would be sent. */
    static void tell(AbilitySystemComponent from, Copy to) {
        var schema = from.stateSchema();
        read(from, to, schema.netMask());
        if (to.isOwnerCopy()) {
            read(from, to, schema.ownerMask());
        }
    }

    /** The shared fields, as bytes — what every client would be sent. */
    static byte[] shared(AbilitySystemComponent from) {
        ESStateBytes bytes = new ESStateBytes();
        from.stateSchema().write(from, from.stateSchema().netMask(), bytes);
        return bytes.toByteArray();
    }

    private static void read(AbilitySystemComponent from, AbilitySystemComponent to, long mask) {
        var schema = from.stateSchema();
        ESStateBytes bytes = new ESStateBytes();
        schema.write(from, mask, bytes);
        schema.read(to, mask, ESStateBytes.reading(bytes.toByteArray()));
    }
}
