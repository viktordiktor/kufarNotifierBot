package com.nikanenka.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Одна подписка = один фильтр, который опрашивается по расписанию.
 */
@Entity
@Table(name = "subscriptions")
public class Subscription {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long chatId;

    @Column(nullable = false)
    private String name = "";

    private Integer categoryId;

    private Long priceMin;

    private Long priceMax;

    private Integer regionId;

    private Integer areaId;

    private String cityName;

    /** Полнотекстовый запрос для kufar. */
    private String query;

    /** Слова, каждое из которых должно встречаться (через запятую). */
    private String includeWords;

    /** Слова-исключения (через запятую). */
    private String excludeWords;

    /** Искать ли слова в описании: null/false — только в названии. */
    private Boolean searchInDescription = Boolean.TRUE;

    /**
     * ANY — достаточно хотя бы одного слова (по умолчанию), ALL — нужны все слова.
     * Колонка nullable: у подписок, созданных до появления режима, значение отсутствует.
     */
    private String matchMode = "ANY";

    /** Атрибутные фильтры kufar: "wcs=3,4;cnd=2" (см. FilterParams). */
    @Column(length = 1000)
    private String filters;

    /** Год выпуска: диапазон проверяется на нашей стороне (API умеет только точный год). */
    private Integer yearFrom;

    private Integer yearTo;

    /** Максимальный пробег, км — тоже проверяется на нашей стороне. */
    private Long mileageMax;

    @Column(nullable = false)
    private boolean enabled = true;

    @Column(nullable = false)
    private int intervalSeconds = 240;

    /** Первый опрос только запоминает текущую выдачу, чтобы не спамить старыми объявлениями. */
    @Column(nullable = false)
    private boolean baselineDone = false;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    private Instant lastCheckedAt;

    private Instant lastNotifiedAt;

    @Column(nullable = false)
    private int notifiedCount = 0;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getChatId() {
        return chatId;
    }

    public void setChatId(Long chatId) {
        this.chatId = chatId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Integer getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(Integer categoryId) {
        this.categoryId = categoryId;
    }

    public Long getPriceMin() {
        return priceMin;
    }

    public void setPriceMin(Long priceMin) {
        this.priceMin = priceMin;
    }

    public Long getPriceMax() {
        return priceMax;
    }

    public void setPriceMax(Long priceMax) {
        this.priceMax = priceMax;
    }

    public Integer getRegionId() {
        return regionId;
    }

    public void setRegionId(Integer regionId) {
        this.regionId = regionId;
    }

    public Integer getAreaId() {
        return areaId;
    }

    public void setAreaId(Integer areaId) {
        this.areaId = areaId;
    }

    public String getCityName() {
        return cityName;
    }

    public void setCityName(String cityName) {
        this.cityName = cityName;
    }

    public String getQuery() {
        return query;
    }

    public void setQuery(String query) {
        this.query = query;
    }

    public String getIncludeWords() {
        return includeWords;
    }

    public void setIncludeWords(String includeWords) {
        this.includeWords = includeWords;
    }

    public String getExcludeWords() {
        return excludeWords;
    }

    public void setExcludeWords(String excludeWords) {
        this.excludeWords = excludeWords;
    }

    public String getMatchMode() {
        return matchMode;
    }

    public void setMatchMode(String matchMode) {
        this.matchMode = matchMode;
    }

    /** Нужны все слова? Иначе достаточно любого. */
    public boolean isAllWordsMode() {
        return "ALL".equalsIgnoreCase(matchMode);
    }

    /** По умолчанию (и для старых подписок) ищем и в описании. */
    public boolean isSearchInDescription() {
        return searchInDescription == null || searchInDescription;
    }

    public void setSearchInDescription(Boolean searchInDescription) {
        this.searchInDescription = searchInDescription;
    }

    public String getFilters() {
        return filters;
    }

    public void setFilters(String filters) {
        this.filters = filters;
    }

    public Integer getYearFrom() {
        return yearFrom;
    }

    public void setYearFrom(Integer yearFrom) {
        this.yearFrom = yearFrom;
    }

    public Integer getYearTo() {
        return yearTo;
    }

    public void setYearTo(Integer yearTo) {
        this.yearTo = yearTo;
    }

    public Long getMileageMax() {
        return mileageMax;
    }

    public void setMileageMax(Long mileageMax) {
        this.mileageMax = mileageMax;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getIntervalSeconds() {
        return intervalSeconds;
    }

    public void setIntervalSeconds(int intervalSeconds) {
        this.intervalSeconds = intervalSeconds;
    }

    public boolean isBaselineDone() {
        return baselineDone;
    }

    public void setBaselineDone(boolean baselineDone) {
        this.baselineDone = baselineDone;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getLastCheckedAt() {
        return lastCheckedAt;
    }

    public void setLastCheckedAt(Instant lastCheckedAt) {
        this.lastCheckedAt = lastCheckedAt;
    }

    public Instant getLastNotifiedAt() {
        return lastNotifiedAt;
    }

    public void setLastNotifiedAt(Instant lastNotifiedAt) {
        this.lastNotifiedAt = lastNotifiedAt;
    }

    public int getNotifiedCount() {
        return notifiedCount;
    }

    public void setNotifiedCount(int notifiedCount) {
        this.notifiedCount = notifiedCount;
    }

    /** Пора ли опрашивать подписку. */
    public boolean isDue(Instant now) {
        if (!enabled) {
            return false;
        }
        if (lastCheckedAt == null) {
            return true;
        }
        return lastCheckedAt.plusSeconds(Math.max(30, intervalSeconds)).isBefore(now);
    }
}
