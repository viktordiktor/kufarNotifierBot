package com.nikanenka.telegram;

import com.nikanenka.antidetect.KufarHttpClient;
import com.nikanenka.config.AppProperties;
import com.nikanenka.domain.ChatState;
import com.nikanenka.domain.ChatStateRepository;
import com.nikanenka.domain.Subscription;
import com.nikanenka.kufar.FilterParams;
import com.nikanenka.kufar.KufarAd;
import com.nikanenka.kufar.KufarApiClient;
import com.nikanenka.kufar.KufarCatalog;
import com.nikanenka.kufar.SearchCriteria;
import com.nikanenka.service.AdFormatter;
import com.nikanenka.service.AdInspector;
import com.nikanenka.service.AdMatcher;
import com.nikanenka.service.SubscriptionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Вся логика общения с пользователем: команды и пошаговый мастер подписки.
 *
 * Мастер динамический: набор шагов зависит от категории. Для одежды и обуви
 * спрашиваем размер (мультивыбор), для авто — коробку/двигатель/кузов/привод,
 * год и пробег, для остальных категорий сразу переходим к цене.
 */
@Component
public class BotHandler {

    private static final Logger log = LoggerFactory.getLogger(BotHandler.class);

    private static final String STEP_IDLE = "IDLE";
    private static final String STEP_GROUP = "CATEGORY_GROUP";
    private static final String STEP_LEAF = "CATEGORY_LEAF";
    private static final String STEP_FILTER = "FILTER";
    private static final String STEP_YEAR_MILEAGE = "YEAR_MILEAGE";
    private static final String STEP_PRICE = "PRICE";
    private static final String STEP_CITY = "CITY";
    private static final String STEP_CITY_MANUAL = "CITY_MANUAL";
    private static final String STEP_WORDS = "WORDS";
    private static final String STEP_CONFIRM = "CONFIRM";
    private static final String STEP_EDIT_NAME = "EDIT_NAME";
    private static final String STEP_EDIT_WORDS = "EDIT_WORDS";
    private static final String STEP_EDIT_PRICE = "EDIT_PRICE";

    private final TelegramClient telegram;
    private final ChatStateRepository states;
    private final SubscriptionService subscriptions;
    private final KufarApiClient apiClient;
    private final AdFormatter formatter;
    private final AdMatcher matcher;
    private final AdInspector inspector;
    private final KufarHttpClient httpClient;
    private final AppProperties properties;
    private final ObjectMapper mapper;

    public BotHandler(TelegramClient telegram,
                      ChatStateRepository states,
                      SubscriptionService subscriptions,
                      KufarApiClient apiClient,
                      AdFormatter formatter,
                      AdMatcher matcher,
                      AdInspector inspector,
                      KufarHttpClient httpClient,
                      AppProperties properties,
                      ObjectMapper mapper) {
        this.telegram = telegram;
        this.states = states;
        this.subscriptions = subscriptions;
        this.apiClient = apiClient;
        this.formatter = formatter;
        this.matcher = matcher;
        this.inspector = inspector;
        this.httpClient = httpClient;
        this.properties = properties;
        this.mapper = mapper;
    }

    /** Черновик подписки, который ходит по шагам мастера. */
    public static class Draft {
        public Integer categoryId;
        public String categoryName;
        public Map<String, List<String>> filters = new LinkedHashMap<>();
        public int filterIndex;
        public Integer yearFrom;
        public Integer yearTo;
        public Long mileageMax;
        public Long priceMin;
        public Long priceMax;
        public Integer regionId;
        public Integer areaId;
        public String cityName;
        public String query;
        public String includeWords;
        public String excludeWords;
        public String matchMode = "ANY";
        public Boolean searchInDescription = Boolean.TRUE;
        /** Если задано — мастер не создаёт новую подписку, а обновляет эту. */
        public Long editId;
    }

    // ---------------------------------------------------------------- updates

    public void handle(JsonNode update) {
        if (update.hasNonNull("message")) {
            handleMessage(update.get("message"));
        } else if (update.hasNonNull("callback_query")) {
            handleCallback(update.get("callback_query"));
        }
    }

    private void handleMessage(JsonNode message) {
        long chatId = message.path("chat").path("id").asLong();
        String text = message.path("text").asText("").trim();
        if (text.startsWith("/")) {
            command(chatId, text);
            return;
        }
        ChatState state = state(chatId);
        switch (state.getStep()) {
            case STEP_FILTER -> telegram.sendMessage(chatId,
                    "Выберите вариант кнопками выше или нажмите «Пропустить».", null);
            case STEP_YEAR_MILEAGE -> applyYearMileage(chatId, text);
            case STEP_PRICE -> applyPrice(chatId, text);
            case STEP_CITY_MANUAL -> applyCityName(chatId, text);
            case STEP_WORDS -> applyWords(chatId, text);
            case STEP_EDIT_NAME -> applyNameEdit(chatId, text);
            case STEP_EDIT_WORDS -> applyWordsEdit(chatId, text);
            case STEP_EDIT_PRICE -> applyPriceEdit(chatId, text);
            case STEP_CONFIRM -> telegram.sendMessage(chatId,
                    "Нажмите «Сохранить» или «Отмена» на сообщении выше.", null);
            default -> telegram.sendMessage(chatId,
                    "Не понял. Команды: /new — новая подписка, /list — мои подписки.", null);
        }
    }

    private void handleCallback(JsonNode callback) {
        String data = callback.path("data").asText("");
        String callbackId = callback.path("id").asText();
        JsonNode message = callback.path("message");
        long chatId = message.path("chat").path("id").asLong();
        long messageId = message.path("message_id").asLong();
        telegram.answerCallback(callbackId, null);

        if (data.equals("new")) {
            startWizard(chatId);
        } else if (data.equals("list")) {
            listSubscriptions(chatId);
        } else if (data.startsWith("e:")) {
            editCallback(chatId, data, messageId);
        } else if (data.equals("back:groups")) {
            showGroups(chatId);
        } else if (data.startsWith("g:")) {
            showGroup(chatId, parseInt(data.substring(2), 0));
        } else if (data.startsWith("c:")) {
            pickCategory(chatId, parseInt(data.substring(2), -1));
        } else if (data.equals("fnext")) {
            nextFilter(chatId, messageId, false);
        } else if (data.equals("fany")) {
            clearCurrentFilter(chatId);
            nextFilter(chatId, messageId, false);
        } else if (data.equals("fall")) {
            nextFilter(chatId, messageId, true);
        } else if (data.startsWith("f:")) {
            toggleFilter(chatId, data.substring(2), messageId);
        } else if (data.equals("skip:year")) {
            applyYearMileage(chatId, "-");
        } else if (data.equals("skip:price")) {
            Draft draft = draft(chatId);
            draft.priceMin = null;
            draft.priceMax = null;
            saveState(chatId, STEP_CITY, draft);
            askCity(chatId);
        } else if (data.startsWith("loc:")) {
            pickLocation(chatId, data.substring(4));
        } else if (data.startsWith("words:desc:")) {
            Draft draft = draft(chatId);
            draft.searchInDescription = !data.endsWith(":0");
            saveState(chatId, STEP_WORDS, draft);
            askWords(chatId, messageId);
        } else if (data.equals("words:mode")) {
            Draft draft = draft(chatId);
            draft.matchMode = "ALL".equals(draft.matchMode) ? "ANY" : "ALL";
            saveState(chatId, STEP_WORDS, draft);
            askWords(chatId, messageId);
        } else if (data.equals("skip:words")) {
            applyWords(chatId, "-");
        } else if (data.equals("save")) {
            saveWizard(chatId);
        } else if (data.equals("cancel")) {
            reset(chatId);
            telegram.sendMessage(chatId, "Отменено. /new — начать заново.", null);
        } else if (data.startsWith("pause:")) {
            long id = parseLong(data.substring(6), -1);
            Optional<Subscription> found = subscriptions.find(id, chatId);
            if (found.isPresent()) {
                Subscription s = found.get();
                if (s.isEnabled()) {
                    s.setEnabled(false);
                    subscriptions.save(s);
                }
                telegram.sendMessage(chatId, "⏸ Подписка #" + id + " на паузе. Включить — /list.", null);
            }
        } else if (data.startsWith("tg:")) {
            toggleSubscription(chatId, parseLong(data.substring(3), -1));
        } else if (data.startsWith("del:")) {
            deleteSubscription(chatId, parseLong(data.substring(4), -1));
        } else if (data.startsWith("test:")) {
            testSubscription(chatId, parseLong(data.substring(5), -1));
        }
    }

    private static final List<String> KNOWN_COMMANDS = List.of(
            "/start", "/new", "/list", "/stats", "/why", "/id", "/cancel", "/help");

    private void command(long chatId, String raw) {
        String[] parts = raw.split("\\s+", 2);
        String command = parts[0].toLowerCase();
        String argument = parts.length > 1 ? parts[1].trim() : "";
        int at = command.indexOf('@');
        if (at > 0) {
            command = command.substring(0, at);
        }
        if (!KNOWN_COMMANDS.contains(command)) {
            // Меню команд подсказывает варианты, но пользователь всё равно может отправить
            // недописанную команду — достраиваем однозначный префикс.
            String typed = command;
            List<String> matches = KNOWN_COMMANDS.stream().filter(c -> c.startsWith(typed)).toList();
            if (matches.size() == 1) {
                command = matches.get(0);
            } else if (matches.size() > 1) {
                telegram.sendMessage(chatId, "Уточните команду: " + String.join(", ", matches), null);
                return;
            } else {
                telegram.sendMessage(chatId, "Неизвестная команда. /help — список команд.", null);
                return;
            }
        }
        switch (command) {
            case "/start", "/help" -> sendWelcome(chatId);
            case "/new" -> startWizard(chatId);
            case "/list" -> listSubscriptions(chatId);
            case "/cancel" -> {
                reset(chatId);
                telegram.sendMessage(chatId, "Отменено.", null);
            }
            case "/id" -> telegram.sendMessage(chatId, "Ваш chat id: <code>" + chatId + "</code>", null);
            case "/stats" -> sendStats(chatId);
            case "/why" -> explainAd(chatId, argument);
            default -> sendWelcome(chatId);
        }
    }

    private void sendWelcome(long chatId) {
        String text = """
                👋 <b>Kufar Notifier</b>
                
                Слежу за новыми объявлениями на kufar.by и присылаю их сюда — с фото, ценой и ссылкой.
                
                <b>Фильтры</b>
                • категория, цена, город
                • одежда и обувь — <b>размер</b> (можно несколько)
                • авто — коробка, двигатель, кузов, привод, год, пробег
                • ключевые слова и слова-исключения
                
                <b>Команды</b>
                /new — новая подписка
                /list — мои подписки: пауза, тест, удаление
                /stats — состояние и статистика запросов
                /why — почему конкретное объявление не пришло
                /id — ваш chat id
                """;
        InlineKeyboard keyboard = InlineKeyboard.create()
                .row(InlineKeyboard.Button.callback("➕ Новая подписка", "new"))
                .row(InlineKeyboard.Button.callback("📋 Мои подписки", "list"));
        telegram.sendMessage(chatId, text, keyboard);
    }

    // ---------------------------------------------------------------- категория

    private void startWizard(long chatId) {
        saveState(chatId, STEP_GROUP, new Draft());
        showGroups(chatId);
    }

    private void showGroups(long chatId) {
        saveState(chatId, STEP_GROUP, draft(chatId));
        List<KufarCatalog.CategoryGroup> groups = KufarCatalog.groups();
        InlineKeyboard keyboard = InlineKeyboard.create();
        for (int i = 0; i < groups.size(); i += 2) {
            List<InlineKeyboard.Button> row = new ArrayList<>();
            row.add(InlineKeyboard.Button.callback(
                    groups.get(i).emoji() + " " + groups.get(i).title(), "g:" + i));
            if (i + 1 < groups.size()) {
                row.add(InlineKeyboard.Button.callback(
                        groups.get(i + 1).emoji() + " " + groups.get(i + 1).title(), "g:" + (i + 1)));
            }
            keyboard.row(row);
        }
        keyboard.row(InlineKeyboard.Button.callback("✖️ Отмена", "cancel"));
        telegram.sendMessage(chatId, "1. Выберите <b>категорию</b>:", keyboard);
    }

    private void showGroup(long chatId, int groupIndex) {
        Optional<KufarCatalog.CategoryGroup> group = KufarCatalog.group(groupIndex);
        if (group.isEmpty()) {
            showGroups(chatId);
            return;
        }
        saveState(chatId, STEP_LEAF, draft(chatId));
        InlineKeyboard keyboard = InlineKeyboard.create();
        List<KufarCatalog.Category> items = group.get().items();
        for (int i = 0; i < items.size(); i += 2) {
            List<InlineKeyboard.Button> row = new ArrayList<>();
            row.add(InlineKeyboard.Button.callback(items.get(i).name(), "c:" + items.get(i).id()));
            if (i + 1 < items.size()) {
                row.add(InlineKeyboard.Button.callback(items.get(i + 1).name(), "c:" + items.get(i + 1).id()));
            }
            keyboard.row(row);
        }
        keyboard.row(InlineKeyboard.Button.callback("← Назад", "back:groups"));
        telegram.sendMessage(chatId, group.get().emoji() + " <b>" + group.get().title()
                + "</b>\nВыберите подкатегорию:", keyboard);
    }

    private void pickCategory(long chatId, int categoryId) {
        if (categoryId <= 0) {
            showGroups(chatId);
            return;
        }
        Draft draft = draft(chatId);
        draft.categoryId = categoryId;
        draft.categoryName = KufarCatalog.categoryName(categoryId);
        draft.filters = new LinkedHashMap<>();
        draft.filterIndex = 0;
        saveState(chatId, STEP_FILTER, draft);
        showFilter(chatId, 0);
    }

    // ---------------------------------------------------------------- фильтры

    private List<KufarCatalog.FilterSpec> specs(Draft draft) {
        return KufarCatalog.filtersFor(draft.categoryId);
    }

    private void showFilter(long chatId, long messageId) {
        Draft draft = draft(chatId);
        List<KufarCatalog.FilterSpec> specs = specs(draft);
        if (draft.filterIndex >= specs.size()) {
            afterFilters(chatId);
            return;
        }
        KufarCatalog.FilterSpec spec = specs.get(draft.filterIndex);
        List<String> selected = draft.filters.getOrDefault(spec.code(), List.of());

        String text = "<b>" + spec.title() + "</b> (" + (draft.filterIndex + 1) + "/" + specs.size() + ")\n"
                + (spec.multi()
                ? "Можно выбрать несколько — нажимайте варианты, затем «Готово»."
                : "Выберите один вариант.")
                + (selected.isEmpty() ? "" : "\n\nВыбрано: <b>" + AdFormatter.escape(selectedText(spec, selected)) + "</b>");

        InlineKeyboard keyboard = InlineKeyboard.create();
        int perRow = spec.options().size() > 12 ? 5 : 4;
        List<InlineKeyboard.Button> row = new ArrayList<>();
        for (KufarCatalog.FilterOption option : spec.options()) {
            boolean on = selected.contains(option.id());
            row.add(InlineKeyboard.Button.callback((on ? "✅ " : "") + option.label(), "f:" + option.id()));
            if (row.size() == perRow) {
                keyboard.row(row);
                row = new ArrayList<>();
            }
        }
        if (!row.isEmpty()) {
            keyboard.row(row);
        }
        if (spec.multi() && !selected.isEmpty()) {
            keyboard.row(InlineKeyboard.Button.callback("✔️ Готово", "fnext"));
        }
        if (!selected.isEmpty()) {
            keyboard.row(InlineKeyboard.Button.callback("Сбросить выбор", "fany"));
        }
        keyboard.row(InlineKeyboard.Button.callback("Пропустить остальные фильтры", "fall"))
                .row(InlineKeyboard.Button.callback("✖️ Отмена", "cancel"));

        if (messageId > 0 && telegram.editMessageText(chatId, messageId, text, keyboard)) {
            return;
        }
        telegram.sendMessage(chatId, text, keyboard);
    }

    private String selectedText(KufarCatalog.FilterSpec spec, List<String> selected) {
        List<String> labels = new ArrayList<>();
        for (String id : selected) {
            labels.add(KufarCatalog.optionLabel(spec.code(), id));
        }
        return String.join(", ", labels);
    }

    private void toggleFilter(long chatId, String optionId, long messageId) {
        Draft draft = draft(chatId);
        List<KufarCatalog.FilterSpec> specs = specs(draft);
        if (draft.filterIndex >= specs.size()) {
            return;
        }
        KufarCatalog.FilterSpec spec = specs.get(draft.filterIndex);
        Set<String> selected = new LinkedHashSet<>(draft.filters.getOrDefault(spec.code(), List.of()));

        if (spec.multi()) {
            if (!selected.remove(optionId)) {
                selected.add(optionId);
            }
        } else {
            selected.clear();
            selected.add(optionId);
        }
        if (selected.isEmpty()) {
            draft.filters.remove(spec.code());
        } else {
            draft.filters.put(spec.code(), new ArrayList<>(selected));
        }
        saveState(chatId, STEP_FILTER, draft);

        if (!spec.multi()) {
            draft.filterIndex++;
            saveState(chatId, STEP_FILTER, draft);
            if (messageId > 0) {
                telegram.editMessageText(chatId, messageId,
                        "✅ <b>" + spec.title() + ":</b> " + AdFormatter.escape(KufarCatalog.optionLabel(spec.code(), optionId)),
                        null);
            }
            showFilter(chatId, 0);
            return;
        }
        showFilter(chatId, messageId);
    }

    private void clearCurrentFilter(long chatId) {
        Draft draft = draft(chatId);
        List<KufarCatalog.FilterSpec> specs = specs(draft);
        if (draft.filterIndex < specs.size()) {
            draft.filters.remove(specs.get(draft.filterIndex).code());
            saveState(chatId, STEP_FILTER, draft);
        }
    }

    private void nextFilter(long chatId, long messageId, boolean skipAll) {
        Draft draft = draft(chatId);
        List<KufarCatalog.FilterSpec> specs = specs(draft);
        if (skipAll) {
            draft.filterIndex = specs.size();
        } else {
            draft.filterIndex++;
        }
        saveState(chatId, STEP_FILTER, draft);

        if (messageId > 0) {
            String summary = draft.filters.isEmpty()
                    ? "Фильтры пропущены"
                    : "✅ Фильтры: " + AdFormatter.escape(KufarCatalog.describeFilters(draft.filters));
            telegram.editMessageText(chatId, messageId, summary, null);
        }
        if (draft.filterIndex >= specs.size()) {
            afterFilters(chatId);
        } else {
            showFilter(chatId, 0);
        }
    }

    private void afterFilters(long chatId) {
        Draft draft = draft(chatId);
        if (draft.editId != null) {
            // при правке остальные поля уже заполнены — сразу показываем сводку
            saveState(chatId, STEP_CONFIRM, draft);
            showSummary(chatId, draft);
            return;
        }
        if (draft.categoryId != null && draft.categoryId == KufarCatalog.CARS_CATEGORY) {
            saveState(chatId, STEP_YEAR_MILEAGE, draft);
            InlineKeyboard keyboard = InlineKeyboard.create()
                    .row(InlineKeyboard.Button.callback("Пропустить", "skip:year"))
                    .row(InlineKeyboard.Button.callback("✖️ Отмена", "cancel"));
            telegram.sendMessage(chatId,
                    "<b>Год и пробег</b>\n\n"
                            + "Введите в одном сообщении, например:\n"
                            + "<code>2015-2020 150000</code> — год от-до и пробег до 150 000 км\n"
                            + "<code>2017</code> — только год\n"
                            + "<code>120000</code> — только пробег до\n"
                            + "<code>-</code> — пропустить", keyboard);
            return;
        }
        saveState(chatId, STEP_PRICE, draft);
        askPrice(chatId);
    }

    private void applyYearMileage(long chatId, String text) {
        Draft draft = draft(chatId);
        String raw = text.trim();
        if (raw.equals("-") || raw.isEmpty()) {
            draft.yearFrom = null;
            draft.yearTo = null;
            draft.mileageMax = null;
        } else {
            Integer yearFrom = null;
            Integer yearTo = null;
            Long mileage = null;
            for (String token : raw.split("[,\\s]+")) {
                if (token.isBlank()) {
                    continue;
                }
                if (token.matches("\\d{4}\\s*-\\s*\\d{4}")) {
                    String[] parts = token.split("-");
                    yearFrom = parseInt(parts[0].trim(), -1);
                    yearTo = parseInt(parts[1].trim(), -1);
                } else if (token.matches("\\d{4}") && parseInt(token, 0) >= 1950 && parseInt(token, 0) <= 2030) {
                    yearFrom = parseInt(token, -1);
                    yearTo = yearFrom;
                } else if (token.matches("\\d{1,7}")) {
                    long value = parseLong(token, -1);
                    if (value >= 1000) {
                        mileage = value;
                    }
                }
            }
            if (yearFrom == null && yearTo == null && mileage == null) {
                telegram.sendMessage(chatId, "Не разобрал. Примеры: <code>2015-2020</code>, "
                        + "<code>2017</code>, <code>150000</code>, <code>2015-2020 150000</code>, <code>-</code>", null);
                return;
            }
            if (yearFrom != null && yearFrom > 0) {
                draft.yearFrom = yearFrom;
            }
            if (yearTo != null && yearTo > 0) {
                draft.yearTo = yearTo;
            }
            draft.mileageMax = mileage;
        }
        saveState(chatId, STEP_PRICE, draft);
        askPrice(chatId);
    }

    // ---------------------------------------------------------------- цена

    private void askPrice(long chatId) {
        InlineKeyboard keyboard = InlineKeyboard.create()
                .row(InlineKeyboard.Button.callback("Пропустить", "skip:price"))
                .row(InlineKeyboard.Button.callback("✖️ Отмена", "cancel"));
        telegram.sendMessage(chatId, "<b>Цена</b> в BYN:\n"
                + "• <code>100-500</code> — диапазон\n"
                + "• <code>от 300</code> / <code>до 1000</code>\n"
                + "• <code>500</code> — до 500\n"
                + "• <code>-</code> — без ограничения", keyboard);
    }

    private void applyPrice(long chatId, String text) {
        String raw = text.toLowerCase().replace(" ", "").replace("руб", "").replace("byn", "");
        Draft draft = draft(chatId);
        Long min = null;
        Long max = null;
        boolean valid = true;

        if (raw.equals("-") || raw.isEmpty() || raw.equals("пропустить")) {
            // без ограничения
        } else if (raw.startsWith("от")) {
            min = parseLong(raw.substring(2), -1);
            valid = min >= 0;
        } else if (raw.startsWith("до")) {
            max = parseLong(raw.substring(2), -1);
            valid = max >= 0;
        } else if (raw.contains("-")) {
            String[] parts = raw.split("-", 2);
            min = parseLong(parts[0], -1);
            max = parseLong(parts[1], -1);
            valid = min >= 0 || max >= 0;
        } else {
            max = parseLong(raw, -1);
            valid = max >= 0;
        }

        if (!valid) {
            telegram.sendMessage(chatId, "Не разобрал цену. Примеры: <code>100-500</code>, "
                    + "<code>от 300</code>, <code>до 1000</code>, <code>-</code>", null);
            return;
        }
        if (min != null && min < 0) {
            min = null;
        }
        if (max != null && max < 0) {
            max = null;
        }
        draft.priceMin = min;
        draft.priceMax = max;
        saveState(chatId, STEP_CITY, draft);
        askCity(chatId);
    }

    // ---------------------------------------------------------------- город

    private void askCity(long chatId) {
        InlineKeyboard keyboard = InlineKeyboard.create()
                .row(InlineKeyboard.Button.callback("🇧🇾 Вся Беларусь", "loc:all"));
        List<InlineKeyboard.Button> row = new ArrayList<>();
        for (KufarCatalog.City city : KufarCatalog.popularCities()) {
            if (city.areaId() == null) {
                row.add(InlineKeyboard.Button.callback(city.name(), "loc:r:" + city.regionId()));
            } else {
                row.add(InlineKeyboard.Button.callback(city.name(), "loc:a:" + city.areaId()));
            }
            if (row.size() == 2) {
                keyboard.row(row);
                row = new ArrayList<>();
            }
        }
        if (!row.isEmpty()) {
            keyboard.row(row);
        }
        keyboard.row(InlineKeyboard.Button.callback("✏️ Другой город", "loc:manual"))
                .row(InlineKeyboard.Button.callback("✖️ Отмена", "cancel"));
        telegram.sendMessage(chatId, "<b>Город</b>:", keyboard);
    }

    private void pickLocation(long chatId, String payload) {
        Draft draft = draft(chatId);
        if (payload.equals("all")) {
            draft.regionId = null;
            draft.areaId = null;
            draft.cityName = "Вся Беларусь";
        } else if (payload.equals("manual")) {
            saveState(chatId, STEP_CITY_MANUAL, draft);
            telegram.sendMessage(chatId, "Напишите название города, например: <code>Барановичи</code>", null);
            return;
        } else if (payload.startsWith("r:")) {
            int regionId = parseInt(payload.substring(2), -1);
            draft.regionId = regionId > 0 ? regionId : null;
            draft.areaId = null;
            draft.cityName = regionId == 7 ? "Минск" : "регион";
        } else if (payload.startsWith("a:")) {
            int areaId = parseInt(payload.substring(2), -1);
            Optional<KufarCatalog.City> city = KufarCatalog.cityByArea(areaId);
            if (city.isEmpty()) {
                telegram.sendMessage(chatId, "Неизвестный город, попробуйте ещё раз.", null);
                return;
            }
            draft.areaId = areaId;
            draft.regionId = city.get().regionId();
            draft.cityName = city.get().name();
        }
        if (draft.editId != null) {
            saveState(chatId, STEP_CONFIRM, draft);
            showSummary(chatId, draft);
            return;
        }
        saveState(chatId, STEP_WORDS, draft);
        askWords(chatId);
    }

    private void applyCityName(long chatId, String text) {
        Optional<KufarCatalog.City> city = KufarCatalog.cityByName(text);
        if (city.isEmpty()) {
            telegram.sendMessage(chatId, "Город не найден в справочнике. Попробуйте ещё раз "
                    + "или выберите из списка /new", null);
            return;
        }
        Draft draft = draft(chatId);
        draft.areaId = city.get().areaId();
        draft.regionId = city.get().regionId();
        draft.cityName = city.get().name();
        saveState(chatId, STEP_WORDS, draft);
        askWords(chatId);
    }

    // ---------------------------------------------------------------- слова

    private void askWords(long chatId) {
        askWords(chatId, 0);
    }

    private void askWords(long chatId, long messageId) {
        Draft draft = draft(chatId);
        boolean all = "ALL".equals(draft.matchMode);
        boolean inDescription = draft.searchInDescription == null || draft.searchInDescription;
        String text = "<b>Ключевые слова</b> (необязательно).\n\n"
                + (all
                ? "Режим: <b>нужны ВСЕ слова</b> — пришлю объявление, где есть каждое.\n"
                : "Режим: <b>хотя бы одно слово</b> — пришлю всё, где есть любое из них.\n")
                + (inDescription
                ? "Ищу в названии <b>и описании</b>.\n"
                : "Ищу <b>только в названии</b>.\n")
                + "\nРазделяйте слова <b>запятой</b>. Пробел внутри оставляет фразу целой: "
                + "<code>new balance</code> — одно ключевое слово.\n"
                + "Исключения — после <code>|</code>:\n"
                + "<code>adidas, puma, new balance | копия, реплика</code>\n\n"
                + "Отправьте <code>-</code>, чтобы искать без слов.";

        InlineKeyboard keyboard = InlineKeyboard.create()
                .row(InlineKeyboard.Button.callback(
                        all ? "🔀 Хватит любого слова" : "🔗 Нужны все слова", "words:mode"))
                .row(InlineKeyboard.Button.callback(
                                (inDescription ? "" : "✅ ") + "📝 Только название", "words:desc:0"),
                        InlineKeyboard.Button.callback(
                                (inDescription ? "✅ " : "") + "📄 Название + описание", "words:desc:1"))
                .row(InlineKeyboard.Button.callback("Без ключевых слов", "skip:words"))
                .row(InlineKeyboard.Button.callback("✖️ Отмена", "cancel"));

        if (messageId > 0 && telegram.editMessageText(chatId, messageId, text, keyboard)) {
            return;
        }
        telegram.sendMessage(chatId, text, keyboard);
    }

    private void applyWords(long chatId, String text) {
        Draft draft = draft(chatId);
        String trimmed = text.trim();
        if (trimmed.equals("-") || trimmed.isEmpty() || trimmed.equals("пропустить")) {
            draft.query = null;
            draft.includeWords = null;
            draft.excludeWords = null;
        } else {
            String[] halves = trimmed.split("\\|", 2);
            String include = halves[0].trim();
            String exclude = halves.length > 1 ? halves[1].trim() : "";
            List<String> tokens = AdMatcher.tokenize(include);
            boolean all = "ALL".equals(draft.matchMode);
            draft.includeWords = tokens.isEmpty() ? null : String.join(", ", tokens);
            draft.query = AdMatcher.queryFor(tokens, all);
            draft.excludeWords = exclude.isEmpty() ? null : String.join(", ", AdMatcher.tokenize(exclude));
        }
        saveState(chatId, STEP_CONFIRM, draft);
        showSummary(chatId, draft);
    }

    // ---------------------------------------------------------------- сводка

    private void showSummary(long chatId, Draft draft) {
        String text = "Проверьте подписку:\n\n" + describe(
                draft.categoryName,
                draft.filters,
                draft.yearFrom,
                draft.yearTo,
                draft.mileageMax,
                draft.priceMin,
                draft.priceMax,
                draft.cityName,
                draft.includeWords,
                draft.excludeWords,
                draft.matchMode,
                draft.searchInDescription == null || draft.searchInDescription)
                + "\n⏱ Проверка каждые " + (properties.getPoll().getDefaultIntervalSeconds() / 60) + " мин.";

        InlineKeyboard keyboard = InlineKeyboard.create()
                .row(InlineKeyboard.Button.callback("✅ Сохранить", "save"),
                        InlineKeyboard.Button.callback("✖️ Отмена", "cancel"));
        telegram.sendMessage(chatId, text, keyboard);
    }

    private String describe(String categoryName,
                            Map<String, List<String>> filters,
                            Integer yearFrom,
                            Integer yearTo,
                            Long mileageMax,
                            Long priceMin,
                            Long priceMax,
                            String cityName,
                            String includeWords,
                            String excludeWords,
                            String matchMode,
                            boolean searchInDescription) {
        StringBuilder sb = new StringBuilder();
        sb.append("🗂 Категория: <b>").append(AdFormatter.escape(
                categoryName == null ? "Любая" : categoryName)).append("</b>\n");
        String filtersText = KufarCatalog.describeFilters(filters);
        if (!filtersText.isBlank()) {
            sb.append("🎛 ").append(AdFormatter.escape(filtersText)).append('\n');
        }
        String yearText = yearText(yearFrom, yearTo);
        if (!yearText.isBlank()) {
            sb.append("📅 Год: <b>").append(yearText).append("</b>\n");
        }
        if (mileageMax != null) {
            sb.append("🛣 Пробег до: <b>").append(mileageMax).append(" км</b>\n");
        }
        sb.append("💰 Цена: <b>").append(priceText(priceMin, priceMax)).append("</b>\n");
        sb.append("📍 Город: <b>").append(AdFormatter.escape(
                cityName == null ? "Вся Беларусь" : cityName)).append("</b>\n");
        if (includeWords != null) {
            String mode = "ALL".equals(matchMode) ? "все" : "любое";
            String where = searchInDescription ? "название+описание" : "только название";
            sb.append("🔎 Слова (").append(mode).append(", ").append(where).append("): <b>")
                    .append(AdFormatter.escape(includeWords)).append("</b>\n");
        }
        if (excludeWords != null) {
            sb.append("🚫 Исключить: <b>").append(AdFormatter.escape(excludeWords)).append("</b>\n");
        }
        return sb.toString();
    }

    private String yearText(Integer from, Integer to) {
        if (from == null && to == null) {
            return "";
        }
        if (from != null && to != null && from.equals(to)) {
            return String.valueOf(from);
        }
        return (from == null ? "…" : from) + " – " + (to == null ? "…" : to);
    }

    private String priceText(Long min, Long max) {
        if (min == null && max == null) {
            return "без ограничения";
        }
        if (min != null && max != null) {
            return min + " – " + max + " BYN";
        }
        return min != null ? "от " + min + " BYN" : "до " + max + " BYN";
    }

    private void saveWizard(long chatId) {
        Draft draft = draft(chatId);
        if (draft.categoryId == null) {
            telegram.sendMessage(chatId, "Категория не выбрана. Начните заново: /new", null);
            reset(chatId);
            return;
        }
        if (draft.editId != null) {
            saveEdited(chatId, draft);
            return;
        }
        String name = buildName(draft);
        Subscription subscription = subscriptions.create(chatId, name, draft.categoryId,
                draft.priceMin, draft.priceMax, draft.regionId, draft.areaId, draft.cityName,
                draft.query, draft.includeWords, draft.excludeWords, draft.matchMode,
                draft.searchInDescription == null || draft.searchInDescription,
                draft.filters, draft.yearFrom, draft.yearTo, draft.mileageMax);
        reset(chatId);
        telegram.sendMessage(chatId, "✅ Подписка <b>#" + subscription.getId() + " " + AdFormatter.escape(name)
                + "</b> создана.\nСейчас запомню текущую выдачу, а дальше буду присылать только новые объявления.\n\n"
                + "/list — управление подписками.", null);
    }

    private String buildName(Draft draft) {
        StringBuilder name = new StringBuilder(draft.categoryName == null ? "Подписка" : draft.categoryName);
        String filtersText = KufarCatalog.describeFilters(draft.filters);
        if (filtersText.isBlank() && draft.yearFrom != null) {
            filtersText = "с " + draft.yearFrom;
        }
        if (!filtersText.isBlank()) {
            name.append(" · ").append(filtersText);
        }
        if (draft.cityName != null) {
            name.append(" · ").append(draft.cityName);
        }
        if (draft.includeWords != null) {
            name.append(" · ").append(draft.includeWords);
        }
        String result = name.toString();
        return result.length() > 80 ? result.substring(0, 80) : result;
    }

    // ---------------------------------------------------------------- список

    private void listSubscriptions(long chatId) {
        List<Subscription> list = subscriptions.byChat(chatId);
        if (list.isEmpty()) {
            InlineKeyboard keyboard = InlineKeyboard.create()
                    .row(InlineKeyboard.Button.callback("➕ Создать", "new"));
            telegram.sendMessage(chatId, "Подписок пока нет.", keyboard);
            return;
        }
        for (Subscription subscription : list) {
            InlineKeyboard keyboard = InlineKeyboard.create()
                    .row(InlineKeyboard.Button.callback(subscription.isEnabled() ? "⏸ Пауза" : "▶️ Включить",
                                    "tg:" + subscription.getId()),
                            InlineKeyboard.Button.callback("✏️ Изменить", "e:m:" + subscription.getId()))
                    .row(InlineKeyboard.Button.callback("🔍 Тест", "test:" + subscription.getId()),
                            InlineKeyboard.Button.callback("🗑 Удалить", "del:" + subscription.getId()));
            telegram.sendMessage(chatId, describe(subscription), keyboard);
        }
        telegram.sendMessage(chatId, "➕ /new — добавить ещё одну подписку.", null);
    }

    private String describe(Subscription s) {
        StringBuilder sb = new StringBuilder();
        sb.append(s.isEnabled() ? "🔔" : "🔕").append(" <b>#").append(s.getId()).append(" ")
                .append(AdFormatter.escape(s.getName())).append("</b>\n");
        sb.append(describe(KufarCatalog.categoryName(s.getCategoryId()),
                FilterParams.decode(s.getFilters()),
                s.getYearFrom(), s.getYearTo(), s.getMileageMax(),
                s.getPriceMin(), s.getPriceMax(),
                s.getCityName(), s.getIncludeWords(), s.getExcludeWords(), s.getMatchMode(),
                s.isSearchInDescription()));
        sb.append("📊 Уведомлений: ").append(s.getNotifiedCount());
        if (s.getLastCheckedAt() != null) {
            sb.append(" · проверено ").append(AdFormatter.ago(s.getLastCheckedAt()));
        }
        return sb.toString();
    }

    private void toggleSubscription(long chatId, long id) {
        if (id <= 0) {
            return;
        }
        subscriptions.toggle(id, chatId);
        listSubscriptions(chatId);
    }

    private void deleteSubscription(long chatId, long id) {
        if (id <= 0) {
            return;
        }
        subscriptions.delete(id, chatId);
        telegram.sendMessage(chatId, "🗑 Подписка #" + id + " удалена.", null);
        listSubscriptions(chatId);
    }

    private void testSubscription(long chatId, long id) {
        Optional<Subscription> found = subscriptions.find(id, chatId);
        if (found.isEmpty()) {
            telegram.sendMessage(chatId, "Подписка не найдена.", null);
            return;
        }
        Subscription subscription = found.get();
        SearchCriteria criteria = subscriptions.criteria(subscription);
        List<KufarAd> ads = apiClient.search(criteria);
        if (ads.isEmpty()) {
            telegram.sendMessage(chatId, "kufar не ответил или выдача пуста. "
                    + "Проверьте /stats — если там идут блокировки, подождите.", null);
            return;
        }
        // Важно показывать то, что прошло ВСЕ фильтры, а не сырую выдачу kufar:
        // серверная выборка и наши проверки (слова, размеры, год) — разные вещи.
        List<KufarAd> matched = ads.stream().filter(ad -> matcher.matches(subscription, ad)).toList();
        if (matched.isEmpty()) {
            telegram.sendMessage(chatId, "🔍 Проверил " + ads.size() + " свежих объявлений — "
                    + "<b>ни одно не прошло фильтры</b>.\n\n"
                    + "Возможные причины: слишком узкий набор (размеры + слова), "
                    + "всё уже просмотрено, или фильтр отсекает всё. "
                    + "Попробуйте расширить размеры или убрать часть слов.", null);
            return;
        }
        StringBuilder sb = new StringBuilder("🔍 <b>Подходит под фильтры</b> (из " + ads.size()
                + " свежих): ").append(matched.size()).append("\n\n");
        int shown = 0;
        for (KufarAd ad : matched) {
            sb.append(formatter.shortLine(ad)).append('\n');
            if (++shown >= 5) {
                break;
            }
        }
        telegram.sendMessage(chatId, sb.toString(), null);
    }

    /**
     * /why — объясняет, почему конкретное объявление не пришло.
     * Проверяет по всем подпискам чата и печатает причину отказа каждой.
     */
    private void explainAd(long chatId, String argument) {
        if (argument.isBlank()) {
            telegram.sendMessage(chatId, "Пришлите ссылку или id объявления:\n"
                    + "<code>/why 1098239852</code>\n"
                    + "<code>/why https://www.kufar.by/item/1098239852</code>", null);
            return;
        }
        List<Subscription> subs = subscriptions.byChat(chatId);
        if (subs.isEmpty()) {
            telegram.sendMessage(chatId, "У вас пока нет подписок — сравнивать не с чем.", null);
            return;
        }
        Optional<KufarAd> loaded = inspector.inspect(argument);
        if (loaded.isEmpty()) {
            telegram.sendMessage(chatId, "Не удалось загрузить объявление. Проверьте ссылку или id.", null);
            return;
        }
        KufarAd ad = loaded.get();
        StringBuilder sb = new StringBuilder("🔍 <b>").append(AdFormatter.escape(ad.title())).append("</b>\n")
                .append(AdFormatter.escape(ad.priceLabel()));
        if (ad.city() != null && !ad.city().isBlank()) {
            sb.append(" · ").append(AdFormatter.escape(ad.city()));
        }
        sb.append("\n\n");
        for (Subscription subscription : subs) {
            List<String> reasons = matcher.explain(subscription, ad);
            if (reasons.isEmpty()) {
                sb.append("✅ <b>#").append(subscription.getId()).append("</b> — подходит\n");
            } else {
                sb.append("❌ <b>#").append(subscription.getId()).append("</b> — ")
                        .append(AdFormatter.escape(String.join("; ", reasons))).append('\n');
            }
        }
        sb.append("\n<i>Если объявление появилось раньше, чем вы создали подписку, "
                + "бот его не пришлёт — при создании он запоминает текущую выдачу.</i>");
        telegram.sendMessage(chatId, sb.toString(), null);
    }

    // ---------------------------------------------------------------- редактирование

    private void editCallback(long chatId, String data, long messageId) {
        String[] parts = data.split(":");
        if (parts.length < 3) {
            return;
        }
        String operation = parts[1];
        long subscriptionId = parseLong(parts[2], -1);
        if (subscriptionId <= 0) {
            return;
        }
        switch (operation) {
            case "m" -> showEditMenu(chatId, subscriptionId, messageId);
            case "f" -> startTextEdit(chatId, subscriptionId, parts.length > 3 ? parts[3] : "name");
            case "g" -> startCityEdit(chatId, subscriptionId);
            case "fl" -> startFiltersEdit(chatId, subscriptionId);
            case "cat" -> startCategoryEdit(chatId, subscriptionId);
            case "t" -> toggleEditFlag(chatId, subscriptionId, parts.length > 3 ? parts[3] : "mode", messageId);
            case "s" -> setInterval(chatId, subscriptionId, (int) parseLong(parts[3], 120), messageId);
            default -> {
            }
        }
    }

    private void showEditMenu(long chatId, long subscriptionId, long messageId) {
        Optional<Subscription> found = subscriptions.find(subscriptionId, chatId);
        if (found.isEmpty()) {
            telegram.sendMessage(chatId, "Подписка не найдена.", null);
            return;
        }
        Subscription s = found.get();
        String id = String.valueOf(s.getId());
        String text = "✏️ <b>Редактирование #" + id + "</b>\n\n" + describe(s) + "\n\nЧто меняем?";

        List<InlineKeyboard.Button> intervalButtons = new ArrayList<>();
        for (int seconds : new int[]{60, 120, 300, 600}) {
            intervalButtons.add(InlineKeyboard.Button.callback(
                    (s.getIntervalSeconds() == seconds ? "✅ " : "") + (seconds / 60) + "м",
                    "e:s:" + id + ":" + seconds));
        }

        InlineKeyboard keyboard = InlineKeyboard.create()
                .row(InlineKeyboard.Button.callback("🔤 Слова", "e:f:" + id + ":words"),
                        InlineKeyboard.Button.callback("💰 Цена", "e:f:" + id + ":price"))
                .row(InlineKeyboard.Button.callback("📍 Город", "e:g:" + id),
                        InlineKeyboard.Button.callback("🎛 Фильтры", "e:fl:" + id))
                .row(InlineKeyboard.Button.callback(
                                s.isAllWordsMode() ? "🔁 Все слова" : "🔁 Любое слово", "e:t:" + id + ":mode"),
                        InlineKeyboard.Button.callback(
                                s.isSearchInDescription() ? "📄 Название + описание" : "📝 Только название",
                                "e:t:" + id + ":scope"))
                .row(intervalButtons)
                .row(InlineKeyboard.Button.callback("✏️ Название", "e:f:" + id + ":name"),
                        InlineKeyboard.Button.callback("🗂 Категория", "e:cat:" + id))
                .row(InlineKeyboard.Button.callback("← К списку", "list"));

        if (messageId > 0 && telegram.editMessageText(chatId, messageId, text, keyboard)) {
            return;
        }
        telegram.sendMessage(chatId, text, keyboard);
    }

    /** Черновик, заполненный текущими значениями подписки (для правки). */
    private Draft draftFrom(Subscription s) {
        Draft draft = new Draft();
        draft.editId = s.getId();
        draft.categoryId = s.getCategoryId();
        draft.categoryName = KufarCatalog.categoryName(s.getCategoryId());
        draft.filters = new LinkedHashMap<>(FilterParams.decode(s.getFilters()));
        draft.yearFrom = s.getYearFrom();
        draft.yearTo = s.getYearTo();
        draft.mileageMax = s.getMileageMax();
        draft.priceMin = s.getPriceMin();
        draft.priceMax = s.getPriceMax();
        draft.regionId = s.getRegionId();
        draft.areaId = s.getAreaId();
        draft.cityName = s.getCityName();
        draft.query = s.getQuery();
        draft.includeWords = s.getIncludeWords();
        draft.excludeWords = s.getExcludeWords();
        draft.matchMode = s.isAllWordsMode() ? "ALL" : "ANY";
        draft.searchInDescription = s.isSearchInDescription();
        return draft;
    }

    private void startTextEdit(long chatId, long subscriptionId, String field) {
        Optional<Subscription> found = subscriptions.find(subscriptionId, chatId);
        if (found.isEmpty()) {
            return;
        }
        Subscription s = found.get();
        String step;
        String current;
        String hint;
        switch (field) {
            case "name" -> {
                step = STEP_EDIT_NAME;
                current = s.getName();
                hint = "Новое название подписки:";
            }
            case "words" -> {
                step = STEP_EDIT_WORDS;
                current = s.getIncludeWords() == null ? "—" : s.getIncludeWords();
                hint = "Слова через запятую, исключения после <code>|</code>:\n"
                        + "<code>adidas, new balance | копия</code>\n\n"
                        + "Отправьте <code>-</code>, чтобы убрать слова.";
            }
            default -> {
                step = STEP_EDIT_PRICE;
                current = priceText(s.getPriceMin(), s.getPriceMax());
                hint = "Цена: <code>100-500</code>, <code>от 300</code>, <code>до 1000</code> или <code>-</code>";
            }
        }
        saveState(chatId, step, draftFrom(s));
        telegram.sendMessage(chatId, "<b>Сейчас:</b> " + AdFormatter.escape(current) + "\n\n" + hint
                + "\n\n/cancel — отмена", null);
    }

    private void startCityEdit(long chatId, long subscriptionId) {
        Optional<Subscription> found = subscriptions.find(subscriptionId, chatId);
        if (found.isEmpty()) {
            return;
        }
        saveState(chatId, STEP_CITY, draftFrom(found.get()));
        askCity(chatId);
    }

    private void startFiltersEdit(long chatId, long subscriptionId) {
        Optional<Subscription> found = subscriptions.find(subscriptionId, chatId);
        if (found.isEmpty()) {
            return;
        }
        Draft draft = draftFrom(found.get());
        draft.filterIndex = 0;
        saveState(chatId, STEP_FILTER, draft);
        showFilter(chatId, 0);
    }

    private void startCategoryEdit(long chatId, long subscriptionId) {
        Optional<Subscription> found = subscriptions.find(subscriptionId, chatId);
        if (found.isEmpty()) {
            return;
        }
        Draft draft = draftFrom(found.get());
        draft.filters = new LinkedHashMap<>();
        draft.filterIndex = 0;
        saveState(chatId, STEP_GROUP, draft);
        showGroups(chatId);
    }

    private void toggleEditFlag(long chatId, long subscriptionId, String field, long messageId) {
        Optional<Subscription> found = subscriptions.find(subscriptionId, chatId);
        if (found.isEmpty()) {
            return;
        }
        Subscription s = found.get();
        if ("mode".equals(field)) {
            s.setMatchMode(s.isAllWordsMode() ? "ANY" : "ALL");
        } else {
            s.setSearchInDescription(!s.isSearchInDescription());
        }
        subscriptions.save(s);
        showEditMenu(chatId, s.getId(), messageId);
    }

    private void setInterval(long chatId, long subscriptionId, int seconds, long messageId) {
        Optional<Subscription> found = subscriptions.find(subscriptionId, chatId);
        if (found.isEmpty()) {
            return;
        }
        Subscription s = found.get();
        s.setIntervalSeconds(Math.max(60, seconds));
        s.setLastCheckedAt(null);
        subscriptions.save(s);
        showEditMenu(chatId, s.getId(), messageId);
    }

    private void applyNameEdit(long chatId, String text) {
        Optional<Subscription> found = edited(chatId);
        if (found.isEmpty()) {
            return;
        }
        String name = text.trim();
        if (name.isEmpty()) {
            telegram.sendMessage(chatId, "Название не может быть пустым.", null);
            return;
        }
        Subscription s = found.get();
        s.setName(name.length() > 90 ? name.substring(0, 90) : name);
        subscriptions.save(s);
        finishEdit(chatId, s);
    }

    private void applyWordsEdit(long chatId, String text) {
        Optional<Subscription> found = edited(chatId);
        if (found.isEmpty()) {
            return;
        }
        Subscription s = found.get();
        String trimmed = text.trim();
        if (trimmed.equals("-") || trimmed.isEmpty() || trimmed.equals("пропустить")) {
            s.setQuery(null);
            s.setIncludeWords(null);
            s.setExcludeWords(null);
        } else {
            String[] halves = trimmed.split("\\|", 2);
            String include = halves[0].trim();
            String exclude = halves.length > 1 ? halves[1].trim() : "";
            List<String> tokens = AdMatcher.tokenize(include);
            s.setIncludeWords(tokens.isEmpty() ? null : String.join(", ", tokens));
            s.setQuery(AdMatcher.queryFor(tokens, s.isAllWordsMode()));
            s.setExcludeWords(exclude.isEmpty() ? null : String.join(", ", AdMatcher.tokenize(exclude)));
        }
        subscriptions.save(s);
        finishEdit(chatId, s);
    }

    private void applyPriceEdit(long chatId, String text) {
        Optional<Subscription> found = edited(chatId);
        if (found.isEmpty()) {
            return;
        }
        Long[] range = parsePrice(text);
        if (range == null) {
            telegram.sendMessage(chatId, "Не разобрал цену. Примеры: <code>100-500</code>, "
                    + "<code>от 300</code>, <code>до 1000</code>, <code>-</code>", null);
            return;
        }
        Subscription s = found.get();
        s.setPriceMin(range[0]);
        s.setPriceMax(range[1]);
        subscriptions.save(s);
        finishEdit(chatId, s);
    }

    /** Подписка, которую сейчас правим (по черновику в состоянии чата). */
    private Optional<Subscription> edited(long chatId) {
        Draft draft = draft(chatId);
        if (draft.editId == null) {
            telegram.sendMessage(chatId, "Сессия правки истекла. Откройте /list → «✏️ Изменить».", null);
            reset(chatId);
            return Optional.empty();
        }
        Optional<Subscription> found = subscriptions.find(draft.editId, chatId);
        if (found.isEmpty()) {
            telegram.sendMessage(chatId, "Подписка не найдена.", null);
            reset(chatId);
        }
        return found;
    }

    private void finishEdit(long chatId, Subscription s) {
        reset(chatId);
        telegram.sendMessage(chatId, "✅ Изменения сохранены.", null);
        showEditMenu(chatId, s.getId(), 0);
    }

    private Long[] parsePrice(String text) {
        String raw = text.toLowerCase().replace(" ", "").replace("руб", "").replace("byn", "");
        if (raw.equals("-") || raw.isEmpty() || raw.equals("пропустить")) {
            return new Long[]{null, null};
        }
        Long min = null;
        Long max = null;
        boolean any = false;
        if (raw.startsWith("от")) {
            long value = parseLong(raw.substring(2), -1);
            if (value >= 0) {
                min = value;
                any = true;
            }
        } else if (raw.startsWith("до")) {
            long value = parseLong(raw.substring(2), -1);
            if (value >= 0) {
                max = value;
                any = true;
            }
        } else if (raw.contains("-")) {
            String[] halves = raw.split("-", 2);
            long from = parseLong(halves[0], -1);
            long to = parseLong(halves[1], -1);
            if (from >= 0) {
                min = from;
                any = true;
            }
            if (to >= 0) {
                max = to;
                any = true;
            }
        } else {
            long value = parseLong(raw, -1);
            if (value >= 0) {
                max = value;
                any = true;
            }
        }
        return any ? new Long[]{min, max} : null;
    }

    /** Записывает правки из мастера в существующую подписку. */
    private void saveEdited(long chatId, Draft draft) {
        Optional<Subscription> found = subscriptions.find(draft.editId, chatId);
        if (found.isEmpty()) {
            telegram.sendMessage(chatId, "Подписка не найдена.", null);
            reset(chatId);
            return;
        }
        Subscription s = found.get();
        s.setCategoryId(draft.categoryId);
        s.setPriceMin(draft.priceMin);
        s.setPriceMax(draft.priceMax);
        s.setRegionId(draft.regionId);
        s.setAreaId(draft.areaId);
        s.setCityName(draft.cityName);
        s.setQuery(draft.query);
        s.setIncludeWords(draft.includeWords);
        s.setExcludeWords(draft.excludeWords);
        s.setMatchMode("ALL".equals(draft.matchMode) ? "ALL" : "ANY");
        s.setSearchInDescription(draft.searchInDescription == null || draft.searchInDescription);
        s.setFilters(FilterParams.encode(draft.filters));
        s.setYearFrom(draft.yearFrom);
        s.setYearTo(draft.yearTo);
        s.setMileageMax(draft.mileageMax);
        // Фильтры изменились — заново запоминаем текущую выдачу, чтобы не завалить чат догоном.
        s.setBaselineDone(false);
        subscriptions.save(s);
        reset(chatId);
        telegram.sendMessage(chatId, "✅ Подписка #" + s.getId() + " обновлена. "
                + "Сейчас заново запомню текущую выдачу, дальше — только новые.", null);
        showEditMenu(chatId, s.getId(), 0);
    }

    private void sendStats(long chatId) {
        String text = "📊 <b>Состояние</b>\n\n"
                + "Активных подписок: <b>" + subscriptions.enabledCount() + "</b>\n"
                + "Запросов к kufar: <b>" + httpClient.requestCount() + "</b>\n"
                + "Блокировок: <b>" + httpClient.blockCount() + "</b>\n"
                + "Сетевых ошибок: <b>" + httpClient.failureCount() + "</b>\n"
                + (httpClient.coolingDown()
                ? "⏸ Пауза анти-детекта: ещё " + httpClient.cooldownRemainingSeconds() + " с\n"
                : "✅ Сейчас работаю\n")
                + (httpClient.lastError().isBlank() ? "" : "Последняя ошибка: " + AdFormatter.escape(httpClient.lastError()));
        telegram.sendMessage(chatId, text, null);
    }

    // ---------------------------------------------------------------- состояние

    private ChatState state(long chatId) {
        return states.findById(chatId).orElseGet(() -> {
            ChatState fresh = new ChatState();
            fresh.setChatId(chatId);
            fresh.setStep(STEP_IDLE);
            fresh.setPayload("{}");
            return fresh;
        });
    }

    private Draft draft(long chatId) {
        ChatState state = state(chatId);
        try {
            Draft parsed = mapper.readValue(state.getPayload(), Draft.class);
            // Старые состояния в БД придут без поля filters — без этого будет NPE.
            if (parsed.filters == null) {
                parsed.filters = new LinkedHashMap<>();
            }
            return parsed;
        } catch (Exception e) {
            return new Draft();
        }
    }

    private void saveState(long chatId, String step, Draft draft) {
        ChatState state = state(chatId);
        state.setStep(step);
        try {
            state.setPayload(mapper.writeValueAsString(draft));
        } catch (Exception e) {
            state.setPayload("{}");
        }
        state.setUpdatedAt(Instant.now());
        states.save(state);
    }

    private void reset(long chatId) {
        ChatState state = state(chatId);
        state.setStep(STEP_IDLE);
        state.setPayload("{}");
        state.setUpdatedAt(Instant.now());
        states.save(state);
    }

    private static int parseInt(String raw, int fallback) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static long parseLong(String raw, long fallback) {
        try {
            String cleaned = raw.replaceAll("[^0-9]", "");
            return cleaned.isEmpty() ? fallback : Long.parseLong(cleaned);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
