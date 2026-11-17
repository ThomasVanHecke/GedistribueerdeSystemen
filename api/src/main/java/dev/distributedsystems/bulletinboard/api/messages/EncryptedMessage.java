package dev.distributedsystems.bulletinboard.api.messages;

import javax.crypto.BadPaddingException;
import javax.crypto.Cipher;
import javax.crypto.IllegalBlockSizeException;
import java.io.Serializable;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Objects;

public class EncryptedMessage implements Serializable {
    private final byte[] payload;

    public EncryptedMessage(byte[] payload) {
        this.payload = payload;
    }


    public byte[] getHash(MessageDigest md) {
        md.update(payload);
        return md.digest();
    }

    public PlainMessage toPlainMessage(Cipher payloadCipher) throws IllegalBlockSizeException, BadPaddingException {
        byte[] plainPayload = payloadCipher.doFinal(payload);
        return PlainMessage.fromBytes(plainPayload);
    }

    public byte[] getPayload() {
        return payload;
    }
}
