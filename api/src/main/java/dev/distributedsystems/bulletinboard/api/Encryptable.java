package dev.distributedsystems.bulletinboard.api;

public sealed interface Encryptable<T> extends Encodable<T> permits Message {}
