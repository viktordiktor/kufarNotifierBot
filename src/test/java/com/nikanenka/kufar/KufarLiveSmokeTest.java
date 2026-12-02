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
import com.nikanenka.kufar.FilterParams;
import com.nikanenka.kufar.KufarCatalog;
import com.nikanenka.service.ComparablePriceService;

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

            // боевой кейс пользователя: мужская обувь, размеры 41,5/42/42,5, кроссовки,
            // частные, б/у, до 250 BYN, Минск, слова «любое из»
            com.nikanenka.domain.Subscription shoes = new com.nikanenka.domain.Subscription();
            shoes.setCategoryId(19020);
            shoes.setPriceMax(250L);
            shoes.setRegionId(7);
            shoes.setMatchMode("ANY");
            shoes.setIncludeWords("nike, adidas, puma, reebok, mizuno, asics, diadora, new balance");
            shoes.setExcludeWords("реплика, копия, подделка");
            Map<String, List<String>> shoeFilters = new LinkedHashMap<>();
            shoeFilters.put("mss", List.of("21", "6", "22"));
            shoeFilters.put("mst", List.of("9"));
            shoeFilters.put("cmp", List.of("0"));
            shoeFilters.put("cnd", List.of("1"));
            shoes.setFilters(FilterParams.encode(shoeFilters));

            Map<String, List<String>> serverSide = KufarCatalog.serverParams(
                    FilterParams.decode(shoes.getFilters()));
            List<KufarAd> shoeFound = api.search(new SearchCriteria(19020, null, null, 250L, 7, null,
                    100, serverSide));
            List<KufarAd> shoeMatched = shoeFound.stream().filter(ad -> matcher.matches(shoes, ad)).toList();
            report.append(NL).append("== Мужская обувь 41,5-42,5, кроссовки, частные, б/у, до 250, Минск ==").append(NL)
                    .append("параметры на сервер: ").append(serverSide.keySet()).append(NL)
                    .append("свежих получено: ").append(shoeFound.size())
                    .append(", подошло под всё: ").append(shoeMatched.size()).append(NL);
            for (KufarAd ad : shoeMatched.subList(0, Math.min(6, shoeMatched.size()))) {
                report.append("  - ").append(ad.title()).append(" | ").append(ad.priceLabel())
                        .append(" | ").append(ad.attribute("men_shoes_size")).append(NL);
            }

            // /why: загрузка конкретного объявления по ссылке и причины отказа
            com.nikanenka.service.AdInspector inspector = new com.nikanenka.service.AdInspector(
                    http, api, JsonMapper.builder().build());
            report.append(NL).append("== /why для 1098239852 (кроссовки Adidas, р. 43) ==").append(NL);
            java.util.Optional<KufarAd> inspected =
                    inspector.inspect("https://www.kufar.by/item/1098239852");
            if (inspected.isEmpty()) {
                report.append("не удалось загрузить объявление").append(NL);
            } else {
                KufarAd ad = inspected.get();
                report.append("название: ").append(ad.title()).append(NL)
                        .append("цена: ").append(ad.priceLabel()).append(NL)
                        .append("размер: ").append(ad.attribute("men_shoes_size")).append(NL)
                        .append("причины отказа: ").append(matcher.explain(shoes, ad)).append(NL);
            }

            // сравнение с «такими же» на разных категориях: обувь, стиралки, наушники, авто, холодильники
            com.nikanenka.service.ComparablePriceService comparables =
                    new com.nikanenka.service.ComparablePriceService(api, props);
            int[][] niches = {{19020, 0}, {15040, 0}, {5100, 0}, {2010, 0}, {15020, 0}};
            report.append(NL).append("== Сравнение с «такими же» по категориям ==").append(NL);
            for (int[] niche : niches) {
                int category = niche[0];
                List<KufarAd> feed = api.search(new SearchCriteria(category, null, null, null, null, null, 8));
                report.append("-- ").append(KufarCatalog.categoryName(category)).append(NL);
                int shown = 0;
                for (KufarAd sample : feed) {
                    if (shown >= 2 || sample.priceByn() == null) {
                        continue;
                    }
                    var comparable = comparables.estimate(sample, category, null);
                    report.append("   • ").append(sample.title()).append(" — ").append(sample.priceLabel());
                    if (comparable.isPresent()) {
                        report.append(" | медиана ").append(KufarAd.formatByn(comparable.get().medianByn()))
                                .append(" по ").append(comparable.get().sampleSize())
                                .append(" похожим (запрос: ").append(comparable.get().query()).append(')');
                    } else {
                        report.append(" | похожих не набралось");
                    }
                    report.append(NL);
                    shown++;
                }
            }

            // регрессия бага: «Iphone 12 256gb» за 450 BYN не должен получать медиану 2350
            report.append(NL).append("== Баг-кейс: Iphone 12 256gb за 450 BYN ==").append(NL);
            KufarAd bugCase = new KufarAd(999_999_999L, "Iphone 12 256gb", "", 45000L, null, "BYR",
                    17010, "Мобильные телефоны", "Минск", "Минск", java.time.Instant.now(),
                    "https://www.kufar.by/item/999999999", List.of(), "", false, Map.of());
            var bugComparable = comparables.estimate(bugCase, 17010, null);
            if (bugComparable.isEmpty()) {
                report.append("метка не ставится (похожих не набралось)").append(NL);
            } else {
                report.append("запрос: ").append(bugComparable.get().query())
                        .append(" | медиана: ").append(KufarAd.formatByn(bugComparable.get().medianByn()))
                        .append(" BYN по ").append(bugComparable.get().sampleSize()).append(" похожим")
                        .append(NL);
            }
            // реальное объявление: у него есть id модели и памяти — точный путь
            List<KufarAd> phones = api.search(new SearchCriteria(17010, "iphone 12 pro",
                    null, null, null, null, 5));
            for (KufarAd realPhone : phones) {
                if (realPhone.priceByn() == null) {
                    continue;
                }
                report.append("реальное: ").append(realPhone.title()).append(" — ")
                        .append(realPhone.priceLabel())
                        .append(" | модель=").append(realPhone.attribute("phones_model"))
                        .append(", память=").append(realPhone.attribute("phablet_phones_memory"));
                var realComparable = comparables.estimate(realPhone, 17010, null);
                report.append(" → ").append(realComparable
                        .map(c -> "медиана " + KufarAd.formatByn(c.medianByn()) + " по "
                                + c.sampleSize() + " (база: " + c.query() + ")")
                        .orElse("нет данных"));
                report.append(NL);
                break;
            }

            KufarAd proCase = new KufarAd(999_999_998L, "iPhone 13 Pro 256gb", "", 120000L, null, "BYR",
                    17010, "Мобильные телефоны", "Минск", "Минск", java.time.Instant.now(),
                    "https://www.kufar.by/item/999999998", List.of(), "", false, Map.of());
            var proComparable = comparables.estimate(proCase, 17010, null);
            report.append("iPhone 13 Pro 256gb → запрос: ")
                    .append(proComparable.map(ComparablePriceService.ComparablePrice::query).orElse("нет данных"))
                    .append(proComparable.isPresent()
                            ? " | медиана " + KufarAd.formatByn(proComparable.get().medianByn()) + " BYN"
                            : "")
                    .append(NL);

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
