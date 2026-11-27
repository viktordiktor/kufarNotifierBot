package com.nikanenka.kufar;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Компактное кодирование выбранных фильтров для хранения в БД.
 *
 * Формат: "wcs=3,4;cnd=2" — код параметра = значения через запятую, пары через ";".
 * Специально без JSON: формат тривиален, читается глазами в БД и не зависит
 * от настроек сериализатора.
 */
public final class FilterParams {

    private FilterParams() {
    }

    public static String encode(Map<String, List<String>> filters) {
        if (filters == null || filters.isEmpty()) {
            return "";
        }
        List<String> pairs = new ArrayList<>();
        for (Map.Entry<String, List<String>> entry : filters.entrySet()) {
            if (entry.getValue() == null || entry.getValue().isEmpty()) {
                continue;
            }
            List<String> clean = new ArrayList<>();
            for (String value : entry.getValue()) {
                if (value != null && !value.isBlank()) {
                    clean.add(value.trim());
                }
            }
            if (!clean.isEmpty()) {
                pairs.add(entry.getKey() + "=" + String.join(",", clean));
            }
        }
        return String.join(";", pairs);
    }

    public static Map<String, List<String>> decode(String raw) {
        Map<String, List<String>> result = new LinkedHashMap<>();
        if (raw == null || raw.isBlank()) {
            return result;
        }
        for (String pair : raw.split(";")) {
            int eq = pair.indexOf('=');
            if (eq <= 0 || eq == pair.length() - 1) {
                continue;
            }
            String code = pair.substring(0, eq).trim();
            List<String> values = new ArrayList<>();
            for (String value : pair.substring(eq + 1).split(",")) {
                String trimmed = value.trim();
                if (!trimmed.isEmpty()) {
                    values.add(trimmed);
                }
            }
            if (!code.isEmpty() && !values.isEmpty()) {
                result.put(code, values);
            }
        }
        return result;
    }
}
