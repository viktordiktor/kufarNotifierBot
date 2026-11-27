package com.nikanenka.antidetect;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Собирает заголовки так, как их отправляет настоящий браузер при XHR-запросе.
 * Порядок близок к алфавитному, как в Chromium (порядок заголовков тоже является отпечатком).
 */
public final class HeaderFactory {

    public static final String KUFAR_ORIGIN = "https://www.kufar.by";

    private HeaderFactory() {
    }

    public static Map<String, String> forApi(BrowserProfile profile, String referer) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("accept", "application/json, text/plain, */*");
        headers.put("accept-language", profile.acceptLanguage());
        headers.put("origin", KUFAR_ORIGIN);
        headers.put("priority", "u=1, i");
        headers.put("referer", referer != null ? referer : KUFAR_ORIGIN + "/");
        if (profile.clientHints()) {
            headers.put("sec-ch-ua", profile.secChUa());
            headers.put("sec-ch-ua-mobile", profile.mobile() ? "?1" : "?0");
            headers.put("sec-ch-ua-platform", profile.platform());
        }
        headers.put("sec-fetch-dest", "empty");
        headers.put("sec-fetch-mode", "cors");
        headers.put("sec-fetch-site", "same-site");
        headers.put("user-agent", profile.userAgent());
        return headers;
    }

    public static Map<String, String> forDocument(BrowserProfile profile) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8");
        headers.put("accept-language", profile.acceptLanguage());
        if (profile.clientHints()) {
            headers.put("sec-ch-ua", profile.secChUa());
            headers.put("sec-ch-ua-mobile", profile.mobile() ? "?1" : "?0");
            headers.put("sec-ch-ua-platform", profile.platform());
        }
        headers.put("sec-fetch-dest", "document");
        headers.put("sec-fetch-mode", "navigate");
        headers.put("sec-fetch-site", "none");
        headers.put("sec-fetch-user", "?1");
        headers.put("upgrade-insecure-requests", "1");
        headers.put("user-agent", profile.userAgent());
        return headers;
    }
}
