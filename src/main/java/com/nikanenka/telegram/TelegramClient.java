package com.nikanenka.telegram;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.nikanenka.config.AppProperties;
import okhttp3.FormBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Тонкий клиент Telegram Bot API (long polling + отправка сообщений).
 */
@Component
public class TelegramClient {

    private static final Logger log = LoggerFactory.getLogger(TelegramClient.class);
    private static final String API = "https://api.telegram.org/bot";

    private final AppProperties properties;
    private final ObjectMapper mapper;
    private final OkHttpClient client;
    private volatile long lastWarnAt;

    public TelegramClient(AppProperties properties, ObjectMapper mapper) {
        this.properties = properties;
        this.mapper = mapper;
        this.client = new OkHttpClient.Builder()
                .connectTimeout(Duration.ofSeconds(15))
                .readTimeout(Duration.ofSeconds(70))
                .writeTimeout(Duration.ofSeconds(20))
                .callTimeout(Duration.ofSeconds(90))
                .retryOnConnectionFailure(true)
                .build();
    }

    public boolean isConfigured() {
        return properties.getTelegram().isConfigured();
    }

    private String url(String method) {
        return API + properties.getTelegram().getToken() + "/" + method;
    }

    /** Long polling: ждём обновления до timeoutSeconds. */
    public List<JsonNode> getUpdates(long offset, int timeoutSeconds) {
        if (!isConfigured()) {
            return List.of();
        }
        FormBody.Builder form = new FormBody.Builder()
                .add("timeout", String.valueOf(timeoutSeconds))
                .add("allowed_updates", "[\"message\",\"callback_query\"]");
        if (offset > 0) {
            form.add("offset", String.valueOf(offset));
        }
        JsonNode response = post("getUpdates", form.build());
        List<JsonNode> result = new ArrayList<>();
        if (response == null) {
            // Сетевая ошибка: пауза, иначе цикл опроса раскрутится в горячий.
            sleepQuietly(5);
            return result;
        }
        if (!response.path("ok").asBoolean(false)) {
            // Например, неверный токен. Мгновенный ответ без паузы = холостой цикл.
            warnThrottled("getUpdates отклонён Telegram: " + response.path("description").asText("?"));
            sleepQuietly(5);
            return result;
        }
        if (response.path("result").isArray()) {
            response.path("result").forEach(result::add);
        }
        return result;
    }

    public Optional<Long> sendMessage(long chatId, String html, InlineKeyboard keyboard) {
        FormBody.Builder form = new FormBody.Builder()
                .add("chat_id", String.valueOf(chatId))
                .add("text", html)
                .add("parse_mode", "HTML")
                .add("disable_web_page_preview", "true");
        if (keyboard != null && !keyboard.isEmpty()) {
            form.add("reply_markup", keyboard.toJson());
        }
        JsonNode response = post("sendMessage", form.build());
        return messageId(response);
    }

    public Optional<Long> sendPhoto(long chatId, String photoUrl, String caption, InlineKeyboard keyboard) {
        FormBody.Builder form = new FormBody.Builder()
                .add("chat_id", String.valueOf(chatId))
                .add("photo", photoUrl)
                .add("caption", caption)
                .add("parse_mode", "HTML");
        if (keyboard != null && !keyboard.isEmpty()) {
            form.add("reply_markup", keyboard.toJson());
        }
        JsonNode response = post("sendPhoto", form.build());
        return messageId(response);
    }

    /**
     * Регистрирует меню команд. После этого Telegram сам показывает список при вводе «/»
     * и фильтрует его по префиксу: набранное «/st» подсветит /start и /stats.
     */
    public void setMyCommands() {
        if (!isConfigured()) {
            return;
        }
        java.util.LinkedHashMap<String, String> commands = new java.util.LinkedHashMap<>();
        commands.put("new", "Новая подписка");
        commands.put("list", "Мои подписки");
        commands.put("stats", "Состояние и статистика");
        commands.put("why", "Почему объявление не пришло");
        commands.put("start", "Справка и запуск");
        commands.put("help", "Справка по командам");
        commands.put("id", "Мой chat id");
        commands.put("cancel", "Отменить мастер");

        tools.jackson.databind.node.ArrayNode array = mapper.createArrayNode();
        commands.forEach((command, description) -> {
            tools.jackson.databind.node.ObjectNode node = array.addObject();
            node.put("command", command);
            node.put("description", description);
        });
        JsonNode response = post("setMyCommands",
                new FormBody.Builder().add("commands", array.toString()).build());
        if (response != null && response.path("ok").asBoolean(false)) {
            log.info("Меню команд зарегистрировано ({} шт.)", commands.size());
        } else {
            log.warn("Не удалось зарегистрировать меню команд: {}",
                    response == null ? "нет ответа" : response.path("description").asText("?"));
        }
    }

    /** Обновить существующее сообщение на месте (экраны с галочками). */
    public boolean editMessageText(long chatId, long messageId, String html, InlineKeyboard keyboard) {
        FormBody.Builder form = new FormBody.Builder()
                .add("chat_id", String.valueOf(chatId))
                .add("message_id", String.valueOf(messageId))
                .add("text", html)
                .add("parse_mode", "HTML")
                .add("disable_web_page_preview", "true");
        if (keyboard != null && !keyboard.isEmpty()) {
            form.add("reply_markup", keyboard.toJson());
        }
        JsonNode response = post("editMessageText", form.build());
        return response != null && response.path("ok").asBoolean(false);
    }

    public void answerCallback(String callbackId, String text) {
        FormBody.Builder form = new FormBody.Builder().add("callback_query_id", callbackId);
        if (text != null && !text.isBlank()) {
            form.add("text", text);
        }
        post("answerCallbackQuery", form.build());
    }

    public void sendToAdmin(String html) {
        String admin = properties.getTelegram().getAdminChatId();
        if (admin == null || admin.isBlank()) {
            return;
        }
        try {
            sendMessage(Long.parseLong(admin.trim()), html, null);
        } catch (NumberFormatException e) {
            log.warn("Некорректный TELEGRAM_ADMIN_CHAT_ID: {}", admin);
        }
    }

    private Optional<Long> messageId(JsonNode response) {
        if (response == null) {
            return Optional.empty();
        }
        if (!response.path("ok").asBoolean(false)) {
            log.warn("Telegram API отклонил запрос: {}", response.path("description").asText("?"));
            return Optional.empty();
        }
        JsonNode message = response.path("result");
        return message.has("message_id") ? Optional.of(message.path("message_id").asLong()) : Optional.empty();
    }

    private void sleepQuietly(long seconds) {
        try {
            java.util.concurrent.TimeUnit.SECONDS.sleep(seconds);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void warnThrottled(String message) {
        long now = System.currentTimeMillis();
        if (now - lastWarnAt > 60_000L) {
            lastWarnAt = now;
            log.warn(message);
        }
    }

    private JsonNode post(String method, RequestBody body) {
        if (!isConfigured()) {
            return null;
        }
        Request request = new Request.Builder().url(url(method)).post(body).build();
        try (Response response = client.newCall(request).execute()) {
            String raw = response.body() == null ? "" : response.body().string();
            if (raw.isBlank()) {
                return null;
            }
            if (response.code() == 429) {
                log.warn("Telegram rate limit: {}", raw);
            }
            return mapper.readTree(raw);
        } catch (IOException e) {
            log.warn("Ошибка запроса к Telegram ({}): {}", method, e.getMessage());
            return null;
        }
    }
}
