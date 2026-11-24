package dev.distributedsystems.bulletinboard.client;

import java.nio.ByteBuffer;

public interface Encodable<T> {
    int needed();

    void encode(ByteBuffer buffer) throws EncodeException;
}
