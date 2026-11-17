package dev.distributedsystems.bulletinboard.client;

import dev.distributedsystems.bulletinboard.api.DoubleHashedLocation;
import dev.distributedsystems.bulletinboard.api.SingleHashedLocation;
import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Objects;

public record Location(byte[] seed) implements Encodable<Location> {
    private static final int SEED_BYTES = 32;

    public Location {
        if (seed.length != SEED_BYTES) {
            throw new IllegalArgumentException("seed must be equal to " + SEED_BYTES + " is " + seed.length);
        }
    }

    public static Location random(SecureRandom random) {
        byte[] bytes = new byte[SEED_BYTES];
        random.nextBytes(bytes);
        return new Location(bytes);
    }

    public SingleHashedLocation toSingleHashedLocation() {
        return SingleHashedLocation.fromBuffer(seed);
    }

    public DoubleHashedLocation toDoubleHashedLocation() {
        return toSingleHashedLocation().toDoubleHashedLocation();
    }

    @Override
    public int needed() {
        return Integer.BYTES + seed.length;
    }

    @Override
    public void encode(ByteBuffer buffer) throws EncodeException {
        buffer.putInt(seed.length);
        buffer.put(seed);
    }

    public static Location decode(ByteBuffer buffer) throws DecodeException {
        if (buffer.remaining() < Integer.BYTES) {
            throw new DecodeException("Buffer too small for seed length");
        }
        int seedLen = buffer.getInt();
        if (seedLen > buffer.remaining() || seedLen != SEED_BYTES) {
            throw new DecodeException("Invalid seed length: " + seedLen + " (" + buffer.remaining() + "b in buffer)");
        }

        byte[] seedBytes = new byte[seedLen];
        buffer.get(seedBytes);

        return new Location(seedBytes);
    }

    @Override
    public boolean equals(Object o) {
        if (o == null || getClass() != o.getClass()) return false;
        Location location = (Location) o;
        return Objects.deepEquals(seed, location.seed);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(seed);
    }
}
