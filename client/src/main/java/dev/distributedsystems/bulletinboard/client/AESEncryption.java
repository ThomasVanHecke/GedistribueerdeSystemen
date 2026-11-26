package dev.distributedsystems.bulletinboard.client;

import dev.distributedsystems.bulletinboard.api.Decodable;
import dev.distributedsystems.bulletinboard.api.DecodeException;
import dev.distributedsystems.bulletinboard.api.EncodeException;
import dev.distributedsystems.bulletinboard.api.EncryptedPayload;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public record AESEncryption<T extends Encryptable<T>>(Decodable<T> decoder, SecretKey key, SecureRandom random)
        implements EncryptionCodec<T> {
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_BYTES = 12;
    private static final int AUTH_TAG_BITS = 128;

    @Override
    public EncryptedPayload encrypt(T encryptable) throws EncodeException {
        ByteBuffer plainBuffer = ByteBuffer.allocate(encryptable.needed());
        encryptable.encode(plainBuffer);

        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);

        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(AUTH_TAG_BITS, iv));
            byte[] ciphertext = cipher.doFinal(plainBuffer.array());

            ByteBuffer out = ByteBuffer.allocate(IV_BYTES + ciphertext.length);
            out.put(iv);
            out.put(ciphertext);
            return new EncryptedPayload(out.array());
        } catch (GeneralSecurityException e) {
            throw new EncodeException("Encryption failed", e);
        }
    }

    @Override
    public T decrypt(EncryptedPayload encrypted) throws DecodeException {
        byte[] data = encrypted.payload();
        if (data.length < IV_BYTES) {
            throw new DecodeException("Encrypted payload too short");
        }

        ByteBuffer in = ByteBuffer.wrap(data);

        byte[] iv = new byte[IV_BYTES];
        in.get(iv);
        byte[] ciphertext = new byte[in.remaining()];
        in.get(ciphertext);

        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(AUTH_TAG_BITS, iv));
            byte[] plaintext = cipher.doFinal(ciphertext);

            return decoder.decode(ByteBuffer.wrap(plaintext));
        } catch (GeneralSecurityException e) {
            throw new DecodeException("Decryption failed", e);
        }
    }
}
