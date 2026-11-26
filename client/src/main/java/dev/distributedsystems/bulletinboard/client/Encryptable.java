package dev.distributedsystems.bulletinboard.client;

import dev.distributedsystems.bulletinboard.api.Encodable;

public sealed interface Encryptable<T> extends Encodable<T> permits Message {}
