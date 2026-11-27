package com.nikanenka.telegram;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.nikanenka.antidetect.KufarHttpClient;
import com.nikanenka.config.AppProperties;
import com.nikanenka.domain.ChatState;
import com.nikanenka.domain.ChatStateRepository;
import com.nikanenka.domain.Subscription;
import com.nikanenka.kufar.KufarAd;
import com.nikanenka.kufar.KufarApiClient;
import com.nikanenka.kufar.KufarCatalog;
import com.nikanenka.kufar.SearchCriteria;
import com.nikanenka.service.AdFormatter;
import com.nikanenka.service.AdMatcher;
import com.nikanenka.service.SubscriptionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Вся логика общения с пользователем: команды и пошаговый мастер подписки.
 */
@Component
public class BotHandler {

    private static final Logger log = LoggerFactory.getLogger(BotHandler.class);

    private static final String STEP_IDLE = "IDLE";
    private static final String STEP_GROUP = "CATEGORY_GROUP";
    private static final String STEP_LEAF = "CATEGORY_LEAF";
    private static final String STEP_PRICE = "PRICE";
    private static final String STEP_CITY = "CITY";
    private static final String STEP_CITY_MANUAL = "CITY_MANUAL";
    private static final String STEP_WORDS = "WORDS";
    private static final String STEP_CONFIRM = "CONFIRM";

    private final TelegramClient telegram;
    private final ChatStateRepository states;
    private final SubscriptionService subscriptions;
    private final KufarApiClient apiClient;
    private final AdFormatter formatter;
    private final KufarHttpClient httpClient;
    private final AppProperties properties;
    private final ObjectMapper mapper;

    public BotHandler(TelegramClient telegram,
                      ChatStateRepository states,
                      SubscriptionService subscriptions,
                      KufarApiClient apiClient,
                      AdFormatter formatter,
                      KufarHttpClient httpClient,
                      AppProperties properties,
                      ObjectMapper mapper) {
        this.telegram = telegram;
        this.states = states;
        this.subscriptions = subscriptions;
        this.apiClient = apiClient;
        this.formatter = formatter;
        this.httpClient = httpClient;
        this.properties = properties;
        this.mapper = mapper;
    }

    /** Черновик подписки, который ходит по шагам мастера. */
    public static class Draft {
        public Integer categoryId;
        public String categoryName;
        public Long priceMin;
        public Long priceMax;
        public Integer regionId;
        public Integer areaId;
        public String cityName;
        public String query;
        public String includeWords;
        public String excludeWords;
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
            case STEP_PRICE -> applyPrice(chatId, text);
            case STEP_CITY_MANUAL -> applyCityName(chatId, text);
            case STEP_WORDS -> applyWords(chatId, text);
            case STEP_CONFIRM -> telegram.sendMessage(chatId,
                    "Нажмите «Сохранить» или «Отмена» на сообщении выше.", null);
            default -> telegram.sendMessage(chatId,
                    "Не понял. Команды: /new — новая подписка, /list — мои подписки.", null);
        }
    }

    private void handleCallback(JsonNode callback) {
        String data = callback.path("data").asText("");
        String callbackId = callback.path("id").asText();
        long chatId = callback.path("message").path("chat").path("id").asLong();
        telegram.answerCallback(callbackId, null);

        if (data.equals("new")) {
            startWizard(chatId);
        } else if (data.equals("list")) {
            listSubscriptions(chatId);
        } else if (data.startsWith("g:")) {
            showGroup(chatId, parseInt(data.substring(2), 0));
        } else if (data.equals("back:groups")) {
            showGroups(chatId);
        } else if (data.startsWith("c:")) {
            pickCategory(chatId, parseInt(data.substring(2), -1));
        } else if (data.equals("skip:price")) {
            Draft draft = draft(chatId);
            draft.priceMin = null;
            draft.priceMax = null;
            saveState(chatId, STEP_CITY, draft);
            askCity(chatId);
        } else if (data.startsWith("loc:")) {
            pickLocation(chatId, data.substring(4));
        } else if (data.equals("skip:words")) {
            applyWords(chatId, "-");
        } else if (data.equals("save")) {
            saveWizard(chatId);
        } else if (data.equals("cancel")) {
            reset(chatId);
            telegram.sendMessage(chatId, "Отменено. /new — начать заново.", null);
        } else if (data.startsWith("tg:")) {
            toggleSubscription(chatId, parseLong(data.substring(3), -1));
        } else if (data.startsWith("del:")) {
            deleteSubscription(chatId, parseLong(data.substring(4), -1));
        } else if (data.startsWith("test:")) {
            testSubscription(chatId, parseLong(data.substring(5), -1));
        }
    }

    private void command(long chatId, String raw) {
        String command = raw.split("\\s+")[0];
        int at = command.indexOf('@');
        if (at > 0) {
            command = command.substring(0, at);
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
            default -> telegram.sendMessage(chatId, "Неизвестная команда. /help — список команд.", null);
        }
    }

    private void sendWelcome(long chatId) {
        String text = """
                👋 <b>Kufar Notifier</b>
                
                Слежу за новыми объявлениями на kufar.by и присылаю их сюда — с фото, ценой и ссылкой.
                
                <b>Команды</b>
                /new — новая подписка (категория → цена → город → слова)
                /list — мои подписки: пауза, удаление, тест
                /stats — состояние и статистика запросов
                /id — ваш chat id
                /help — эта справка
                """;
        InlineKeyboard keyboard = InlineKeyboard.create()
                .row(InlineKeyboard.Button.callback("➕ Новая подписка", "new"))
                .row(InlineKeyboard.Button.callback("📋 Мои подписки", "list"));
        telegram.sendMessage(chatId, text, keyboard);
    }

    // ---------------------------------------------------------------- wizard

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
        telegram.sendMessage(chatId, "1/4. Выберите <b>категорию</b>:", keyboard);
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
        saveState(chatId, STEP_PRICE, draft);

        InlineKeyboard keyboard = InlineKeyboard.create()
                .row(InlineKeyboard.Button.callback("Пропустить", "skip:price"))
                .row(InlineKeyboard.Button.callback("✖️ Отмена", "cancel"));
        telegram.sendMessage(chatId, "2/4. Введите <b>цену</b> в BYN:\n"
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
        telegram.sendMessage(chatId, "3/4. Выберите <b>город</b>:", keyboard);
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

    private void askWords(long chatId) {
        InlineKeyboard keyboard = InlineKeyboard.create()
                .row(InlineKeyboard.Button.callback("Без ключевых слов", "skip:words"))
                .row(InlineKeyboard.Button.callback("✖️ Отмена", "cancel"));
        telegram.sendMessage(chatId, "4/4. <b>Ключевые слова</b> (необязательно).\n\n"
                + "Все слова должны встречаться в объявлении. Исключения — после <code>|</code>:\n"
                + "<code>iphone 13 | битый, ремонт</code>\n\n"
                + "Отправьте <code>-</code>, чтобы искать без слов.", keyboard);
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
            draft.query = include.isEmpty() ? null : include;
            draft.includeWords = include.isEmpty() ? null : String.join(", ", AdMatcher.tokenize(include));
            draft.excludeWords = exclude.isEmpty() ? null : String.join(", ", AdMatcher.tokenize(exclude));
        }
        saveState(chatId, STEP_CONFIRM, draft);
        showSummary(chatId, draft);
    }

    private void showSummary(long chatId, Draft draft) {
        StringBuilder sb = new StringBuilder("Проверьте подписку:\n\n");
        sb.append("🗂 Категория: <b>").append(AdFormatter.escape(
                draft.categoryName == null ? "Любая" : draft.categoryName)).append("</b>\n");
        sb.append("💰 Цена: <b>").append(priceText(draft.priceMin, draft.priceMax)).append("</b>\n");
        sb.append("📍 Город: <b>").append(AdFormatter.escape(
                draft.cityName == null ? "Вся Беларусь" : draft.cityName)).append("</b>\n");
        if (draft.includeWords != null) {
            sb.append("🔎 Слова: <b>").append(AdFormatter.escape(draft.includeWords)).append("</b>\n");
        }
        if (draft.excludeWords != null) {
            sb.append("🚫 Исключить: <b>").append(AdFormatter.escape(draft.excludeWords)).append("</b>\n");
        }
        sb.append("\n⏱ Проверка каждые ")
                .append(properties.getPoll().getDefaultIntervalSeconds() / 60).append(" мин.");

        InlineKeyboard keyboard = InlineKeyboard.create()
                .row(InlineKeyboard.Button.callback("✅ Сохранить", "save"),
                        InlineKeyboard.Button.callback("✖️ Отмена", "cancel"));
        telegram.sendMessage(chatId, sb.toString(), keyboard);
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
        String name = buildName(draft);
        Subscription subscription = subscriptions.create(chatId, name, draft.categoryId,
                draft.priceMin, draft.priceMax, draft.regionId, draft.areaId, draft.cityName,
                draft.query, draft.includeWords, draft.excludeWords);
        reset(chatId);
        telegram.sendMessage(chatId, "✅ Подписка <b>#" + subscription.getId() + " " + AdFormatter.escape(name)
                + "</b> создана.\nСейчас запомню текущую выдачу, а дальше буду присылать только новые объявления.\n\n"
                + "/list — управление подписками.", null);
    }

    private String buildName(Draft draft) {
        StringBuilder name = new StringBuilder(draft.categoryName == null ? "Подписка" : draft.categoryName);
        if (draft.cityName != null) {
            name.append(" · ").append(draft.cityName);
        }
        if (draft.includeWords != null) {
            name.append(" · ").append(draft.includeWords);
        }
        String result = name.toString();
        return result.length() > 80 ? result.substring(0, 80) : result;
    }

    // ---------------------------------------------------------------- list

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
                            InlineKeyboard.Button.callback("🔍 Тест", "test:" + subscription.getId()),
                            InlineKeyboard.Button.callback("🗑 Удалить", "del:" + subscription.getId()));
            telegram.sendMessage(chatId, describe(subscription), keyboard);
        }
        telegram.sendMessage(chatId, "➕ /new — добавить ещё одну подписку.", null);
    }

    private String describe(Subscription s) {
        StringBuilder sb = new StringBuilder();
        sb.append(s.isEnabled() ? "🔔" : "🔕").append(" <b>#").append(s.getId()).append(" ")
                .append(AdFormatter.escape(s.getName())).append("</b>\n");
        sb.append("🗂 ").append(AdFormatter.escape(KufarCatalog.categoryName(s.getCategoryId()))).append('\n');
        sb.append("💰 ").append(priceText(s.getPriceMin(), s.getPriceMax())).append('\n');
        sb.append("📍 ").append(AdFormatter.escape(
                s.getCityName() == null || s.getCityName().isBlank() ? "Вся Беларусь" : s.getCityName())).append('\n');
        if (s.getExcludeWords() != null) {
            sb.append("🚫 ").append(AdFormatter.escape(s.getExcludeWords())).append('\n');
        }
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
        boolean enabled = subscriptions.toggle(id, chatId);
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
        SearchCriteria criteria = new SearchCriteria(subscription.getCategoryId(), subscription.getQuery(),
                subscription.getPriceMin(), subscription.getPriceMax(), subscription.getRegionId(),
                subscription.getAreaId(), 5);
        List<KufarAd> ads = apiClient.search(criteria);
        if (ads.isEmpty()) {
            telegram.sendMessage(chatId, "Сейчас выдача пуста или kufar не ответил. "
                    + "Проверьте /stats — если там идут блокировки, подождите.", null);
            return;
        }
        StringBuilder sb = new StringBuilder("🔍 <b>Пример выдачи</b> для #" + id + "\n\n");
        int shown = 0;
        for (KufarAd ad : ads) {
            sb.append(formatter.shortLine(ad)).append('\n');
            if (++shown >= 5) {
                break;
            }
        }
        telegram.sendMessage(chatId, sb.toString(), null);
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

    // ---------------------------------------------------------------- state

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
            return mapper.readValue(state.getPayload(), Draft.class);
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
