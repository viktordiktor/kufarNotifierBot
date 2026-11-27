package com.nikanenka.antidetect;

/**
 * Согласованный набор сигналов одного реального браузера.
 * Важно: UA, Client Hints, платформа и язык должны соответствовать друг другу,
 * иначе набор заголовков сам становится маркером бота.
 */
public record BrowserProfile(
        String id,
        String userAgent,
        String platform,
        String secChUa,
        String acceptLanguage,
        boolean mobile,
        boolean clientHints
) {
}
