package com.nikanenka.kufar;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Справочник категорий и городов kufar.
 *
 * Все id проверены живыми запросами к API (не выдуманы): категория отдаёт
 * объявления, город — свой регион. Список сознательно короткий: это популярные
 * разделы, а не полное дерево на 200 листов.
 */
public final class KufarCatalog {

    public record Category(int id, String name) {
    }

    public record CategoryGroup(String title, String emoji, List<Category> items) {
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
                    new Category(8020, "Женские аксессуары"),
                    new Category(19020, "Мужская обувь"),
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

    public static final City WHOLE_COUNTRY = new City(null, null, "Вся Беларусь", "Беларусь");

    private static final List<City> CITIES = List.of(
            new City(null, 7, "Минск", "Минск"),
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

    /** Города на первой клавиатуре — только самые крупные. */
    private static final List<String> POPULAR = List.of(
            "Минск", "Гомель", "Гродно", "Брест", "Могилёв", "Витебск", "Бобруйск", "Барановичи");

    private static final Map<Integer, Category> CATEGORY_BY_ID = new LinkedHashMap<>();
    private static final Map<Integer, City> CITY_BY_AREA = new LinkedHashMap<>();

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
