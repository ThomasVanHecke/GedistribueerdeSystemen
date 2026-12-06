package dev.distributedsystems.bulletinboard.api;

import java.io.Serial;
import java.io.Serializable;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public record SingleHashedLocation(byte[] singleHash) implements Serializable, Encodable<SingleHashedLocation> {
    @Serial
    private static final long serialVersionUID = 1L;

    public static SingleHashedLocation fromBuffer(byte[] buffer) {
        MessageDigest digest = null;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalArgumentException("SHA-256 algorithm is not available");
        }

        return new SingleHashedLocation(digest.digest(buffer));
    }

    public DoubleHashedLocation toDoubleHashedLocation() {
        return DoubleHashedLocation.fromBuffer(singleHash);
    }

    @Override
    public int needed() {
        return Integer.BYTES + singleHash.length;
    }

    @Override
    public void encode(ByteBuffer buffer) throws EncodeException {
        buffer.putInt(singleHash.length);
        buffer.put(singleHash);
    }
}
