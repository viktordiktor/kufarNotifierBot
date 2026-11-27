package com.nikanenka.antidetect;

import java.util.List;

/**
 * Пул реалистичных браузерных профилей (десктоп + мобильные, разные движки).
 * Client Hints отправляют только Chromium-браузеры, Firefox и Safari — нет.
 */
public final class BrowserProfiles {

    private static final String NY = "\"Not_A Brand\";v=\"24\"";

    private BrowserProfiles() {
    }

    public static List<BrowserProfile> all() {
        return List.of(
                new BrowserProfile(
                        "chrome-131-win",
                        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
                        "\"Windows\"",
                        "\"Google Chrome\";v=\"131\", \"Chromium\";v=\"131\", " + NY,
                        "ru-RU,ru;q=0.9,en-US;q=0.8,en;q=0.7",
                        false, true),
                new BrowserProfile(
                        "chrome-130-mac",
                        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36",
                        "\"macOS\"",
                        "\"Google Chrome\";v=\"130\", \"Chromium\";v=\"130\", " + NY,
                        "ru-RU,ru;q=0.9,en-US;q=0.8,en;q=0.6",
                        false, true),
                new BrowserProfile(
                        "edge-131-win",
                        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0",
                        "\"Windows\"",
                        "\"Microsoft Edge\";v=\"131\", \"Chromium\";v=\"131\", " + NY,
                        "ru-BY,ru;q=0.9,en-US;q=0.8,en;q=0.7",
                        false, true),
                new BrowserProfile(
                        "firefox-133-win",
                        "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:133.0) Gecko/20100101 Firefox/133.0",
                        "\"Windows\"",
                        null,
                        "ru-RU,ru;q=0.8,en-US;q=0.5,en;q=0.3",
                        false, false),
                new BrowserProfile(
                        "chrome-131-android",
                        "Mozilla/5.0 (Linux; Android 14; SM-S918B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
                        "\"Android\"",
                        "\"Google Chrome\";v=\"131\", \"Chromium\";v=\"131\", " + NY,
                        "ru-RU,ru;q=0.9,en-US;q=0.8,en;q=0.7",
                        true, true),
                new BrowserProfile(
                        "safari-17-ios",
                        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1",
                        "\"iOS\"",
                        null,
                        "ru-RU,ru;q=0.9",
                        true, false)
        );
    }
}
