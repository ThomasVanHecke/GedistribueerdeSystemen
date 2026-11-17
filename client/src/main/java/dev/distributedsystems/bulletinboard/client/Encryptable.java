package dev.distributedsystems.bulletinboard.client;

public sealed interface Encryptable<T> extends Encodable<T> permits Message {}
