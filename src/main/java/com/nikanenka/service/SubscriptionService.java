package com.nikanenka.service;

import com.nikanenka.config.AppProperties;
import com.nikanenka.domain.SeenAdRepository;
import com.nikanenka.domain.Subscription;
import com.nikanenka.domain.SubscriptionRepository;
import com.nikanenka.kufar.FilterParams;
import com.nikanenka.kufar.KufarCatalog;
import com.nikanenka.kufar.SearchCriteria;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class SubscriptionService {

    private final SubscriptionRepository repository;
    private final SeenAdRepository seenRepository;
    private final AppProperties properties;

    public SubscriptionService(SubscriptionRepository repository,
                               SeenAdRepository seenRepository,
                               AppProperties properties) {
        this.repository = repository;
        this.seenRepository = seenRepository;
        this.properties = properties;
    }

    /** Превращает подписку в параметры запроса к API kufar. */
    public SearchCriteria criteria(Subscription subscription) {
        Map<String, List<String>> filters = KufarCatalog.serverParams(
                FilterParams.decode(subscription.getFilters()));
        return new SearchCriteria(
                subscription.getCategoryId(),
                subscription.getQuery(),
                subscription.getPriceMin(),
                subscription.getPriceMax(),
                subscription.getRegionId(),
                subscription.getAreaId(),
                properties.getPoll().getPageSize(),
                filters);
    }

    @Transactional
    public Subscription create(long chatId,
                               String name,
                               Integer categoryId,
                               Long priceMin,
                               Long priceMax,
                               Integer regionId,
                               Integer areaId,
                               String cityName,
                               String query,
                               String includeWords,
                               String excludeWords,
                               String matchMode,
                               boolean searchInDescription,
                               Map<String, List<String>> filters,
                               Integer yearFrom,
                               Integer yearTo,
                               Long mileageMax) {
        Subscription subscription = new Subscription();
        subscription.setChatId(chatId);
        subscription.setName(name == null || name.isBlank() ? "Подписка" : name);
        subscription.setCategoryId(categoryId);
        subscription.setPriceMin(priceMin);
        subscription.setPriceMax(priceMax);
        subscription.setRegionId(regionId);
        subscription.setAreaId(areaId);
        subscription.setCityName(cityName);
        subscription.setQuery(query);
        subscription.setIncludeWords(includeWords);
        subscription.setExcludeWords(excludeWords);
        subscription.setMatchMode("ALL".equalsIgnoreCase(matchMode) ? "ALL" : "ANY");
        subscription.setSearchInDescription(searchInDescription);
        subscription.setFilters(FilterParams.encode(filters));
        subscription.setYearFrom(yearFrom);
        subscription.setYearTo(yearTo);
        subscription.setMileageMax(mileageMax);
        subscription.setIntervalSeconds(properties.getPoll().getDefaultIntervalSeconds());
        subscription.setCreatedAt(Instant.now());
        subscription.setBaselineDone(false);
        return repository.save(subscription);
    }

    public List<Subscription> byChat(long chatId) {
        return repository.findByChatIdOrderByIdAsc(chatId);
    }

    public List<Subscription> enabled() {
        return repository.findByEnabledTrue();
    }

    public Optional<Subscription> find(long id, long chatId) {
        return repository.findByIdAndChatId(id, chatId);
    }

    public Optional<Subscription> find(long id) {
        return repository.findById(id);
    }

    @Transactional
    public boolean toggle(long id, long chatId) {
        Optional<Subscription> found = repository.findByIdAndChatId(id, chatId);
        if (found.isEmpty()) {
            return false;
        }
        Subscription subscription = found.get();
        subscription.setEnabled(!subscription.isEnabled());
        if (subscription.isEnabled()) {
            subscription.setLastCheckedAt(null);
        }
        repository.save(subscription);
        return subscription.isEnabled();
    }

    @Transactional
    public boolean delete(long id, long chatId) {
        Optional<Subscription> found = repository.findByIdAndChatId(id, chatId);
        if (found.isEmpty()) {
            return false;
        }
        seenRepository.deleteBySubscription(id);
        repository.delete(found.get());
        return true;
    }

    @Transactional
    public void save(Subscription subscription) {
        repository.save(subscription);
    }

    public long enabledCount() {
        return repository.countByEnabledTrue();
    }
}
