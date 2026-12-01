package com.nikanenka.service;

import com.nikanenka.antidetect.KufarHttpClient;
import com.nikanenka.kufar.KufarAd;
import com.nikanenka.kufar.KufarApiClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Загружает одно объявление по ссылке или id — для команды /why.
 *
 * У kufar нет публичного API «объявление по id», поэтому берём страницу объявления
 * и достаём данные из __NEXT_DATA__ (там лежит тот же объект, что отдаёт поиск).
 * Запрос разовый и по требованию пользователя, поэтому нагрузка на анти-детект мизерная.
 */
@Service
public class AdInspector {

    private static final Logger log = LoggerFactory.getLogger(AdInspector.class);

    private static final Pattern NEXT_DATA =
            Pattern.compile("<script id=\"__NEXT_DATA__\"[^>]*>([\\s\\S]*?)</script>");
    private static final Pattern AD_ID =
            Pattern.compile("(?:/item/|/vi/)(\\d{5,})|^\\s*(\\d{5,})\\s*$");

    private final KufarHttpClient http;
    private final KufarApiClient apiClient;
    private final ObjectMapper mapper;

    public AdInspector(KufarHttpClient http, KufarApiClient apiClient, ObjectMapper mapper) {
        this.http = http;
        this.apiClient = apiClient;
        this.mapper = mapper;
    }

    public Optional<KufarAd> inspect(String raw) {
        Long id = extractId(raw);
        if (id == null) {
            return Optional.empty();
        }
        Optional<String> html = http.getHtml("https://www.kufar.by/item/" + id, "https://www.kufar.by/");
        if (html.isEmpty()) {
            log.info("Не удалось загрузить объявление {}", id);
            return Optional.empty();
        }
        Matcher matcher = NEXT_DATA.matcher(html.get());
        if (!matcher.find()) {
            return Optional.empty();
        }
        try {
            JsonNode root = mapper.readTree(matcher.group(1));
            JsonNode adNode = findByAdId(root, id, Collections.newSetFromMap(new IdentityHashMap<>()));
            return adNode == null ? Optional.empty() : Optional.of(apiClient.toAd(adNode));
        } catch (Exception e) {
            log.info("Не удалось разобрать страницу объявления {}: {}", id, e.getMessage());
            return Optional.empty();
        }
    }

    static Long extractId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        Matcher matcher = AD_ID.matcher(raw.trim());
        if (!matcher.find()) {
            return null;
        }
        String digits = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
        try {
            return Long.valueOf(digits);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private JsonNode findByAdId(JsonNode node, long adId, Set<JsonNode> visited) {
        if (node == null || node.isNull() || !visited.add(node)) {
            return null;
        }
        if (node.isArray()) {
            for (JsonNode child : node) {
                JsonNode found = findByAdId(child, adId, visited);
                if (found != null) {
                    return found;
                }
            }
            return null;
        }
        if (!node.isObject()) {
            return null;
        }
        JsonNode id = node.get("ad_id");
        if (id != null && id.asLong() == adId) {
            return node;
        }
        for (Map.Entry<String, JsonNode> entry : node.properties()) {
            JsonNode found = findByAdId(entry.getValue(), adId, visited);
            if (found != null) {
                return found;
            }
        }
        return null;
    }
}
