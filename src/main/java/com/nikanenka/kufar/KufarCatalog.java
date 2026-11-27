package com.nikanenka.kufar;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Справочник категорий, городов и фильтров kufar.
 *
 * Все id и коды параметров проверены живыми запросами к API, а не выдуманы:
 * код параметра — это поле "pu" из объявления (у региона "rgn", у города "ar",
 * у размера женской обуви "wss" и т.д.), значение — id варианта из списка.
 *
 * Мультивыбор передаётся повторяющимся параметром: wss=3&wss=4.
 */
public final class KufarCatalog {

    public record Category(int id, String name) {
    }

    public record CategoryGroup(String title, String emoji, List<Category> items) {
    }

    /** Вариант значения фильтра: id для API + человекочитаемая подпись. */
    public record FilterOption(String id, String label) {
    }

    /**
     * Описание одного фильтра категории.
     *
     * @param code      код параметра в API (pu)
     * @param paramName имя параметра в объявлении (p) — для проверки на нашей стороне
     * @param multi     можно ли выбрать несколько значений
     */
    public record FilterSpec(String code, String paramName, String title, boolean multi,
                             List<FilterOption> options) {
    }

    /**
     * @param areaId   id города для параметра ar (null — весь регион)
     * @param regionId id региона для параметра rgn (null — вся страна)
     */
    public record City(Integer areaId, Integer regionId, String name, String regionName) {
        public String label() {
            return regionName.equals(name) ? name : name + " · " + shortRegion(regionName);
        }

        private static String shortRegion(String region) {
            return region.replace("ская область", "ская обл.").replace(" область", " обл.");
        }
    }

    private static final List<CategoryGroup> GROUPS = List.of(
            new CategoryGroup("Недвижимость", "🏠", List.of(
                    new Category(1010, "Квартиры"),
                    new Category(1020, "Дома и коттеджи"),
                    new Category(1030, "Гаражи и стоянки"),
                    new Category(1040, "Комнаты"),
                    new Category(1050, "Коммерческая недвижимость"))),
            new CategoryGroup("Транспорт", "🚗", List.of(
                    new Category(2010, "Легковые авто"),
                    new Category(2030, "Мототехника"),
                    new Category(2020, "Прицепы"),
                    new Category(2040, "Запчасти"))),
            new CategoryGroup("Электроника", "📱", List.of(
                    new Category(17010, "Мобильные телефоны"),
                    new Category(17050, "Планшеты"),
                    new Category(17090, "Умные часы"),
                    new Category(16040, "Ноутбуки"),
                    new Category(16010, "Комплектующие ПК"),
                    new Category(5060, "ТВ и видеотехника"),
                    new Category(5020, "Аудиотехника"),
                    new Category(5100, "Наушники"),
                    new Category(5040, "Игры и приставки"),
                    new Category(5070, "Фототехника"))),
            new CategoryGroup("Бытовая техника", "🔌", List.of(
                    new Category(15010, "Техника для кухни"),
                    new Category(15020, "Крупная техника"),
                    new Category(15030, "Техника для уборки"),
                    new Category(15040, "Стирка и уход"))),
            new CategoryGroup("Дом и сад", "🛋", List.of(
                    new Category(21070, "Мягкая мебель"),
                    new Category(21120, "Столы"),
                    new Category(21130, "Стулья"),
                    new Category(21150, "Шкафы"),
                    new Category(3060, "Интерьер и зеркала"),
                    new Category(3170, "Освещение"),
                    new Category(10010, "Садовая мебель"),
                    new Category(14010, "Строительный инструмент"),
                    new Category(14020, "Сантехника"))),
            new CategoryGroup("Одежда и обувь", "👕", List.of(
                    new Category(8080, "Женская одежда"),
                    new Category(8100, "Женская обувь"),
                    new Category(19010, "Мужская одежда"),
                    new Category(19020, "Мужская обувь"),
                    new Category(8020, "Женские аксессуары"),
                    new Category(19030, "Мужские аксессуары"))),
            new CategoryGroup("Детям", "🧸", List.of(
                    new Category(12050, "Коляски"),
                    new Category(12060, "Автокресла"),
                    new Category(12040, "Ходунки и качели"),
                    new Category(12090, "Игрушки и книги"),
                    new Category(12140, "Одежда для девочек"),
                    new Category(12150, "Одежда для мальчиков"))),
            new CategoryGroup("Красота", "💄", List.of(
                    new Category(18030, "Парфюмерия"),
                    new Category(18090, "Косметика"))),
            new CategoryGroup("Спорт и хобби", "🚲", List.of(
                    new Category(4020, "Спорттовары"),
                    new Category(4050, "Велоспорт"),
                    new Category(4040, "Книги и журналы"),
                    new Category(4070, "Музыкальные инструменты"))),
            new CategoryGroup("Работа", "💼", List.of(
                    new Category(6010, "Вакансии"),
                    new Category(6020, "Ищу сотрудников"))),
            new CategoryGroup("Услуги", "🛠", List.of(
                    new Category(13020, "Бытовые услуги"),
                    new Category(13030, "Компьютерные услуги"),
                    new Category(13070, "Грузоперевозки"),
                    new Category(13210, "Ремонт техники"))),
            new CategoryGroup("Разное", "📦", List.of(
                    new Category(7020, "Продукты питания"),
                    new Category(9010, "Подарки"),
                    new Category(20020, "Оборудование для бизнеса"),
                    new Category(7010, "Все остальное")))
    );

    // ------------------------------------------------------------------ фильтры

    /** Размеры женской одежды (wcs). */
    private static final List<FilterOption> WOMEN_CLOTHES_SIZES = List.of(
            new FilterOption("1", "<40"), new FilterOption("2", "42 (XS)"),
            new FilterOption("3", "44 (S)"), new FilterOption("4", "46 (M)"),
            new FilterOption("5", "48 (L)"), new FilterOption("6", "50 (XL)"),
            new FilterOption("7", "52 (XXL)"), new FilterOption("8", "54 (XXXL)"),
            new FilterOption("9", "56 (BXL)"), new FilterOption("10", "58"),
            new FilterOption("11", "60"));

    /** Размеры мужской одежды (mcs). */
    private static final List<FilterOption> MEN_CLOTHES_SIZES = List.of(
            new FilterOption("1", "<42"), new FilterOption("2", "44 (XS)"),
            new FilterOption("3", "46 (S)"), new FilterOption("4", "48 (M)"),
            new FilterOption("5", "50 (L)"), new FilterOption("6", "52 (XL)"),
            new FilterOption("7", "52-54 (XXL)"), new FilterOption("8", "54-56 (XXXL)"),
            new FilterOption("9", "58"), new FilterOption("10", "60"),
            new FilterOption("23", "Универсальный"));

    /** Размеры женской обуви (wss), включая полуразмеры. */
    private static final List<FilterOption> WOMEN_SHOES_SIZES = List.of(
            new FilterOption("3", "35"), new FilterOption("13", "35,5"),
            new FilterOption("4", "36"), new FilterOption("14", "36,5"),
            new FilterOption("5", "37"), new FilterOption("15", "37,5"),
            new FilterOption("6", "38"), new FilterOption("16", "38,5"),
            new FilterOption("7", "39"), new FilterOption("17", "39,5"),
            new FilterOption("8", "40"), new FilterOption("18", "40,5"),
            new FilterOption("9", "41"), new FilterOption("10", "42"),
            new FilterOption("11", ">42"));

    /** Размеры мужской обуви (mss), включая полуразмеры. */
    private static final List<FilterOption> MEN_SHOES_SIZES = List.of(
            new FilterOption("1", "<38"), new FilterOption("2", "38"),
            new FilterOption("18", "38,5"), new FilterOption("3", "39"),
            new FilterOption("19", "39,5"), new FilterOption("4", "40"),
            new FilterOption("20", "40,5"), new FilterOption("5", "41"),
            new FilterOption("21", "41,5"), new FilterOption("6", "42"),
            new FilterOption("22", "42,5"), new FilterOption("7", "43"),
            new FilterOption("23", "43,5"), new FilterOption("8", "44"),
            new FilterOption("24", "44,5"), new FilterOption("9", "45"),
            new FilterOption("25", "45,5"), new FilterOption("10", "46"),
            new FilterOption("26", "46,5"), new FilterOption("11", "47"),
            new FilterOption("27", "47,5"), new FilterOption("12", "48"),
            new FilterOption("28", "48,5"), new FilterOption("13", "49"),
            new FilterOption("29", "49,5"), new FilterOption("14", "50"));

    /**
     * Состояние товара. Значения одинаковы для всех категорий (1 — б/у / с пробегом,
     * 2 — новое / новый), но подпись в объявлении зависит от категории:
     * у авто это "Новый", у одежды "Новое". Поэтому проверяем только на стороне kufar.
     */
    private static final List<FilterOption> CONDITION = List.of(
            new FilterOption("2", "Новое"), new FilterOption("1", "Б/у"));

    /** Тип продавца: cmp — это boolean-параметр, 0 = частное лицо, 1 = компания. */
    private static final List<FilterOption> SELLERS = List.of(
            new FilterOption("0", "Частные"), new FilterOption("1", "Компании"));

    /** Фильтры, которые есть у всех категорий. */
    private static final List<FilterSpec> UNIVERSAL = List.of(
            new FilterSpec("cmp", "company_ad", "Продавец", false, SELLERS),
            new FilterSpec("cnd", "condition", "Состояние", false, CONDITION));

    /**
     * Коды, которые проверяет только kufar: локальная сверка по подписи здесь ложно
     * отсекала бы валидные объявления (см. комментарий у CONDITION).
     */
    private static final java.util.Set<String> SERVER_ONLY_CODES = java.util.Set.of("cnd", "cmp");

    private static final List<FilterOption> WOMEN_CLOTHES_TYPES = List.of(
            new FilterOption("2", "Джинсы, брюки"), new FilterOption("3", "Верхняя одежда"),
            new FilterOption("4", "Худи, свитеры, толстовки"), new FilterOption("5", "Майки, топы"),
            new FilterOption("6", "Костюмы, пиджаки"), new FilterOption("7", "Платья, сарафаны"),
            new FilterOption("8", "Рубашки"), new FilterOption("9", "Спортивная одежда"),
            new FilterOption("12", "Комбинезоны"), new FilterOption("15", "Колготки, носки"),
            new FilterOption("18", "Блузки"));

    private static final List<FilterOption> MEN_CLOTHES_TYPES = List.of(
            new FilterOption("1", "Джинсы, брюки"), new FilterOption("2", "Верхняя одежда"),
            new FilterOption("3", "Майки, футболки"), new FilterOption("5", "Рубашки"),
            new FilterOption("6", "Свитеры, кардиганы"), new FilterOption("7", "Спортивная одежда"),
            new FilterOption("8", "Шорты"), new FilterOption("9", "Спецодежда"),
            new FilterOption("10", "Белье"), new FilterOption("11", "Прочая одежда"),
            new FilterOption("14", "Жилеты"), new FilterOption("17", "Худи, толстовки"));

    private static final List<FilterOption> WOMEN_SHOES_TYPES = List.of(
            new FilterOption("9", "Кроссовки и кеды"), new FilterOption("2", "Туфли"),
            new FilterOption("3", "Ботинки и полуботинки"), new FilterOption("4", "Полусапожки"),
            new FilterOption("5", "Сапоги"), new FilterOption("25", "Ботильоны"),
            new FilterOption("1", "Босоножки, сандалии"), new FilterOption("7", "Домашняя обувь"),
            new FilterOption("10", "Танцевальная обувь"), new FilterOption("30", "Пляжная обувь"));

    private static final List<FilterOption> MEN_SHOES_TYPES = List.of(
            new FilterOption("9", "Кроссовки и кеды"), new FilterOption("2", "Туфли и мокасины"),
            new FilterOption("3", "Ботинки и полуботинки"), new FilterOption("5", "Сапоги"),
            new FilterOption("7", "Тапочки, сланцы"), new FilterOption("11", "Спецобувь"));

    private static final List<FilterOption> GEARBOXES = List.of(
            new FilterOption("1", "Автоматическая"), new FilterOption("2", "Механика"));

    private static final List<FilterOption> ENGINES = List.of(
            new FilterOption("1", "Бензин"), new FilterOption("2", "Дизель"),
            new FilterOption("3", "Бензин (пропан-бутан)"));

    private static final List<FilterOption> BODY_TYPES = List.of(
            new FilterOption("1", "Седан"), new FilterOption("2", "Универсал"),
            new FilterOption("3", "Хэтчбек"), new FilterOption("4", "Минивэн"),
            new FilterOption("5", "Внедорожник"), new FilterOption("6", "Купе"),
            new FilterOption("8", "Микроавтобус"), new FilterOption("12", "Лифтбек"));

    private static final List<FilterOption> DRIVES = List.of(
            new FilterOption("1", "Передний"), new FilterOption("2", "Задний"),
            new FilterOption("3", "Полный"));

    private static final List<FilterOption> CARS_CONDITION = List.of(
            new FilterOption("1", "С пробегом"), new FilterOption("2", "Новый"));

    /** Фильтры, специфичные для категории (универсальные добавляются отдельно). */
    private static final Map<Integer, List<FilterSpec>> FILTERS_BY_CATEGORY = Map.of(
            8080, List.of(
                    new FilterSpec("wcs", "women_clothes_size", "Размер", true, WOMEN_CLOTHES_SIZES),
                    new FilterSpec("wct", "women_clothes_type", "Тип одежды", false, WOMEN_CLOTHES_TYPES)),
            19010, List.of(
                    new FilterSpec("mcs", "men_clothes_size", "Размер", true, MEN_CLOTHES_SIZES),
                    new FilterSpec("mct", "men_clothes_type", "Тип одежды", false, MEN_CLOTHES_TYPES)),
            8100, List.of(
                    new FilterSpec("wss", "women_shoes_size", "Размер обуви", true, WOMEN_SHOES_SIZES),
                    new FilterSpec("wste", "women_shoes_type", "Тип обуви", false, WOMEN_SHOES_TYPES)),
            19020, List.of(
                    new FilterSpec("mss", "men_shoes_size", "Размер обуви", true, MEN_SHOES_SIZES),
                    new FilterSpec("mst", "men_shoes_type", "Тип обуви", false, MEN_SHOES_TYPES)),
            2010, List.of(
                    new FilterSpec("crg", "cars_gearbox", "Коробка передач", false, GEARBOXES),
                    new FilterSpec("cre", "cars_engine", "Двигатель", false, ENGINES),
                    new FilterSpec("crt", "cars_type", "Тип кузова", false, BODY_TYPES),
                    new FilterSpec("crd", "cars_drive", "Привод", false, DRIVES))
    );

    /** Категории, для которых дополнительно спрашиваем год и пробег. */
    public static final int CARS_CATEGORY = 2010;

    public static final City WHOLE_COUNTRY = new City(null, null, "Вся Беларусь", "Беларусь");

    private static final List<City> CITIES = List.of(
            new City(null, 7, "Минск", "Минск"),
            new City(22, 7, "Центральный", "Минск"),
            new City(23, 7, "Советский", "Минск"),
            new City(24, 7, "Первомайский", "Минск"),
            new City(25, 7, "Партизанский", "Минск"),
            new City(26, 7, "Заводской", "Минск"),
            new City(27, 7, "Ленинский", "Минск"),
            new City(28, 7, "Октябрьский", "Минск"),
            new City(29, 7, "Московский", "Минск"),
            new City(30, 7, "Фрунзенский", "Минск"),
            new City(1, 1, "Брест", "Брестская область"),
            new City(37, 1, "Барановичи", "Брестская область"),
            new City(4, 1, "Пинск", "Брестская область"),
            new City(2, 1, "Кобрин", "Брестская область"),
            new City(38, 1, "Берёза", "Брестская область"),
            new City(5, 2, "Гомель", "Гомельская область"),
            new City(7, 2, "Мозырь", "Гомельская область"),
            new City(6, 2, "Жлобин", "Гомельская область"),
            new City(8, 2, "Речица", "Гомельская область"),
            new City(39, 2, "Светлогорск", "Гомельская область"),
            new City(63, 2, "Калинковичи", "Гомельская область"),
            new City(9, 3, "Гродно", "Гродненская область"),
            new City(10, 3, "Лида", "Гродненская область"),
            new City(11, 3, "Слоним", "Гродненская область"),
            new City(40, 3, "Волковыск", "Гродненская область"),
            new City(41, 3, "Сморгонь", "Гродненская область"),
            new City(73, 3, "Новогрудок", "Гродненская область"),
            new City(13, 4, "Могилёв", "Могилевская область"),
            new City(12, 4, "Бобруйск", "Могилевская область"),
            new City(14, 4, "Осиповичи", "Могилевская область"),
            new City(42, 4, "Горки", "Могилевская область"),
            new City(43, 4, "Кричев", "Могилевская область"),
            new City(15, 5, "Борисов", "Минская область"),
            new City(16, 5, "Молодечно", "Минская область"),
            new City(45, 5, "Солигорск", "Минская область"),
            new City(44, 5, "Жодино", "Минская область"),
            new City(17, 5, "Слуцк", "Минская область"),
            new City(94, 5, "Дзержинск", "Минская область"),
            new City(18, 6, "Витебск", "Витебская область"),
            new City(19, 6, "Орша", "Витебская область"),
            new City(20, 6, "Полоцк", "Витебская область"),
            new City(46, 6, "Новополоцк", "Витебская область"),
            new City(47, 6, "Поставы", "Витебская область")
    );

    private static final List<String> POPULAR = List.of(
            "Минск", "Гомель", "Гродно", "Брест", "Могилёв", "Витебск", "Бобруйск", "Барановичи");

    private static final Map<Integer, Category> CATEGORY_BY_ID = new LinkedHashMap<>();
    private static final Map<Integer, City> CITY_BY_AREA = new LinkedHashMap<>();
    private static final Map<String, FilterSpec> SPECS_BY_CODE = new LinkedHashMap<>();

    static {
        for (CategoryGroup group : GROUPS) {
            for (Category category : group.items()) {
                CATEGORY_BY_ID.put(category.id(), category);
            }
        }
        for (City city : CITIES) {
            if (city.areaId() != null) {
                CITY_BY_AREA.put(city.areaId(), city);
            }
        }
        for (List<FilterSpec> specs : FILTERS_BY_CATEGORY.values()) {
            for (FilterSpec spec : specs) {
                SPECS_BY_CODE.putIfAbsent(spec.code(), spec);
            }
        }
        for (FilterSpec spec : UNIVERSAL) {
            SPECS_BY_CODE.putIfAbsent(spec.code(), spec);
        }
    }

    private KufarCatalog() {
    }

    public static List<CategoryGroup> groups() {
        return GROUPS;
    }

    public static Optional<CategoryGroup> group(int index) {
        return index >= 0 && index < GROUPS.size() ? Optional.of(GROUPS.get(index)) : Optional.empty();
    }

    public static Optional<Category> category(Integer id) {
        return id == null ? Optional.empty() : Optional.ofNullable(CATEGORY_BY_ID.get(id));
    }

    public static String categoryName(Integer id) {
        return category(id).map(Category::name).orElse(id == null ? "Любая категория" : "Категория " + id);
    }

    /**
     * Фильтры, которые имеет смысл предложить: сначала специфичные для категории,
     * затем универсальные (продавец, состояние).
     */
    public static List<FilterSpec> filtersFor(Integer categoryId) {
        if (categoryId == null) {
            return UNIVERSAL;
        }
        List<FilterSpec> specific = FILTERS_BY_CATEGORY.getOrDefault(categoryId, List.of());
        if (specific.isEmpty()) {
            return UNIVERSAL;
        }
        List<FilterSpec> all = new ArrayList<>(specific);
        all.addAll(UNIVERSAL);
        return all;
    }

    /**
     * Какие фильтры реально можно отдать kufar.
     *
     * Повторяющиеся параметры kufar склеивает через **И**: `mss=38&mss=50` — это
     * «в объявлении есть и 38, и 50» (27 объявлений против 1805 и 122 по отдельности).
     * Запятая не работает вовсе (0 объявлений). Поэтому мультивыбор оставляем себе:
     * на сервер уходит только одиночный выбор, остальное проверяется локально.
     */
    public static Map<String, List<String>> serverParams(Map<String, List<String>> filters) {
        Map<String, List<String>> server = new LinkedHashMap<>();
        if (filters == null) {
            return server;
        }
        for (Map.Entry<String, List<String>> entry : filters.entrySet()) {
            List<String> values = entry.getValue();
            if (values == null || values.isEmpty()) {
                continue;
            }
            boolean multi = specByCode(entry.getKey()).map(FilterSpec::multi).orElse(false);
            if (multi && values.size() > 1) {
                continue;
            }
            server.put(entry.getKey(), values);
        }
        return server;
    }

    /** Проверять ли фильтр на нашей стороне (некоторые надёжнее оставить kufar). */
    public static boolean isServerOnly(String code) {
        return code != null && SERVER_ONLY_CODES.contains(code);
    }

    public static Optional<FilterSpec> specByCode(String code) {
        return code == null ? Optional.empty() : Optional.ofNullable(SPECS_BY_CODE.get(code));
    }

    /** Подпись варианта по коду фильтра и id: "44 (S)", "Автоматическая" и т.п. */
    public static String optionLabel(String code, String optionId) {
        return specByCode(code)
                .flatMap(spec -> spec.options().stream()
                        .filter(option -> option.id().equals(optionId))
                        .findFirst())
                .map(FilterOption::label)
                .orElse(optionId);
    }

    /**
     * Человекочитаемое описание выбранных фильтров (для карточки подписки и сводки).
     * Пример: {"wcs":["3","4"],"cnd":["2"]} → "Размер: 44 (S), 46 (M); Состояние: Новое"
     */
    public static String describeFilters(Map<String, List<String>> filters) {
        if (filters == null || filters.isEmpty()) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, List<String>> entry : filters.entrySet()) {
            if (entry.getValue() == null || entry.getValue().isEmpty()) {
                continue;
            }
            String title = specByCode(entry.getKey()).map(FilterSpec::title).orElse(entry.getKey());
            List<String> labels = new ArrayList<>();
            for (String id : entry.getValue()) {
                labels.add(optionLabel(entry.getKey(), id));
            }
            parts.add(title + ": " + String.join(", ", labels));
        }
        return String.join("; ", parts);
    }

    public static List<City> cities() {
        return CITIES;
    }

    public static List<City> popularCities() {
        return CITIES.stream().filter(c -> POPULAR.contains(c.name())).toList();
    }

    public static Optional<City> cityByArea(Integer areaId) {
        return areaId == null ? Optional.empty() : Optional.ofNullable(CITY_BY_AREA.get(areaId));
    }

    /** Поиск города по названию (в том числе «могилев» без ё). */
    public static Optional<City> cityByName(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        String needle = normalize(name);
        return CITIES.stream()
                .filter(c -> normalize(c.name()).equals(needle))
                .findFirst()
                .or(() -> CITIES.stream().filter(c -> normalize(c.name()).startsWith(needle)).findFirst());
    }

    public static City wholeCountry() {
        return WHOLE_COUNTRY;
    }

    private static String normalize(String value) {
        return value.toLowerCase().replace('ё', 'е').trim();
    }
}
