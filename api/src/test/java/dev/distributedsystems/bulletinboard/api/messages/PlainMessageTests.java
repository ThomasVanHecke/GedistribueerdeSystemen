package dev.distributedsystems.bulletinboard.api.messages;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import static org.junit.jupiter.api.Assertions.*;

class PlainMessageTest {
    private SecretKey aesKey;
    private Cipher encryptCipher;
    private Cipher decryptCipher;

    @BeforeEach
    void setUp() throws Exception {
        KeyGenerator keyGen = KeyGenerator.getInstance("AES");
        keyGen.init(128);
        aesKey = keyGen.generateKey();

        encryptCipher = Cipher.getInstance("AES/ECB/PKCS5Padding");
        encryptCipher.init(Cipher.ENCRYPT_MODE, aesKey);

        decryptCipher = Cipher.getInstance("AES/ECB/PKCS5Padding");
        decryptCipher.init(Cipher.DECRYPT_MODE, aesKey);
    }

    @Nested
    @DisplayName("Constructor validation")
    class ConstructorValidation {

        @Test
        @DisplayName("Accepts tag exactly at max length")
        void acceptsTagAtMaxLength() {
            byte[] tag = new byte[PlainMessage.TAG_MAX_LEN];
            assertDoesNotThrow(() -> new PlainMessage(0, tag, "hello"));
        }

        @Test
        @DisplayName("Rejects tag exceeding max length")
        void rejectsTagTooLarge() {
            byte[] tag = new byte[PlainMessage.TAG_MAX_LEN + 1];
            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                    () -> new PlainMessage(0, tag, "hello"));
            assertEquals("tag length too large", ex.getMessage());
        }

        @Test
        @DisplayName("Accepts message exactly at max length")
        void acceptsMessageAtMaxLength() {
            String message = "a".repeat(PlainMessage.MESSAGE_MAX_LEN);
            assertDoesNotThrow(() -> new PlainMessage(0, new byte[4], message));
        }

        @Test
        @DisplayName("Rejects message exceeding max length")
        void rejectsMessageTooLarge() {
            String message = "a".repeat(PlainMessage.MESSAGE_MAX_LEN + 1);
            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                    () -> new PlainMessage(0, new byte[4], message));
            assertEquals("message length too large", ex.getMessage());
        }

        @Test
        @DisplayName("Rejects multi-byte message exceeding max byte length")
        void rejectsMultiByteMessageTooLarge() {
            String message = "\uD83D\uDE00".repeat(1025);
            assertThrows(IllegalArgumentException.class,
                    () -> new PlainMessage(0, new byte[4], message));
        }

        @Test
        @DisplayName("Accepts empty message and empty tag")
        void acceptsEmptyMessageAndTag() {
            PlainMessage pm = new PlainMessage(7, new byte[0], "");
            assertEquals(7, pm.getNextIndex());
            assertArrayEquals(new byte[0], pm.getNextTag());
            assertEquals("", pm.getMessage());
            assertEquals(0, pm.getMessageBytes().length);
        }

        @Test
        @DisplayName("Exposes constructor arguments via getters")
        void gettersReturnConstructorArguments() {
            byte[] tag = {1, 2, 3};
            PlainMessage pm = new PlainMessage(42, tag, "hello world");
            assertEquals(42, pm.getNextIndex());
            assertArrayEquals(tag, pm.getNextTag());
            assertEquals("hello world", pm.getMessage());
            assertArrayEquals("hello world".getBytes(PlainMessage.CHARSET), pm.getMessageBytes());
        }
    }

    @Nested
    @DisplayName("fromBytes")
    class FromBytes {
        @Test
        @DisplayName("Round-trips a plain message")
        void roundTrips() {
            byte[] tag = {9, 8, 7, 6};
            PlainMessage original = new PlainMessage(5, tag, "round trip message");

            PlainMessage restored = PlainMessage.fromBytes(original.getBytes());

            assertEquals(original.getNextIndex(), restored.getNextIndex());
            assertArrayEquals(original.getNextTag(), restored.getNextTag());
            assertEquals(original.getMessage(), restored.getMessage());
            assertArrayEquals(original.getMessageBytes(), restored.getMessageBytes());
        }

        @Test
        @DisplayName("Round-trips an empty message and tag")
        void roundTripsEmpty() {
            PlainMessage original = new PlainMessage(-1, new byte[0], "");
            PlainMessage restored = PlainMessage.fromBytes(original.getBytes());
            assertEquals(-1, restored.getNextIndex());
            assertArrayEquals(new byte[0], restored.getNextTag());
            assertEquals("", restored.getMessage());
        }

        @Test
        @DisplayName("Round-trips UTF-8 multi-byte content")
        void roundTripsUtf8() {
            String msg = "héllo 🌍 世界";
            PlainMessage original = new PlainMessage(3, "tag".getBytes(PlainMessage.CHARSET), msg);
            PlainMessage restored = PlainMessage.fromBytes(original.getBytes());
            assertEquals(msg, restored.getMessage());
        }

        @Test
        @DisplayName("Rejects negative message length")
        void rejectsNegativeMessageLength() {
            java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(4 + 4 + 4);
            buf.putInt(-1);
            buf.putInt(0);
            buf.putInt(0);
            assertThrows(IllegalArgumentException.class,
                    () -> PlainMessage.fromBytes(buf.array()));
        }

        @Test
        @DisplayName("Rejects message length greater than remaining bytes")
        void rejectsMessageLengthTooLargeForBuffer() {
            java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(4 + 3);
            buf.putInt(100);
            buf.put(new byte[]{1, 2, 3});
            assertThrows(IllegalArgumentException.class,
                    () -> PlainMessage.fromBytes(buf.array()));
        }

        @Test
        @DisplayName("Rejects message length greater than max")
        void rejectsMessageLengthOverMax() {
            java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(4 + PlainMessage.MESSAGE_MAX_LEN + 1);
            buf.putInt(PlainMessage.MESSAGE_MAX_LEN + 1);
            buf.put(new byte[PlainMessage.MESSAGE_MAX_LEN + 1]);
            assertThrows(IllegalArgumentException.class,
                    () -> PlainMessage.fromBytes(buf.array()));
        }

        @Test
        @DisplayName("Rejects negative tag length")
        void rejectsNegativeTagLength() {
            byte[] msg = "hi".getBytes(PlainMessage.CHARSET);
            java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(4 + msg.length + 4 + 4);
            buf.putInt(msg.length);
            buf.put(msg);
            buf.putInt(0);
            buf.putInt(-1);
            assertThrows(IllegalArgumentException.class,
                    () -> PlainMessage.fromBytes(buf.array()));
        }

        @Test
        @DisplayName("Rejects tag length greater than remaining bytes")
        void rejectsTagLengthTooLargeForBuffer() {
            byte[] msg = "hi".getBytes(PlainMessage.CHARSET);
            java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(4 + msg.length + 4 + 4 + 1);
            buf.putInt(msg.length);
            buf.put(msg);
            buf.putInt(0);
            buf.putInt(10);
            buf.put((byte) 1);
            assertThrows(IllegalArgumentException.class,
                    () -> PlainMessage.fromBytes(buf.array()));
        }

        @Test
        @DisplayName("Rejects tag length greater than max")
        void rejectsTagLengthOverMax() {
            byte[] msg = "hi".getBytes(PlainMessage.CHARSET);
            int tagLen = PlainMessage.TAG_MAX_LEN + 1;
            java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(4 + msg.length + 4 + 4 + tagLen);
            buf.putInt(msg.length);
            buf.put(msg);
            buf.putInt(0);
            buf.putInt(tagLen);
            buf.put(new byte[tagLen]);
            assertThrows(IllegalArgumentException.class,
                    () -> PlainMessage.fromBytes(buf.array()));
        }
    }

    @Nested
    @DisplayName("toEncryptedMessage")
    class ToEncryptedMessage {
        @Test
        @DisplayName("Payload decrypts back to the original PlainMessage")
        void payloadRoundTrips() throws Exception {
            PlainMessage current = new PlainMessage(99, "tag".getBytes(PlainMessage.CHARSET), "secret payload");

            EncryptedMessage em = current.toEncryptedMessage(encryptCipher);
            PlainMessage restored = em.toPlainMessage(decryptCipher);

            assertEquals(current.getNextIndex(), restored.getNextIndex());
            assertArrayEquals(current.getNextTag(), restored.getNextTag());
            assertEquals(current.getMessage(), restored.getMessage());
        }

        @Test
        @DisplayName("Payload is not plaintext")
        void payloadIsEncrypted() throws Exception {
            PlainMessage current = new PlainMessage(1, new byte[]{1}, "plaintext-visible?");

            EncryptedMessage em = current.toEncryptedMessage(encryptCipher);

            String payloadAsString = new String(em.getPayload(), PlainMessage.CHARSET);
            assertFalse(payloadAsString.contains("plaintext-visible?"));
        }
    }
}