package dev.distributedsystems.bulletinboard.api;

import java.io.Serializable;
import java.nio.ByteBuffer;

public record ChallengeRequest(int payloadLength, byte[] payloadHash, DoubleHashedLocation loc)
        implements Serializable, Encodable<ChallengeRequest> {
    @Override
    public int needed() {
        return Integer.BYTES + Integer.BYTES + payloadHash.length + Integer.BYTES + loc.doubleHash().length;
    }

    @Override
    public void encode(ByteBuffer buffer) throws EncodeException {
        buffer.putInt(payloadLength);
        buffer.putInt(payloadHash.length);
        buffer.put(payloadHash);
        buffer.putInt(loc.doubleHash().length);
        buffer.put(loc.doubleHash());
    }
}
