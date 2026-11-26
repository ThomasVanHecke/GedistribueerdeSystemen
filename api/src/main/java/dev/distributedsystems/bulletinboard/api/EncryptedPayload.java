package dev.distributedsystems.bulletinboard.api;

import java.io.Serializable;

public record EncryptedPayload(byte[] payload) implements Serializable {

    @Override
    public byte[] payload() {
        return payload.clone();
    }

    public int length() {
        return payload.length;
    }
}
