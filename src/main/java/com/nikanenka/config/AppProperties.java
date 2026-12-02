package com.nikanenka.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Корневая конфигурация приложения (префикс "kufar").
 */
@ConfigurationProperties(prefix = "kufar")
public class AppProperties {

    private final Telegram telegram = new Telegram();
    private final Poll poll = new Poll();
    private final Antidetect antidetect = new Antidetect();
    private final Storage storage = new Storage();
    private final Analysis analysis = new Analysis();

    public Telegram getTelegram() {
        return telegram;
    }

    public Poll getPoll() {
        return poll;
    }

    public Antidetect getAntidetect() {
        return antidetect;
    }

    public Storage getStorage() {
        return storage;
    }

    public Analysis getAnalysis() {
        return analysis;
    }

    /** Настройки сравнения цен с «такими же» объявлениями. */
    public static class Analysis {
        private boolean comparablePriceEnabled = true;
        private int comparableMinSamples = 5;
        private int comparableCacheHours = 6;
        private int comparableMaxTokens = 3;
        private int comparableMinTokens = 2;

        public boolean isComparablePriceEnabled() {
            return comparablePriceEnabled;
        }

        public void setComparablePriceEnabled(boolean comparablePriceEnabled) {
            this.comparablePriceEnabled = comparablePriceEnabled;
        }

        public int getComparableMinSamples() {
            return comparableMinSamples;
        }

        public void setComparableMinSamples(int comparableMinSamples) {
            this.comparableMinSamples = comparableMinSamples;
        }

        public int getComparableCacheHours() {
            return comparableCacheHours;
        }

        public void setComparableCacheHours(int comparableCacheHours) {
            this.comparableCacheHours = comparableCacheHours;
        }

        public int getComparableMaxTokens() {
            return comparableMaxTokens;
        }

        public void setComparableMaxTokens(int comparableMaxTokens) {
            this.comparableMaxTokens = comparableMaxTokens;
        }

        public int getComparableMinTokens() {
            return comparableMinTokens;
        }

        public void setComparableMinTokens(int comparableMinTokens) {
            this.comparableMinTokens = comparableMinTokens;
        }
    }

    public static class Telegram {
        private String token = "";
        private String adminChatId = "";

        public String getToken() {
            return token;
        }

        public void setToken(String token) {
            this.token = token;
        }

        public String getAdminChatId() {
            return adminChatId;
        }

        public void setAdminChatId(String adminChatId) {
            this.adminChatId = adminChatId;
        }

        public boolean isConfigured() {
            return token != null && !token.isBlank();
        }
    }

    public static class Poll {
        private long tickMs = 15000;
        private int defaultIntervalSeconds = 240;
        private int pageSize = 50;
        private boolean baselineOnCreate = true;
        private int maxPerTick = 5;

        public long getTickMs() {
            return tickMs;
        }

        public void setTickMs(long tickMs) {
            this.tickMs = tickMs;
        }

        public int getDefaultIntervalSeconds() {
            return defaultIntervalSeconds;
        }

        public void setDefaultIntervalSeconds(int defaultIntervalSeconds) {
            this.defaultIntervalSeconds = defaultIntervalSeconds;
        }

        public int getPageSize() {
            return pageSize;
        }

        public void setPageSize(int pageSize) {
            this.pageSize = pageSize;
        }

        public boolean isBaselineOnCreate() {
            return baselineOnCreate;
        }

        public void setBaselineOnCreate(boolean baselineOnCreate) {
            this.baselineOnCreate = baselineOnCreate;
        }

        public int getMaxPerTick() {
            return maxPerTick;
        }

        public void setMaxPerTick(int maxPerTick) {
            this.maxPerTick = maxPerTick;
        }
    }

    public static class Antidetect {
        private boolean enabled = true;
        private boolean warmupEnabled = false;
        private long minRequestIntervalMs = 1800;
        private long jitterMs = 1200;
        private int maxRetries = 3;
        private int baseCooldownSeconds = 600;
        private int rotateEveryRequests = 6;
        private boolean http2 = true;
        private final Proxy proxy = new Proxy();

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public boolean isWarmupEnabled() {
            return warmupEnabled;
        }

        public void setWarmupEnabled(boolean warmupEnabled) {
            this.warmupEnabled = warmupEnabled;
        }

        public long getMinRequestIntervalMs() {
            return minRequestIntervalMs;
        }

        public void setMinRequestIntervalMs(long minRequestIntervalMs) {
            this.minRequestIntervalMs = minRequestIntervalMs;
        }

        public long getJitterMs() {
            return jitterMs;
        }

        public void setJitterMs(long jitterMs) {
            this.jitterMs = jitterMs;
        }

        public int getMaxRetries() {
            return maxRetries;
        }

        public void setMaxRetries(int maxRetries) {
            this.maxRetries = maxRetries;
        }

        public int getBaseCooldownSeconds() {
            return baseCooldownSeconds;
        }

        public void setBaseCooldownSeconds(int baseCooldownSeconds) {
            this.baseCooldownSeconds = baseCooldownSeconds;
        }

        public int getRotateEveryRequests() {
            return rotateEveryRequests;
        }

        public void setRotateEveryRequests(int rotateEveryRequests) {
            this.rotateEveryRequests = rotateEveryRequests;
        }

        public boolean isHttp2() {
            return http2;
        }

        public void setHttp2(boolean http2) {
            this.http2 = http2;
        }

        public Proxy getProxy() {
            return proxy;
        }
    }

    public static class Proxy {
        private boolean enabled = false;
        private List<String> list = new ArrayList<>();
        private boolean allowDirect = true;
        private int healthCheckSeconds = 900;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public List<String> getList() {
            return list;
        }

        public void setList(List<String> list) {
            this.list = list;
        }

        public boolean isAllowDirect() {
            return allowDirect;
        }

        public void setAllowDirect(boolean allowDirect) {
            this.allowDirect = allowDirect;
        }

        public int getHealthCheckSeconds() {
            return healthCheckSeconds;
        }

        public void setHealthCheckSeconds(int healthCheckSeconds) {
            this.healthCheckSeconds = healthCheckSeconds;
        }
    }

    public static class Storage {
        private String dataDir = "./data";
        /** Сколько дней хранить отметки о просмотренных объявлениях. */
        private int seenRetentionDays = 30;
        /** Сколько дней хранить незавершённые черновики мастеров. */
        private int chatStateRetentionDays = 3;

        public String getDataDir() {
            return dataDir;
        }

        public void setDataDir(String dataDir) {
            this.dataDir = dataDir;
        }

        public int getSeenRetentionDays() {
            return seenRetentionDays;
        }

        public void setSeenRetentionDays(int seenRetentionDays) {
            this.seenRetentionDays = seenRetentionDays;
        }

        public int getChatStateRetentionDays() {
            return chatStateRetentionDays;
        }

        public void setChatStateRetentionDays(int chatStateRetentionDays) {
            this.chatStateRetentionDays = chatStateRetentionDays;
        }
    }
}
