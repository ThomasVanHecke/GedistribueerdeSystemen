package dev.distributedsystems.bulletinboard.api;

public interface EncryptionCodec<T extends Encryptable<T>> {
    EncryptedPayload encrypt(T encryptable) throws EncodeException;

    T decrypt(EncryptedPayload encrypted) throws DecodeException;
}
