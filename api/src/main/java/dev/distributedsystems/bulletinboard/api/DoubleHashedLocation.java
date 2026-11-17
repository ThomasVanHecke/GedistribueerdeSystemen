package dev.distributedsystems.bulletinboard.api;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public record DoubleHashedLocation(byte[] doubleHash) implements Serializable {
    @Serial
    private static final long serialVersionUID = 1L;

    public static DoubleHashedLocation fromBuffer(byte[] buffer) {
        MessageDigest digest = null;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalArgumentException("SHA-256 algorithm is not available");
        }

        return new DoubleHashedLocation(digest.digest(buffer));
    }

    public byte[] getHash() {
        return doubleHash.clone();
    }

    public BigInteger asUnsigned() {
        return new BigInteger(1, doubleHash);
    }
}
