package dev.distributedsystems.bulletinboard.client;

import dev.distributedsystems.bulletinboard.api.DecodeException;
import dev.distributedsystems.bulletinboard.api.EncodeException;

import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Objects;
import javax.crypto.SecretKey;

public final class Message implements Encryptable<Message> {
    private static final Charset CHARACTER_SET = StandardCharsets.UTF_8;
    private static final int MAX_BYTES = 1024;

    private final byte[] messageBytes;

    private final Location nextLocation;

    public Message(byte[] messageBytes, Location nextLocation) {
        if (messageBytes == null || nextLocation == null) {
            throw new IllegalArgumentException("messageBytes and nextLocation must not be null");
        }

        if (messageBytes.length > MAX_BYTES) {
            throw new IllegalArgumentException("Message too long: " + messageBytes.length + " (max " + MAX_BYTES + ")");
        }
        this.messageBytes = messageBytes;
        this.nextLocation = nextLocation;
    }

    public static Message fromString(String message, Location nextLocation) {
        return new Message(message.getBytes(CHARACTER_SET), nextLocation);
    }

    public String getMessage() {
        return new String(messageBytes, CHARACTER_SET);
    }

    public Location getNextLocation() {
        return nextLocation;
    }

    @Override
    public int needed() {
        return Integer.BYTES + MAX_BYTES + nextLocation.needed();
    }

    @Override
    public void encode(ByteBuffer buffer) throws EncodeException {
        int start = buffer.position();
        buffer.putInt(messageBytes.length);
        buffer.put(messageBytes);
        buffer.position(start + 4 + MAX_BYTES);
        nextLocation.encode(buffer);
    }

    public static Message decode(ByteBuffer buffer) throws DecodeException {
        if (buffer.remaining() < Integer.BYTES + MAX_BYTES) {
            throw new DecodeException("Buffer too small for PlainMessage");
        }
        int start = buffer.position();
        int msgLen = buffer.getInt();
        if (msgLen < 0 || msgLen > MAX_BYTES) {
            throw new DecodeException("Invalid message length: " + msgLen);
        }

        byte[] msgBytes = new byte[msgLen];
        buffer.get(msgBytes);
        buffer.position(start + Integer.BYTES + MAX_BYTES);

        Location nextLoc = Location.decode(buffer);
        return new Message(msgBytes, nextLoc);
    }

    public static EncryptionCodec<Message> getCodec(SecretKey key, SecureRandom random) {
        return new AESEncryption<>(Message::decode, key, random);
    }

    @Override
    public boolean equals(Object o) {
        if (o == null || getClass() != o.getClass()) return false;
        Message message = (Message) o;
        return Objects.deepEquals(messageBytes, message.messageBytes)
                && Objects.equals(nextLocation, message.nextLocation);
    }

    @Override
    public int hashCode() {
        return Objects.hash(Arrays.hashCode(messageBytes), nextLocation);
    }
}
