package dev.distributedsystems.bulletinboard.api;

import java.io.Serializable;

public record ChallengeResponse(Challenge challenge, long nonce, EncryptedPayload payload) implements Serializable {}
