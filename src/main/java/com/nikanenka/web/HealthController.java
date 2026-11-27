package com.nikanenka.web;

import com.nikanenka.antidetect.KufarHttpClient;
import com.nikanenka.config.AppProperties;
import com.nikanenka.service.SubscriptionService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Health-эндпоинт нужен хостингам (Render/Fly/healthcheck) и внешнему пингеру:
 * бесплатные «web service» засыпают без входящего трафика.
 */
@RestController
public class HealthController {

    private final SubscriptionService subscriptions;
    private final KufarHttpClient httpClient;
    private final AppProperties properties;

    public HealthController(SubscriptionService subscriptions,
                            KufarHttpClient httpClient,
                            AppProperties properties) {
        this.subscriptions = subscriptions;
        this.httpClient = httpClient;
        this.properties = properties;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "ok");
        body.put("telegramConfigured", properties.getTelegram().isConfigured());
        body.put("enabledSubscriptions", subscriptions.enabledCount());
        body.put("requests", httpClient.requestCount());
        body.put("blocks", httpClient.blockCount());
        body.put("failures", httpClient.failureCount());
        body.put("coolingDown", httpClient.coolingDown());
        body.put("cooldownRemainingSeconds", httpClient.cooldownRemainingSeconds());
        if (!httpClient.lastError().isBlank()) {
            body.put("lastError", httpClient.lastError());
        }
        return body;
    }

    @GetMapping("/")
    public String root() {
        return "Kufar Notifier Bot is running. /health for status.";
    }
}
