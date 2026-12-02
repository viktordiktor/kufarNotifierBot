package com.nikanenka.service;

import com.nikanenka.config.AppProperties;
import com.nikanenka.kufar.KufarAd;
import com.nikanenka.kufar.KufarApiClient;
import com.nikanenka.kufar.SearchCriteria;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Честное сравнение цены: медиана по ТАКИМ ЖЕ объявлениям, а не по всей выдаче.
 *
 * Почему нельзя считать по выдаче подписки: в ней лежат разные модели.
 * Puma RS-X за 60 BYN и Nike Air Force за 200 BYN — это разные рынки, и общая
 * медиана покажет «ниже рынка» там, где его нет (и наоборот).
 *
 * Как считаем:
 *  1. берём из названия до трёх значимых слов (обычно бренд + модель);
 *  2. ищем по ним объявления в той же категории (и регионе, если он задан);
 *  3. оставляем только те, у которых эти слова есть в названии — «такие же»;
 *  4. медиана по ним, но только если набралось достаточно объявлений.
 *
 * Результат кэшируется по модели: повторные объявления той же модели не стоят запросов.
 */
@Service
public class ComparablePriceService {

    private static final Logger log = LoggerFactory.getLogger(ComparablePriceService.class);

    /** Слова, которые ничего не говорят о модели. */
    // HashSet, а не Set.of: в списке легко случайно продублировать слово,
    // а Set.of на дубликатах падает с IllegalArgumentException при инициализации класса.
    private static final Set<String> STOPWORDS = new HashSet<>(List.of(
            "кроссовки", "кроссы", "кеды", "ботинки", "полуботинки", "туфли", "сапоги", "сапожки",
            "ботильоны", "сандалии", "босоножки", "тапочки", "сланцы", "обувь", "мокасины",
            "куртка", "пуховик", "пальто", "платье", "футболка", "майка", "джинсы", "брюки",
            "шорты", "свитер", "худи", "толстовка", "кофта", "рубашка", "костюм", "юбка", "топ",
            "лосины", "леггинсы", "одежда", "жилет", "блузка", "кардиган", "пиджак",
            "оригинал", "оригинальные", "оригинальный", "оригинальная", "копия", "реплика",
            "новые", "новый", "новая", "новое", "бу", "размер", "размера", "р-р", "рр",
            "мужские", "мужской", "женские", "женский", "унисекс", "детские", "подростковые",
            "продам", "продаю", "продажа", "срочно", "доставка", "обмен", "торг", "пара",
            "состояние", "отличное", "хорошее", "идеальное", "как", "новое", "подарок",
            "the", "and", "with", "for", "size", "men", "women", "mens", "womens", "original",
            "replica", "used", "condition", "sale", "shoe", "shoes", "sneakers"));

    private final KufarApiClient apiClient;
    private final AppProperties properties;
    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();

    private record CacheEntry(ComparablePrice price, long createdAt) {
    }

    public ComparablePriceService(KufarApiClient apiClient, AppProperties properties) {
        this.apiClient = apiClient;
        this.properties = properties;
    }

    /** Найденная «рыночная» цена для объявления. */
    public record ComparablePrice(long medianByn, int sampleSize, String query) {
    }

    /**
     * @param categoryId категория подписки (обязательна: сравниваем только внутри неё)
     * @param regionId   регион подписки или null — тогда по всей стране
     */
    public Optional<ComparablePrice> estimate(KufarAd ad, Integer categoryId, Integer regionId) {
        AppProperties.Analysis config = properties.getAnalysis();
        if (!config.isComparablePriceEnabled() || categoryId == null) {
            return Optional.empty();
        }
        List<String> tokens = modelTokens(ad.title());
        if (tokens.isEmpty()) {
            return Optional.empty();
        }
        int maxTokens = Math.max(1, config.getComparableMaxTokens());
        List<String> keyTokens = tokens.subList(0, Math.min(maxTokens, tokens.size()));
        String cacheKey = categoryId + "|" + regionId + "|" + String.join(" ", keyTokens);

        CacheEntry cached = cache.get(cacheKey);
        if (cached != null && isFresh(cached, config.getComparableCacheHours())) {
            return Optional.ofNullable(cached.price());
        }

        int minSamples = Math.max(3, config.getComparableMinSamples());
        for (int take = keyTokens.size(); take >= 1; take--) {
            List<String> used = keyTokens.subList(0, take);
            String query = String.join(" ", used);
            List<KufarAd> found = apiClient.search(
                    new SearchCriteria(categoryId, query, null, null, regionId, null, 50));
            List<KufarAd> similar = new ArrayList<>();
            for (KufarAd candidate : found) {
                if (candidate.id() == ad.id()) {
                    continue;
                }
                if (candidate.priceByn() == null || candidate.priceByn() <= 0) {
                    continue;
                }
                if (hasAllTokens(candidate.title(), used)) {
                    similar.add(candidate);
                }
            }
            Long median = PriceStats.medianByn(similar, minSamples);
            if (median != null) {
                ComparablePrice price = new ComparablePrice(median, similar.size(), query);
                log.debug("Медиана '{}' по {} похожим: {}", query, similar.size(), median);
                cache.put(cacheKey, new CacheEntry(price, System.currentTimeMillis()));
                return Optional.of(price);
            }
        }
        // Negative-кэш: не долбим kufar повторно теми же запросами.
        cache.put(cacheKey, new CacheEntry(null, System.currentTimeMillis()));
        if (cache.size() > 1000) {
            cache.clear();
        }
        return Optional.empty();
    }

    private boolean isFresh(CacheEntry entry, int hours) {
        long ttl = Math.max(1, hours) * 3_600_000L;
        return System.currentTimeMillis() - entry.createdAt() < ttl;
    }

    static boolean hasAllTokens(String title, List<String> tokens) {
        List<String> words = normalize(title);
        for (String token : tokens) {
            if (!words.contains(token)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Значимые слова названия: бренд и модель, без «кроссовки/оригинал/размер».
     * Порядок сохраняется — бренд обычно идёт первым.
     */
    static List<String> modelTokens(String title) {
        Set<String> result = new LinkedHashSet<>();
        for (String token : normalize(title)) {
            if (token.length() < 3 || STOPWORDS.contains(token) || token.matches("\\d+")) {
                continue;
            }
            result.add(token);
        }
        return new ArrayList<>(result);
    }

    private static List<String> normalize(String raw) {
        if (raw == null) {
            return List.of();
        }
        String cleaned = raw.toLowerCase()
                .replace('ё', 'е')
                .replaceAll("[^a-zа-я0-9]+", " ")
                .trim();
        if (cleaned.isEmpty()) {
            return List.of();
        }
        List<String> words = new ArrayList<>();
        for (String word : cleaned.split(" ")) {
            if (!word.isEmpty()) {
                words.add(word);
            }
        }
        return words;
    }
}
