package dev.distributedsystems.bulletinboard.client;

import dev.distributedsystems.bulletinboard.api.Location;
import javax.crypto.SecretKey;

/**
 * A paired chat contact. The {@code seed} is our own write position and
 * {@code peerSeed} is the peer's write position (the mailbox we poll).
 */
final class Contact {
    private final SecretKey key;
    private final boolean initiator;
    private final Location handshakeSeed;

    private Location seed;
    private Location peerSeed;
    private Location helloNext;
    private boolean canCommunicate;

    Contact(SecretKey key, Location seed, Location peerSeed, boolean initiator) {
        this.key = key;
        this.seed = seed;
        this.peerSeed = peerSeed;
        this.initiator = initiator;
        this.handshakeSeed = seed;
    }

    SecretKey key() {
        return key;
    }

    boolean initiator() {
        return initiator;
    }

    Location handshakeSeed() {
        return handshakeSeed;
    }

    synchronized Location helloNext() {
        return helloNext;
    }

    synchronized void setHelloNext(Location next) {
        this.helloNext = next;
    }

    synchronized Location seed() {
        return seed;
    }

    synchronized void setSeed(Location next) {
        this.seed = next;
    }

    synchronized Location peerSeed() {
        return peerSeed;
    }

    synchronized void setPeerSeed(Location next) {
        this.peerSeed = next;
    }

    synchronized boolean canCommunicate() {
        return canCommunicate;
    }

    synchronized void setCanCommunicate(boolean value) {
        this.canCommunicate = value;
    }
}
