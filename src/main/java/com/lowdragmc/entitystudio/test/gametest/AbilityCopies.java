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
    static class Copy extends AbilitySystemComponent {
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

    /**
     * <b>An owner's copy that keeps what it would tell the server</b>, in order — with no entity behind its tree, what it
     * sends the server runs here ({@code ESRpc.call}), and this answers by writing it down instead of acting as a server.
     */
    static final class Telling extends Copy {
        final java.util.List<String> told = new java.util.ArrayList<>();

        Telling() {
            super(true);
        }

        @Override
        public void serverTryActivateAbility(int handle, boolean inputPressed,
                                             com.lowdragmc.entitystudio.core.ability.PredictionKey key,
                                             @org.jetbrains.annotations.Nullable
                                             com.lowdragmc.entitystudio.core.ability.GameplayEventData event) {
            told.add("try " + key.current());
        }

        @Override
        public void serverEndAbility(int handle, com.lowdragmc.entitystudio.core.ability.PredictionKey activationKey,
                                     com.lowdragmc.entitystudio.core.ability.PredictionKey predictionKey) {
            told.add("end " + activationKey.current());
        }

        @Override
        public void serverCancelAbility(int handle, com.lowdragmc.entitystudio.core.ability.PredictionKey activationKey) {
            told.add("cancel " + activationKey.current());
        }

        @Override
        public void serverCurrentMontageJumpToSectionName(String clientAnimation, String sectionName) {
            told.add("jump " + clientAnimation + " " + sectionName);
        }

        @Override
        public void serverCurrentMontageSetNextSectionName(String clientAnimation, float clientPosition,
                                                           String sectionName, String nextSectionName,
                                                           com.lowdragmc.entitystudio.core.ability.PredictionKey key) {
            told.add("next " + clientAnimation + " " + clientPosition + " " + sectionName + " " + nextSectionName + " "
                    + key.current());
        }

        @Override
        public void serverCurrentMontageSetPlayRate(String clientAnimation, float playRate,
                                                    com.lowdragmc.entitystudio.core.ability.PredictionKey key) {
            told.add("rate " + clientAnimation + " " + playRate + " " + key.current());
        }
    }

    /**
     * <b>The server's copy of a player's body, keeping what it would tell its owner</b>, in order — the authority, steered
     * from elsewhere; with no entity behind its tree what it sends the owner would run here ({@code ESRpc.call}), and
     * this answers by writing it down instead of acting as the owner's client.
     *
     * <p>⚠️ {@link #remoteEndOrCancelAbility} is also where the server's own handling of the owner's end and cancel goes
     * ({@code serverEndAbility}, {@code serverCancelAbility}): told those, this copy writes them down instead of ending
     * anything — nothing here sends it either.
     */
    static final class Answering extends AbilitySystemComponent {
        final java.util.List<String> told = new java.util.ArrayList<>();

        @Override
        public boolean isLocallyControlled() {
            return false;
        }

        /** Asked to start one on the owner — by its grant's handle: the request carries no key. */
        @Override
        public void clientTryActivateAbility(int handle) {
            told.add("ask " + handle);
        }

        @Override
        public void clientActivateAbilitySucceed(int handle, com.lowdragmc.entitystudio.core.ability.PredictionKey key,
                                                 @org.jetbrains.annotations.Nullable
                                                 com.lowdragmc.entitystudio.core.ability.GameplayEventData event) {
            told.add("succeed " + key.current());
        }

        @Override
        public void clientActivateAbilityFailed(int handle, int key) {
            told.add("failed " + key);
        }

        @Override
        public void remoteEndOrCancelAbility(int handle, com.lowdragmc.entitystudio.core.ability.PredictionKey key,
                                             boolean cancelled) {
            told.add((cancelled ? "cancel " : "end ") + key.current());
        }

        /** The key of the run it told its owner had started, the first time it did. */
        int firstStarted() {
            for (String said : told) {
                if (said.startsWith("succeed ")) {
                    return Integer.parseInt(said.substring("succeed ".length()));
                }
            }
            return -1;
        }
    }

    /** {@code system} in a tree of its own, loaded — no entity, so no world and a clock at 0. */
    static <T extends AbilitySystemComponent> T loaded(T system) {
        return loaded(system, ESGameTestHelpers.clipLibrary());
    }

    /** The same, reading its assets — an ability's cost, say — from {@code library}. */
    static <T extends AbilitySystemComponent> T loaded(T system, com.lowdragmc.entitystudio.runtime.prefab.ESAssets library) {
        ESObject root = new ESObject();
        root.addComponent(system);
        PrefabInstance.in(library).editor(true).adopt(root);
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
