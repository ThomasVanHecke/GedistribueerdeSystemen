package dev.distributedsystems.bulletinboard.server;

import dev.distributedsystems.bulletinboard.api.*;

import java.security.MessageDigest;
import java.security.SecureRandom;

public class Test {
    public static void main(String[] args) throws Exception {
        byte[] serverSecret = new byte[32];
        new SecureRandom().nextBytes(serverSecret);

        ChallengeService service = new ChallengeService(serverSecret, 60 * 1000, 16);

        EncryptedPayload payload = new EncryptedPayload("data".getBytes());
        byte[] payloadHash = MessageDigest.getInstance("SHA-256").digest(payload.payload());

        DoubleHashedLocation location = new DoubleHashedLocation("testing".getBytes());

        ChallengeRequest req = new ChallengeRequest(payload.length(), payloadHash, location);

        Challenge challenge = service.issueChallenge(req);

        ChallengeResponse response = challenge.solve(payload);

        boolean valid = service.verifyChallenge(response);
        System.out.println("Valid: " + valid);
    }
}
