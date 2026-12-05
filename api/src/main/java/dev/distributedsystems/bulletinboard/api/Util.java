package dev.distributedsystems.bulletinboard.api;

public class Util {
    public static boolean hasLeadingZeroBits(byte[] hash, int diff) {
        if (diff < 0 || diff > hash.length * 8) {
            return false;
        }
        int fullBytes = diff / 8;
        int remainingBits = diff % 8;

        for (int i = 0; i < fullBytes; i++) {
            if (hash[i] != 0) {
                return false;
            }
        }
        if (remainingBits > 0) {
            int mask = (0xFF << (8 - remainingBits)) & 0xFF;
            return (hash[fullBytes] & mask) == 0;
        }
        return true;
    }

    public static void putLongBigEndian(byte[] buf, int offset, long value) {
        for (int i = 7; i >= 0; i--) {
            buf[offset + i] = (byte) (value & 0xFF);
            value >>>= 8;
        }
    }
}
