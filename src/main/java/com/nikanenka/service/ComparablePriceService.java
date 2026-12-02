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
import java.util.LinkedHashMap;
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

    /** Модель телефона в структурированном виде — точнее любого разбора названия. */
    private static final String PHONE_MODEL_PARAM = "phones_model";

    /**
     * Параметры, которые определяют «тот же товар». Если у нашего объявления значение
     * есть, то у кандидата оно должно совпадать точно: iPhone 12 Pro 256 ГБ не должен
     * сравниваться ни с 128 ГБ, ни с обычным iPhone 12, ни с Pro Max.
     */
    private static final List<String> IDENTITY_PARAMS = List.of(
            "phones_model",
            "phablet_phones_memory",
            "computers_laptop_processor");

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
        // Точный путь: у объявления есть id модели/памяти/бренда — фильтруем на стороне
        // kufar. Это единственный способ сравнить «Айфон 12 про 256 гб» с «iPhone 12 Pro
        // 256GB»: в заголовках разные слова, а параметр модели у них один и тот же.
        Map<String, List<String>> serverFilters = new LinkedHashMap<>();
        for (String identityParam : IDENTITY_PARAMS) {
            addServerFilter(ad, identityParam, serverFilters);
        }
        addServerFilter(ad, brandKey(ad), serverFilters);
        boolean exactByIdentity = !serverFilters.isEmpty();

        String modelLabel = ad.attribute(PHONE_MODEL_PARAM).trim();
        boolean titleBased = !exactByIdentity && modelLabel.isBlank();
        List<String> tokens = titleBased
                ? modelTokens(ad.title(), ad.categoryName())
                : modelWords(modelLabel.isBlank() ? ad.title() : modelLabel);
        // Одно слово (обычно бренд) — слишком грубое сравнение: попадёт другая модель
        // того же бренда, и метка соврёт. Лучше промолчать.
        if (tokens.isEmpty() && !exactByIdentity) {
            return Optional.empty();
        }
        if (titleBased && tokens.size() < Math.max(1, config.getComparableMinTokens())) {
            return Optional.empty();
        }
        int maxTokens = Math.max(1, config.getComparableMaxTokens());
        if (!titleBased) {
            maxTokens = Math.max(maxTokens, 4); // «iPhone 12 Pro Max» — четыре слова
        }
        List<String> keyTokens = tokens.subList(0, Math.min(maxTokens, tokens.size()));
        String cacheKey = categoryId + "|" + regionId + "|" + String.join(" ", keyTokens);

        CacheEntry cached = cache.get(cacheKey);
        if (cached != null && isFresh(cached, config.getComparableCacheHours())) {
            return Optional.ofNullable(cached.price());
        }

        int minSamples = Math.max(3, config.getComparableMinSamples());
        Optional<ComparablePrice> result;
        if (exactByIdentity) {
            // База — то, что реально ушло фильтром в kufar: модель и объём памяти.
            result = searchAndMedian(ad, categoryId, regionId, null, serverFilters, null,
                    identityBasis(ad), minSamples);
        } else {
            result = Optional.empty();
            // Откатываемся не ниже минимума: сравнение «просто по бренду» слишком грубое.
            int minTokens = Math.max(1, config.getComparableMinTokens());
            for (int take = keyTokens.size(); take >= minTokens && result.isEmpty(); take--) {
                List<String> used = keyTokens.subList(0, take);
                String query = String.join(" ", used);
                result = searchAndMedian(ad, categoryId, regionId, query,
                        Map.of(), used, query, minSamples);
            }
        }
        cache.put(cacheKey, new CacheEntry(result.orElse(null), System.currentTimeMillis()));
        if (cache.size() > 1000) {
            cache.clear();
        }
        result.ifPresent(price -> log.debug("Медиана '{}' по {} похожим: {}",
                price.query(), price.sampleSize(), price.medianByn()));
        return result;
    }

    /** Подпись базы сравнения для точного пути: «iPhone 12 Pro · 128 ГБ». */
    static String identityBasis(KufarAd ad) {
        List<String> parts = new ArrayList<>();
        for (String key : IDENTITY_PARAMS) {
            String label = ad.attribute(key).trim();
            if (!label.isBlank()) {
                parts.add(label);
            }
        }
        String brandKey = brandKey(ad);
        if (brandKey != null) {
            String brand = ad.attribute(brandKey).trim();
            if (!brand.isBlank() && parts.stream().noneMatch(p -> p.equalsIgnoreCase(brand))) {
                parts.add(0, brand);
            }
        }
        return parts.isEmpty() ? "точная модель" : String.join(" · ", parts);
    }

    private Optional<ComparablePrice> searchAndMedian(KufarAd ad, Integer categoryId, Integer regionId,
                                                      String query,
                                                      Map<String, List<String>> serverFilters,
                                                      List<String> titleTokens,
                                                      String basis,
                                                      int minSamples) {
        SearchCriteria criteria = new SearchCriteria(categoryId, query, null, null, regionId, null, 50,
                serverFilters);
        List<KufarAd> found = apiClient.search(criteria);
        Integer adYear = ad.intAttribute("regdate");
        List<KufarAd> similar = new ArrayList<>();
        for (KufarAd candidate : found) {
            if (candidate.id() == ad.id()) {
                continue;
            }
            if (candidate.priceByn() == null || candidate.priceByn() <= 0) {
                continue;
            }
            if (!sameIdentity(ad, candidate)) {
                continue;
            }
            if (titleTokens != null && !hasAllTokens(candidate.title(), titleTokens)) {
                continue;
            }
            // Для авто год решает всё: Passat B4 и Passat B8 — разные рынки.
            if (!sameEra(adYear, candidate.intAttribute("regdate"))) {
                continue;
            }
            similar.add(candidate);
        }
        Long median = PriceStats.medianByn(similar, minSamples);
        if (median == null) {
            return Optional.empty();
        }
        return Optional.of(new ComparablePrice(median, similar.size(), basis));
    }

    /** Добавляет фильтр по id параметра, если kufar дал и код (pu), и значение (v). */
    private static void addServerFilter(KufarAd ad, String paramName, Map<String, List<String>> target) {
        if (paramName == null || paramName.isBlank()) {
            return;
        }
        String code = ad.attributeCode(paramName);
        String id = ad.attributeId(paramName);
        if (code.isBlank() || id.isBlank()) {
            return;
        }
        // «Другой бренд» ничего не конкретизирует — такой фильтр только навредит.
        if (paramName.endsWith("_brand")) {
            String label = ad.attribute(paramName).toLowerCase();
            if (label.contains("другой") || label.contains("прочее")) {
                return;
            }
        }
        String firstId = id.contains(";") ? id.split(";")[0].trim() : id;
        if (!firstId.isBlank()) {
            target.put(code, List.of(firstId));
        }
    }

    private boolean isFresh(CacheEntry entry, int hours) {
        long ttl = Math.max(1, hours) * 3_600_000L;
        return System.currentTimeMillis() - entry.createdAt() < ttl;
    }

    /**
     * Совпадение по структурированным параметрам (модель, память, процессор) и бренду.
     * Если у нашего объявления параметр заполнен, у кандидата он должен совпадать —
     * без этого «iPhone 12 Pro 256» сравнивался бы со всей линейкой.
     */
    static boolean sameIdentity(KufarAd ad, KufarAd candidate) {
        for (String key : IDENTITY_PARAMS) {
            String ours = ad.attribute(key);
            if (ours.isBlank()) {
                continue;
            }
            String theirs = candidate.attribute(key);
            if (theirs.isBlank() || !ours.equalsIgnoreCase(theirs)) {
                return false;
            }
        }
        String brandKey = brandKey(ad);
        if (brandKey != null) {
            String ours = ad.attribute(brandKey);
            String theirs = candidate.attribute(brandKey);
            if (!ours.isBlank() && !theirs.isBlank() && !ours.equalsIgnoreCase(theirs)) {
                return false;
            }
        }
        return true;
    }

    /** Имя параметра бренда зависит от категории: phones_brand, headphone_brand, … */
    private static String brandKey(KufarAd ad) {
        for (String key : ad.attributes().keySet()) {
            if (key.endsWith("_brand")) {
                return key;
            }
        }
        return null;
    }

    /** Слова структурированной модели: «iPhone 12 Pro» → [iphone, 12, pro]. */
    static List<String> modelWords(String model) {
        List<String> tokens = new ArrayList<>();
        for (String word : normalize(model)) {
            if (!word.isEmpty()) {
                tokens.add(word);
            }
        }
        return tokens;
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
