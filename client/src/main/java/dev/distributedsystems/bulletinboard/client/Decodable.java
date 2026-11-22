package dev.distributedsystems.bulletinboard.client;

import java.nio.ByteBuffer;

@FunctionalInterface
public interface Decodable<T> {
    T decode(ByteBuffer buffer) throws DecodeException;
}
