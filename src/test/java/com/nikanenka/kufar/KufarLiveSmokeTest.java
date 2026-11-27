package com.nikanenka.kufar;

import com.nikanenka.antidetect.AdaptiveRateLimiter;
import com.nikanenka.antidetect.CookieJarStore;
import com.nikanenka.antidetect.KufarHttpClient;
import com.nikanenka.antidetect.ProfileRotator;
import com.nikanenka.antidetect.ProxyPool;
import com.nikanenka.config.AppProperties;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Живой smoke-тест боевым клиентом против настоящего api.kufar.by.
 * Проверяет, что атрибутные фильтры (размеры, авто) реально применяются на стороне kufar.
 * Запуск: .\gradlew.bat liveTest
 */
@Tag("live")
class KufarLiveSmokeTest {

    private static final String NL = System.lineSeparator();

    @Test
    void hitsRealKufarApi() throws Exception {
        AppProperties props = new AppProperties();
        props.getStorage().setDataDir("./build/smoke-data");

        CookieJarStore jar = new CookieJarStore(props);
        ProfileRotator rotator = new ProfileRotator(props);
        ProxyPool pool = new ProxyPool(props);
        AdaptiveRateLimiter limiter = new AdaptiveRateLimiter(props);
        KufarHttpClient http = new KufarHttpClient(props, rotator, jar, pool, limiter, event -> { });
        KufarApiClient api = new KufarApiClient(http, JsonMapper.builder().build());

        StringBuilder report = new StringBuilder();
        try {
            report.append("== Телефоны: cat=17010, iphone, 300-1500 BYN, Минск ==").append(NL);
            run(api, report, new SearchCriteria(17010, "iphone", 300L, 1500L, 7, null, 5),
                    "price", 300, 1500);

            Map<String, List<String>> shoeSizes = new LinkedHashMap<>();
            shoeSizes.put("wss", List.of("3", "4")); // 35 и 36
            report.append(NL).append("== Женская обувь: cat=8100, размеры 35 и 36 ==").append(NL);
            run(api, report, new SearchCriteria(8100, null, null, null, null, null, 10, shoeSizes),
                    "women_shoes_size", 0, 0);

            Map<String, List<String>> clothesSize = new LinkedHashMap<>();
            clothesSize.put("wcs", List.of("4")); // 46 (M)
            report.append(NL).append("== Женская одежда: cat=8080, размер 46 (M) ==").append(NL);
            run(api, report, new SearchCriteria(8080, null, null, null, null, null, 10, clothesSize),
                    "women_clothes_size", 0, 0);

            Map<String, List<String>> carFilters = new LinkedHashMap<>();
            carFilters.put("crg", List.of("1")); // автоматическая
            carFilters.put("cre", List.of("1")); // бензин
            carFilters.put("crt", List.of("5")); // внедорожник
            report.append(NL).append("== Авто: cat=2010, автомат + бензин + внедорожник ==").append(NL);
            run(api, report, new SearchCriteria(2010, null, null, null, null, null, 10, carFilters),
                    "cars_gearbox|cars_engine|cars_type", 0, 0);

            Map<String, List<String>> privateNew = new LinkedHashMap<>();
            privateNew.put("cmp", List.of("0")); // частные
            privateNew.put("cnd", List.of("2")); // новые
            report.append(NL).append("== Телефоны: только частники, только новые ==").append(NL);
            run(api, report, new SearchCriteria(17010, null, null, null, null, null, 8, privateNew),
                    "condition", 0, 0);

            Map<String, List<String>> companyNew = new LinkedHashMap<>();
            companyNew.put("cmp", List.of("1")); // компании
            companyNew.put("cnd", List.of("2")); // новые
            report.append(NL).append("== Авто: только компании, только новые ==").append(NL);
            run(api, report, new SearchCriteria(2010, null, null, null, null, null, 8, companyNew),
                    "condition", 0, 0);

            // OR-режим: без query забираем свежие объявления категории и отбираем локально
            com.nikanenka.domain.Subscription anySub = new com.nikanenka.domain.Subscription();
            anySub.setIncludeWords("nike, adidas");
            anySub.setMatchMode("ANY");
            com.nikanenka.service.AdMatcher matcher = new com.nikanenka.service.AdMatcher();
            List<KufarAd> wide = api.search(new SearchCriteria(8080, null, null, null, null, null, 100));
            List<KufarAd> matched = wide.stream().filter(ad -> matcher.matches(anySub, ad)).toList();
            report.append(NL).append("== Одежда: «хотя бы одно слово» (nike, adidas) ==").append(NL)
                    .append("взято свежих: ").append(wide.size())
                    .append(", подошло: ").append(matched.size()).append(NL);
            for (KufarAd ad : matched.subList(0, Math.min(5, matched.size()))) {
                report.append("  - ").append(ad.title()).append(NL);
            }

            report.append(NL).append("итого запросов=").append(http.requestCount())
                    .append(" блокировок=").append(http.blockCount())
                    .append(" ошибок=").append(http.failureCount()).append(NL);
        } finally {
            Path out = Path.of("build", "smoke-result.txt");
            Files.createDirectories(out.getParent());
            Files.writeString(out, report.toString());
        }
    }

    private void run(KufarApiClient api, StringBuilder report, SearchCriteria criteria,
                     String check, long priceMin, long priceMax) {
        List<KufarAd> ads = api.search(criteria);
        report.append("объявлений: ").append(ads.size()).append(NL);
        if (ads.isEmpty()) {
            report.append("!! ПУСТО — фильтр мог быть отвергнут API").append(NL);
            return;
        }
        for (KufarAd ad : ads) {
            report.append("  - ").append(ad.priceLabel()).append(" | ").append(ad.title());
            if (ad.city() != null) {
                report.append(" | ").append(ad.city());
            }
            report.append(" | продавец=").append(ad.companyAd() ? "компания" : "частник");
            for (String key : check.split("\\|")) {
                String value = ad.attribute(key);
                if (!value.isBlank()) {
                    report.append(" | ").append(key).append('=').append(value);
                }
            }
            report.append(NL);
        }
        if (priceMax > 0) {
            long minPrice = ads.stream().filter(a -> a.priceByn() != null)
                    .mapToLong(a -> a.priceByn() / 100).min().orElse(-1);
            long maxPrice = ads.stream().filter(a -> a.priceByn() != null)
                    .mapToLong(a -> a.priceByn() / 100).max().orElse(-1);
            report.append("  диапазон цен: ").append(minPrice).append("..").append(maxPrice)
                    .append(" BYN (ожидалось ").append(priceMin).append("..").append(priceMax).append(')').append(NL);
        }
    }
}
