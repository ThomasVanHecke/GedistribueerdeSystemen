package dev.distributedsystems.bulletinboard.client;

import dev.distributedsystems.bulletinboard.api.DecodeException;
import dev.distributedsystems.bulletinboard.api.EncodeException;
import dev.distributedsystems.bulletinboard.api.EncryptedPayload;

public interface EncryptionCodec<T extends Encryptable<T>> {
    EncryptedPayload encrypt(T encryptable) throws EncodeException;

    T decrypt(EncryptedPayload encrypted) throws DecodeException;
}
