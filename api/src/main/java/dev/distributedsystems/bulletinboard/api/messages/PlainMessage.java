package dev.distributedsystems.bulletinboard.api.messages;

import javax.crypto.BadPaddingException;
import javax.crypto.Cipher;
import javax.crypto.IllegalBlockSizeException;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

public class PlainMessage {
    public static final Charset CHARSET = StandardCharsets.UTF_8;
    public static final int TAG_MAX_LEN = 32;
    public static final int MESSAGE_MAX_LEN = 4096;

    private final int nextIndex;
    private final byte[] nextTag;
    private final byte[] messageBytes;
    private final String message;

    public PlainMessage(int nextIndex, byte[] tag, String message) {
        if (tag.length > TAG_MAX_LEN) {
            throw new IllegalArgumentException("tag length too large");
        }

        messageBytes = message.getBytes(CHARSET);
        if (messageBytes.length > MESSAGE_MAX_LEN) {
            throw new IllegalArgumentException("message length too large");
        }

        this.nextIndex = nextIndex;
        this.nextTag = tag;
        this.message = message;
    }

    static PlainMessage fromBytes(byte[] payloadPlain) {
        ByteBuffer buffer = ByteBuffer.wrap(payloadPlain);

        int messageLength = buffer.getInt();
        if (messageLength < 0 || messageLength > buffer.remaining() || messageLength > MESSAGE_MAX_LEN) {
            throw new IllegalArgumentException("Invalid message length: " + messageLength);
        }

        byte[] messageBytes = new byte[messageLength];
        buffer.get(messageBytes);
        String message = new String(messageBytes, CHARSET);

        int nextIndex = buffer.getInt();

        int nextTagLength = buffer.getInt();
        if (nextTagLength < 0 || nextTagLength > buffer.remaining() || nextTagLength > TAG_MAX_LEN) {
            throw new IllegalArgumentException("Invalid nextTag length: " + nextTagLength);
        }
        byte[] nextTag = new byte[nextTagLength];
        buffer.get(nextTag);

        return new PlainMessage(nextIndex, nextTag, message);
    }

    public byte[] getBytes() {
        ByteBuffer bytes = ByteBuffer.allocate(4 + messageBytes.length + 4 + 4 + nextTag.length);

        bytes.putInt(messageBytes.length);
        bytes.put(messageBytes);

        bytes.putInt(nextIndex);

        bytes.putInt(nextTag.length);
        bytes.put(nextTag);

        return bytes.array();
    }

    public EncryptedMessage toEncryptedMessage(Cipher payloadCipher) throws IllegalBlockSizeException, BadPaddingException {
        byte[] payloadPlain = getBytes();

        byte[] payloadEncrypted = payloadCipher.doFinal(payloadPlain);

        return new EncryptedMessage(payloadEncrypted);
    }

    public int getNextIndex() {
        return nextIndex;
    }

    public byte[] getNextTag() {
        return nextTag;
    }

    public byte[] getMessageBytes() {
        return messageBytes;
    }

    public String getMessage() {
        return message;
    }
}
