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
import java.util.List;

/**
 * Живой smoke-тест: бьёт в настоящий api.kufar.by через боевой анти-детект-клиент.
 * Запускается вручную; отчёт пишется в build/smoke-result.txt.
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
            List<KufarAd> ads = api.search(new SearchCriteria(17010, "iphone", 300L, 1500L, 7, null, 5));
            report.append("query: cat=17010 query=iphone price=300..1500 rgn=7 size=5").append(NL);
            report.append("ads=").append(ads.size()).append(NL);
            report.append("requests=").append(http.requestCount())
                    .append(" blocks=").append(http.blockCount())
                    .append(" lastError=").append(http.lastError()).append(NL);
            for (KufarAd ad : ads) {
                report.append("---").append(NL)
                        .append("id=").append(ad.id()).append(NL)
                        .append("title=").append(ad.title()).append(NL)
                        .append("price=").append(ad.priceLabel()).append(NL)
                        .append("city=").append(ad.city()).append(" | region=").append(ad.region()).append(NL)
                        .append("category=").append(ad.categoryName()).append(NL)
                        .append("published=").append(ad.publishedAt()).append(NL)
                        .append("url=").append(ad.url()).append(NL)
                        .append("image=").append(ad.mainImage()).append(NL);
            }
            long minPrice = ads.stream().filter(a -> a.priceByn() != null)
                    .mapToLong(a -> a.priceByn() / 100).min().orElse(-1);
            long maxPrice = ads.stream().filter(a -> a.priceByn() != null)
                    .mapToLong(a -> a.priceByn() / 100).max().orElse(-1);
            report.append("priceRange=").append(minPrice).append("..").append(maxPrice)
                    .append(" BYN (ожидалось в 300..1500)").append(NL);
            if (minPrice >= 0 && (minPrice < 300 || maxPrice > 1500)) {
                report.append("!! ФИЛЬТР ЦЕНЫ НЕ ПРИМЕНИЛСЯ").append(NL);
            }
            List<KufarAd> free = api.search(new SearchCriteria(null, null, null, null, null, null, 3));
            report.append("open search ads=").append(free.size()).append(NL);
            report.append("totalRequests=").append(http.requestCount())
                    .append(" blocks=").append(http.blockCount()).append(NL);
        } finally {
            Path out = Path.of("build", "smoke-result.txt");
            Files.createDirectories(out.getParent());
            Files.writeString(out, report.toString());
        }
    }
}
