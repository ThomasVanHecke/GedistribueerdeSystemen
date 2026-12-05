package dev.distributedsystems.bulletinboard.api;

import java.io.Serializable;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public record Challenge(int diff, long ts, byte[] salt, ChallengeRequest req, byte[] hmac) implements Serializable {
    public ChallengeResponse solve(EncryptedPayload payload) {
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA256");

            byte[] buffer = new byte[hmac.length + Long.BYTES];
            System.arraycopy(hmac, 0, buffer, 0, hmac.length);

            long nonce = 0;
            while (true) {
                Util.putLongBigEndian(buffer, hmac.length, nonce);
                byte[] hash = sha256.digest(buffer);

                if (Util.hasLeadingZeroBits(hash, diff)) {
                    System.out.println("[challenge] solved in " + nonce + " attempts");
                    return new ChallengeResponse(this, nonce, payload);
                }
                nonce++;
            }
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available");
        }
    }
}
