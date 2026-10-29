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

        /** A world to read what crosses the wire against, with no body: an event a press sent arrives as nothing without. */
        @org.jetbrains.annotations.Nullable
        private net.minecraft.world.level.Level level;

        Copy readingIn(net.minecraft.world.level.Level level) {
            this.level = level;
            return this;
        }

        @Override
        public net.minecraft.world.level.Level level() {
            return level != null ? level : super.level();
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
        public void serverWaitToActivateAbility(int handle, com.lowdragmc.entitystudio.core.ability.PredictionKey key,
                                                @org.jetbrains.annotations.Nullable
                                                com.lowdragmc.entitystudio.core.ability.GameplayEventData event) {
            told.add("wait " + key.current());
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

    /**
     * <b>A player's client and the server's copy of them, joined by a wire that takes {@code delayTicks} each way</b> —
     * each plays its own montages and asks its own windows; what one would send the other arrives that many ticks later,
     * in the order sent ({@link #tick}). For what the two sides agree on, rather than what one does with a message
     * written by hand. Only the messages about starting and ending are carried; the state the server shares is told
     * once, by the test ({@link #tell}).
     */
    static final class Link {
        final LinkedClient client = new LinkedClient(this);
        final LinkedServer server = new LinkedServer(this);
        /** What the server told the client, in order: {@code succeed <key>}, {@code failed <key>}, {@code end|cancel <key>}. */
        final java.util.List<String> toClient = new java.util.ArrayList<>();
        /** What the client told the server of its combo, in order: {@code combo <key>}, {@code went_on <key>}. */
        final java.util.List<String> toServer = new java.util.ArrayList<>();
        private int delayTicks;
        private final java.util.ArrayDeque<Due> inFlight = new java.util.ArrayDeque<>();
        private int now;

        private record Due(int at, Runnable delivery) {
        }

        Link(int delayTicks) {
            this.delayTicks = delayTicks;
        }

        /** What is sent from now on takes {@code ticks} — the wire got faster or slower; still in the order sent. */
        void delay(int ticks) {
            delayTicks = ticks;
        }

        private void send(Runnable delivery) {
            Due last = inFlight.peekLast();
            inFlight.addLast(new Due(Math.max(now + delayTicks, last == null ? 0 : last.at()), delivery));
        }

        /** A tick on: what is due arrives. */
        void tick() {
            now++;
            while (!inFlight.isEmpty() && inFlight.peekFirst().at() <= now) {
                inFlight.pollFirst().delivery().run();
            }
        }

        /** What the server's copy says it started, refused, ended or cancelled under {@code key}, if anything. */
        boolean toldClient(String what, int key) {
            return toClient.contains(what + " " + key);
        }
    }

    /** The owner's client copy of a {@link Link}: what it would send the server goes down the wire. */
    static final class LinkedClient extends Copy {
        private final Link link;

        LinkedClient(Link link) {
            super(true);
            this.link = link;
        }

        @Override
        public void serverTryActivateAbility(int handle, boolean inputPressed,
                                             com.lowdragmc.entitystudio.core.ability.PredictionKey key,
                                             @org.jetbrains.annotations.Nullable
                                             com.lowdragmc.entitystudio.core.ability.GameplayEventData event) {
            link.send(() -> link.server.serverTryActivateAbility(handle, inputPressed, key, event));
        }

        @Override
        public void serverWaitToActivateAbility(int handle, com.lowdragmc.entitystudio.core.ability.PredictionKey key,
                                                @org.jetbrains.annotations.Nullable
                                                com.lowdragmc.entitystudio.core.ability.GameplayEventData event) {
            link.send(() -> link.server.serverWaitToActivateAbility(handle, key, event));
        }

        @Override
        public void serverEndAbility(int handle, com.lowdragmc.entitystudio.core.ability.PredictionKey activationKey,
                                     com.lowdragmc.entitystudio.core.ability.PredictionKey predictionKey) {
            link.send(() -> link.server.fromClient(() -> link.server.serverEndAbility(handle, activationKey,
                    predictionKey)));
        }

        @Override
        public void serverCancelAbility(int handle, com.lowdragmc.entitystudio.core.ability.PredictionKey activationKey) {
            link.send(() -> link.server.fromClient(() -> link.server.serverCancelAbility(handle, activationKey)));
        }

        @Override
        public void serverCurrentMontageJumpToSectionName(String clientAnimation, String sectionName) {
            link.send(() -> link.server.serverCurrentMontageJumpToSectionName(clientAnimation, sectionName));
        }

        @Override
        public void serverCurrentMontageSetNextSectionName(String clientAnimation, float clientPosition,
                                                           String sectionName, String nextSectionName,
                                                           com.lowdragmc.entitystudio.core.ability.PredictionKey key) {
            link.send(() -> link.server.serverCurrentMontageSetNextSectionName(clientAnimation, clientPosition,
                    sectionName, nextSectionName, key));
        }

        @Override
        public void serverCurrentMontageSetPlayRate(String clientAnimation, float playRate,
                                                    com.lowdragmc.entitystudio.core.ability.PredictionKey key) {
            link.send(() -> link.server.serverCurrentMontageSetPlayRate(clientAnimation, playRate, key));
        }

        @Override
        public void serverComboPress(int handle, com.lowdragmc.entitystudio.core.ability.PredictionKey activationKey,
                                     com.lowdragmc.entitystudio.core.ability.PredictionKey key,
                                     com.lowdragmc.entitystudio.core.ability.PredictionKey from,
                                     com.lowdragmc.entitystudio.core.tags.GameplayTag input,
                                     @org.jetbrains.annotations.Nullable java.util.UUID link, float position) {
            this.link.toServer.add("combo " + key.current());
            this.link.send(() -> this.link.server.serverComboPress(handle, activationKey, key, from, input, link,
                    position));
        }

        @Override
        public void serverComboWentOn(int handle, com.lowdragmc.entitystudio.core.ability.PredictionKey activationKey,
                                      com.lowdragmc.entitystudio.core.ability.PredictionKey key) {
            link.toServer.add("went_on " + key.current());
            link.send(() -> link.server.serverComboWentOn(handle, activationKey, key));
        }
    }

    /**
     * The server's copy of a {@link Link}, steered from the client: what it would tell its owner goes down the wire.
     *
     * <p>⚠️ {@link #remoteEndOrCancelAbility} is both the server's handling of the owner's end and cancel and what its own
     * end and cancel would run on the owner; it tells them apart by where the call came from.
     */
    static final class LinkedServer extends AbilitySystemComponent {
        private final Link link;
        private boolean fromClient;
        /** As {@link Copy#readingIn}: what the client sends — an event — is read against it. */
        @org.jetbrains.annotations.Nullable
        private net.minecraft.world.level.Level level;

        LinkedServer(Link link) {
            this.link = link;
        }

        LinkedServer readingIn(net.minecraft.world.level.Level level) {
            this.level = level;
            return this;
        }

        @Override
        public net.minecraft.world.level.Level level() {
            return level != null ? level : super.level();
        }

        @Override
        public boolean isLocallyControlled() {
            return false;
        }

        private void fromClient(Runnable call) {
            boolean was = fromClient;
            fromClient = true;
            try {
                call.run();
            } finally {
                fromClient = was;
            }
        }

        @Override
        public void clientTryActivateAbility(int handle) {
            link.send(() -> link.client.clientTryActivateAbility(handle));
        }

        @Override
        public void clientActivateAbilitySucceed(int handle, com.lowdragmc.entitystudio.core.ability.PredictionKey key,
                                                 @org.jetbrains.annotations.Nullable
                                                 com.lowdragmc.entitystudio.core.ability.GameplayEventData event) {
            link.toClient.add("succeed " + key.current());
            link.send(() -> link.client.clientActivateAbilitySucceed(handle, key, event));
        }

        @Override
        public void clientActivateAbilityFailed(int handle, int key) {
            link.toClient.add("failed " + key);
            link.send(() -> link.client.clientActivateAbilityFailed(handle, key));
        }

        @Override
        public void clientComboRejected(int handle, com.lowdragmc.entitystudio.core.ability.PredictionKey activationKey,
                                        int key) {
            link.toClient.add("combo_rejected " + key);
            link.send(() -> link.client.clientComboRejected(handle, activationKey, key));
        }

        @Override
        public void remoteEndOrCancelAbility(int handle, com.lowdragmc.entitystudio.core.ability.PredictionKey key,
                                             boolean cancelled) {
            if (fromClient) {
                super.remoteEndOrCancelAbility(handle, key, cancelled);
                return;
            }
            link.toClient.add((cancelled ? "cancel " : "end ") + key.current());
            link.send(() -> link.client.remoteEndOrCancelAbility(handle, key, cancelled));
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
