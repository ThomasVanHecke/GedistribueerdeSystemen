package dev.distributedsystems.bulletinboard.server;

import dev.distributedsystems.bulletinboard.api.*;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

public class ChallengeService {
    private static final String HMAC_ALGO = "HmacSHA256";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKey secretKey;
    private final long maxAgeMillis;
    private final int diff;

    public ChallengeService(byte[] serverSecret, long maxAgeMillis, int diff) {
        this.secretKey = new SecretKeySpec(serverSecret, HMAC_ALGO);
        this.maxAgeMillis = maxAgeMillis;
        this.diff = diff;
    }

    private record Metadata(int diff, long ts, byte[] salf, ChallengeRequest request) implements Encodable<Metadata> {
        @Override
        public void encode(ByteBuffer buffer) throws EncodeException {
            buffer.putInt(diff);
            buffer.putLong(ts);
            buffer.putInt(salf.length);
            buffer.put(salf);
            request.encode(buffer);
        }

        @Override
        public int needed() {
            return Integer.BYTES + Long.BYTES + Integer.BYTES + salf.length + request.needed();
        }
    }

    public Challenge issueChallenge(ChallengeRequest req) {
        long ts = Instant.now().toEpochMilli();

        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);

        byte[] hmac = computeHMAC(new Metadata(diff, ts, salt, req));
        return new Challenge(diff, ts, salt, req, hmac);
    }

    private byte[] computeHMAC(Metadata meta) {
        try {
            ByteBuffer buffer = ByteBuffer.allocate(meta.needed());
            meta.encode(buffer);
            Mac mac = Mac.getInstance(HMAC_ALGO);
            mac.init(secretKey);
            return mac.doFinal(buffer.array());
        } catch (GeneralSecurityException | EncodeException e) {
            throw new IllegalStateException("Failed to compute HMAC", e);
        }
    }

    public boolean verifyChallenge(ChallengeResponse response) {
        Challenge c = response.challenge();
        ChallengeRequest req = c.req();
        EncryptedPayload payload = response.payload();

        if (payload == null || payload.length() != req.payloadLength()) {
            // System.err.println("Payload length mismatch");
            return false;
        }

        long now = Instant.now().toEpochMilli();
        if (c.ts() > now || (now - c.ts()) > maxAgeMillis) {
            // System.err.println("Too old or too old");
            return false;
        }

        byte[] expectedHmac = computeHMAC(new Metadata(c.diff(), c.ts(), c.salt(), req));
        if (!MessageDigest.isEqual(expectedHmac, c.hmac())) {
            // System.err.println("HMAC mismatch");
            return false;
        }

        byte[] powInput = ByteBuffer.allocate(c.hmac().length + Long.BYTES)
                .put(c.hmac())
                .putLong(response.nonce())
                .array();
        byte[] powHash = sha256().digest(powInput);
        if (!Util.hasLeadingZeroBits(powHash, c.diff())) {
            // System.err.println("POW hash mismatch");
            return false;
        }

        byte[] actualPayloadHash = payload.getHash();
        if (!MessageDigest.isEqual(actualPayloadHash, req.payloadHash())) {
            // System.err.println("payload hash mismatch");
            return false;
        }

        return true;
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
