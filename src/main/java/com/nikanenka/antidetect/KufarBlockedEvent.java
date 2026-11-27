package com.nikanenka.antidetect;

/**
 * Событие «нас притормозили»: нужно уведомить владельца и помолчать.
 */
public record KufarBlockedEvent(String reason, int statusCode, int strikes, long cooldownSeconds) {
}
