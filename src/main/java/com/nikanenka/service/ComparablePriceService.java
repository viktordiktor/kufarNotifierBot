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
import java.util.regex.Pattern;

/**
 * Честное сравнение цены: медиана по ТАКИМ ЖЕ объявлениям, а не по всей выдаче.
 *
 * Почему нельзя считать по выдаче подписки: в ней лежат разные модели.
 * Puma RS-X за 60 BYN и Nike Air Force за 200 BYN — это разные рынки, и общая
 * медиана покажет «ниже рынка» там, где его нет (и наоборот).
 *
 * Как выделяем «ту же модель». Бренд в параметрах объявления есть не всегда
 * (у авто его нет вовсе), причём имя параметра зависит от категории
 * (ccab у стиралок, hdbr у наушников), поэтому опираемся на название, но
 * вычищаем из него всё, что не относится к модели:
 *   1. слова из названия категории («Кроссовки», «Стиральные машины», «Наушники»);
 *   2. словарь товарных слов и служебных прилагательных («оригинал», «рабочая», «новые»);
 *   3. числа и короткие обрывки, но артикулы вида WH-1000XM4 сохраняются
 *      (дефис становится пробелом, «1000xm4» остаётся значимым словом).
 * Дальше ищем по оставшимся словам в той же категории и регионе и оставляем
 * только объявления, где эти слова есть В НАЗВАНИИ.
 *
 * Результат кэшируется по модели: повторные объявления той же модели не стоят запросов.
 */
@Service
public class ComparablePriceService {

    private static final Logger log = LoggerFactory.getLogger(ComparablePriceService.class);

    /**
     * Слова, которые не описывают модель: тип товара и служебные прилагательные.
     * HashSet, а не Set.of: в списке легко случайно продублировать слово,
     * а Set.of на дубликатах падает при инициализации класса.
     */
    private static final Set<String> STOPWORDS = new HashSet<>(List.of(
            // обувь и одежда
            "кроссовки", "кроссы", "кеды", "ботинки", "полуботинки", "туфли", "сапоги", "сапожки",
            "ботильоны", "сандалии", "босоножки", "тапочки", "сланцы", "обувь", "мокасины",
            "куртка", "пуховик", "пальто", "платье", "футболка", "майка", "джинсы", "брюки",
            "шорты", "свитер", "худи", "толстовка", "кофта", "рубашка", "костюм", "юбка", "топ",
            "лосины", "леггинсы", "одежда", "жилет", "блузка", "кардиган", "пиджак", "носки",
            // техника и товары
            "стиральная", "стиральные", "машина", "машины", "машинка", "автомобиль", "авто", "автоs",
            "холодильник", "холодильники", "наушники", "наушник", "гарнитура", "фен", "фены",
            "пылесос", "телевизор", "телефон", "телефоны", "смартфон", "ноутбук", "планшет",
            "часы", "колонка", "микрофон", "камера", "фотоаппарат", "объектив", "принтер",
            "монитор", "клавиатура", "мышь", "роутер", "кофемашина", "кофеварка", "чайник",
            "микроволновка", "печь", "плита", "духовка", "вытяжка", "посудомоечная", "мультиварка",
            "блендер", "мясорубка", "утюг", "отпариватель", "кондиционер", "обогреватель",
            "вентилятор", "очиститель", "увлажнитель", "весы", "бритва", "триммер", "эпилятор",
            "коляска", "кресло", "диван", "стол", "стул", "шкаф", "кровать", "комод", "лампа",
            "люстра", "велосипед", "самокат", "гитара", "пианино", "дрель", "перфоратор",
            "шуруповерт", "болгарка", "инструмент", "техника", "прибор", "устройство",
            // состояние и служебное
            "оригинал", "оригинальные", "оригинальный", "оригинальная", "копия", "реплика",
            "новые", "новый", "новая", "новое", "рабочая", "рабочий", "рабочее", "исправна",
            "исправен", "рабочем", "состоянии", "состояние", "отличное", "отличный", "отличная",
            "хорошее", "хороший", "хорошая", "идеальное", "идеальный", "идеальная", "как",
            "продам", "продаю", "продажа", "продается", "срочно", "доставка", "обмен", "торг",
            "пара", "комплект", "подарок", "бесплатно", "недорого", "дешево", "цена", "рублей",
            // английские
            "the", "and", "with", "for", "size", "men", "women", "mens", "womens", "original",
            "replica", "used", "new", "condition", "sale", "shoe", "shoes", "sneakers",
            "phone", "laptop", "headphones", "vacuum", "washing", "machine", "fridge",
            "camera", "printer", "watch", "tablet", "monitor", "keyboard",
            // типы и характеристики — не модель
            "вертик", "вертикальная", "фронтальная", "автомат", "автоматическая", "автоматический",
            "механика", "механическая", "акпп", "мкпп", "вариатор", "робот", "дизель", "бензин",
            "гибрид", "седан", "хэтчбек", "универсал", "внедорожник", "купе", "минивэн",
            "полный", "передний", "задний", "привод", "литра", "литр", "черный", "белый",
            "серебристый", "серый", "синий", "красный",
            // размеры, пол, упаковка
            "размер", "размера", "размеры", "бу", "мужские", "мужской", "мужская",
            "женские", "женский", "женская", "унисекс", "детские", "детский", "подростковые",
            "запечатан", "запечатаны", "запечатанные", "нераспакованные", "распакованные",
            "пленке", "упаковке", "коробке", "полный", "комплект", "гарантия",
            "морозильник", "морозильная", "морозильные", "беспроводные", "беспроводной",
            "проводные", "портативная", "портативный",
            "keep", "your", "eyes", "on", "premium", "super", "ultra", "maxi",
            "кредит", "кредитный", "лизинг", "рассрочка", "взнос", "первоначального",
            "tradein", "trade"));

    /**
     * Признаки «это не товар, а железо»: сравнение с рабочими вещами даст ложную
     * «выгоду», поэтому метку для таких объявлений не ставим вообще.
     */
    private static final List<String> NOT_COMPARABLE = List.of(
            "запчаст", "не работает", "нерабоч", "под ремонт", "на ремонт", "разборк",
            "broken", "for parts", "на донора", "требует ремонта");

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
        String normalizedTitle = ad.title() == null ? "" : ad.title().toLowerCase();
        for (String marker : NOT_COMPARABLE) {
            if (normalizedTitle.contains(marker)) {
                return Optional.empty();
            }
        }
        List<String> tokens = modelTokens(ad.title(), ad.categoryName());
        // Одно слово (обычно бренд) — слишком грубое сравнение: попадёт другая модель
        // того же бренда, и метка соврёт. Лучше промолчать.
        if (tokens.size() < Math.max(1, config.getComparableMinTokens())) {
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
        // Откатываемся не ниже минимума: сравнение «просто по бренду» слишком грубое.
        int minTokens = Math.max(1, config.getComparableMinTokens());
        for (int take = keyTokens.size(); take >= minTokens; take--) {
            List<String> used = keyTokens.subList(0, take);
            String query = String.join(" ", used);
            List<KufarAd> found = apiClient.search(
                    new SearchCriteria(categoryId, query, null, null, regionId, null, 50));
            Integer adYear = ad.intAttribute("regdate");
            List<KufarAd> similar = new ArrayList<>();
            for (KufarAd candidate : found) {
                if (candidate.id() == ad.id()) {
                    continue;
                }
                if (candidate.priceByn() == null || candidate.priceByn() <= 0) {
                    continue;
                }
                if (!hasAllTokens(candidate.title(), used)) {
                    continue;
                }
                // Для авто год решает всё: Passat B4 и Passat B8 — разные рынки.
                if (!sameEra(adYear, candidate.intAttribute("regdate"))) {
                    continue;
                }
                similar.add(candidate);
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

    /** Сравниваем только объявления примерно того же года (±3). */
    static boolean sameEra(Integer adYear, Integer candidateYear) {
        if (adYear == null || candidateYear == null) {
            return true;
        }
        return Math.abs(adYear - candidateYear) <= 3;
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

    static List<String> modelTokens(String title) {
        return modelTokens(title, null);
    }

    /**
     * Значимые слова названия: бренд и модель.
     *
     * @param categoryName название категории — его слова вычищаются
     *                     («Мужская обувь» не должна попадать в запрос)
     */
    static List<String> modelTokens(String title, String categoryName) {
        Set<String> categoryWords = new HashSet<>(normalize(categoryName));
        Set<String> result = new LinkedHashSet<>();
        for (String token : normalize(stripQuantities(title))) {
            boolean pureNumber = token.matches("\\d+");
            if (pureNumber) {
                // Поколение модели — это 1–2 знака и обычно не больше 20
                // (iPhone 12, Air Force 1, Note 12). Всё, что больше, — это размер
                // обуви, объём, год или цена: в запрос таким числам нельзя.
                int value = token.length() > 2 ? Integer.MAX_VALUE : Integer.parseInt(token);
                if (value < 1 || value > 20) {
                    continue;
                }
            } else if (token.length() < 3) {
                continue;
            }
            if (STOPWORDS.contains(token) || categoryWords.contains(token)) {
                continue;
            }
            result.add(token);
        }
        return new ArrayList<>(result);
    }

    /** «256gb», «8/256», «1.6», «4,5 кг», «4500 mah» — это характеристики, а не модель. */
    private static final Pattern MEMORY_PAIR = Pattern.compile("\\d+\\s*/\\s*\\d+");
    private static final Pattern DECIMAL = Pattern.compile("\\d+[.,]\\d+");
    // Без \\b: в Java граница слова не считает кириллицу словом, поэтому
    // «256 ГБ» не совпадало. Проверяем, что после единицы идёт пробел/конец/пунктуация.
    private static final Pattern CAPACITY = Pattern.compile(
            "\\d+\\s*(?:gb|tb|гб|тб|mah|мач|мм|см|кг|мл|вт|w|g|г)(?=\\s|$|[,;.)])");

    static String stripQuantities(String title) {
        if (title == null) {
            return "";
        }
        String prepared = MEMORY_PAIR.matcher(title).replaceAll(" ");
        prepared = DECIMAL.matcher(prepared).replaceAll(" ");
        prepared = CAPACITY.matcher(prepared).replaceAll(" ");
        return prepared;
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
