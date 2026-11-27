package com.nikanenka.telegram;

import java.util.ArrayList;
import java.util.List;

/**
 * Минималистичная инлайн-клавиатура Telegram (без сторонних библиотек).
 * JSON собирается вручную: структура простая, а зависимость от сериализатора тут лишняя.
 */
public final class InlineKeyboard {

    public record Button(String text, String callbackData, String url) {

        public static Button callback(String text, String data) {
            return new Button(text, data, null);
        }
    }

    private final List<List<Button>> rows = new ArrayList<>();

    public static InlineKeyboard create() {
        return new InlineKeyboard();
    }

    public InlineKeyboard row(Button... buttons) {
        rows.add(List.of(buttons));
        return this;
    }

    public InlineKeyboard row(List<Button> buttons) {
        rows.add(List.copyOf(buttons));
        return this;
    }

    public boolean isEmpty() {
        return rows.isEmpty();
    }

    public String toJson() {
        StringBuilder sb = new StringBuilder("{\"inline_keyboard\":[");
        for (int i = 0; i < rows.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('[');
            List<Button> row = rows.get(i);
            for (int j = 0; j < row.size(); j++) {
                if (j > 0) {
                    sb.append(',');
                }
                Button button = row.get(j);
                sb.append("{\"text\":\"").append(escape(button.text())).append('"');
                if (button.callbackData() != null) {
                    sb.append(",\"callback_data\":\"").append(escape(button.callbackData())).append('"');
                }
                if (button.url() != null) {
                    sb.append(",\"url\":\"").append(escape(button.url())).append('"');
                }
                sb.append('}');
            }
            sb.append(']');
        }
        return sb.append("]}").toString();
    }

    /** Экранирование по правилам JSON. */
    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }
}
