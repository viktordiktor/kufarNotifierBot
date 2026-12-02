package com.nikanenka.service;

import com.nikanenka.antidetect.KufarHttpClient;
import com.nikanenka.config.AppProperties;
import com.nikanenka.domain.SeenAd;
import com.nikanenka.domain.SeenAdRepository;
import com.nikanenka.domain.Subscription;
import com.nikanenka.kufar.KufarAd;
import com.nikanenka.kufar.KufarApiClient;
import com.nikanenka.telegram.TelegramClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Планировщик: раз в тик проверяет, каким подпискам пора обновиться,
 * и шлёт в Telegram только то, чего пользователь ещё не видел.
 *
 * Опрос строго последовательный: параллельные запросы к kufar мгновенно
 * выдают автоматизацию и рвут rate-limit.
 */
@Service
public class PollingService {

    private static final Logger log = LoggerFactory.getLogger(PollingService.class);
    private static final int MAX_NOTIFICATIONS_PER_CHECK = 10;

    private final SubscriptionService subscriptionService;
    private final SeenAdRepository seenRepository;
    private final KufarApiClient apiClient;
    private final AdMatcher matcher;
    private final AdFormatter formatter;
    private final TelegramClient telegram;
    private final KufarHttpClient httpClient;
    private final ComparablePriceService comparablePriceService;
    private final AppProperties properties;

    public PollingService(SubscriptionService subscriptionService,
                          SeenAdRepository seenRepository,
                          KufarApiClient apiClient,
                          AdMatcher matcher,
                          AdFormatter formatter,
                          TelegramClient telegram,
                          KufarHttpClient httpClient,
                          ComparablePriceService comparablePriceService,
                          AppProperties properties) {
        this.subscriptionService = subscriptionService;
        this.seenRepository = seenRepository;
        this.apiClient = apiClient;
        this.matcher = matcher;
        this.formatter = formatter;
        this.telegram = telegram;
        this.httpClient = httpClient;
        this.comparablePriceService = comparablePriceService;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${kufar.poll.tick-ms:15000}", initialDelayString = "15000")
    public void tick() {
        if (!telegram.isConfigured()) {
            return;
        }
        if (httpClient.coolingDown()) {
            log.debug("Пропуск тика: кулдаун анти-детекта, осталось {} c", httpClient.cooldownRemainingSeconds());
            return;
        }
        Instant now = Instant.now();
        List<Subscription> due = subscriptionService.enabled().stream()
                .filter(s -> s.isDue(now))
                .limit(Math.max(1, properties.getPoll().getMaxPerTick()))
                .toList();
        for (Subscription subscription : due) {
            try {
                check(subscription);
            } catch (Exception e) {
                log.warn("Ошибка при опросе подписки {}: {}", subscription.getId(), e.getMessage());
            } finally {
                subscription.setLastCheckedAt(Instant.now());
                subscriptionService.save(subscription);
            }
        }
    }

    private void check(Subscription subscription) {
        List<KufarAd> ads = apiClient.search(subscriptionService.criteria(subscription));
        if (ads.isEmpty()) {
            return;
        }
        if (!subscription.isBaselineDone()) {
            baseline(subscription, ads);
            return;
        }

        Set<Long> ids = new HashSet<>();
        for (KufarAd ad : ads) {
            ids.add(ad.id());
        }
        Set<Long> alreadySeen = new HashSet<>(seenRepository.findSeenAdIds(subscription.getId(), ids));

        List<KufarAd> fresh = new ArrayList<>();
        for (KufarAd ad : ads) {
            if (!alreadySeen.contains(ad.id())) {
                fresh.add(ad);
            }
        }
        if (fresh.isEmpty()) {
            return;
        }

        List<SeenAd> toPersist = new ArrayList<>();
        for (KufarAd ad : fresh) {
            toPersist.add(new SeenAd(subscription.getId(), ad.id()));
        }
        seenRepository.saveAll(toPersist);

        List<KufarAd> matched = fresh.stream()
                .filter(ad -> matcher.matches(subscription, ad))
                .toList();
        if (matched.isEmpty()) {
            return;
        }


        // Свежие идут сверху — отправляем в хронологическом порядке.
        List<KufarAd> ordered = new ArrayList<>(matched);
        java.util.Collections.reverse(ordered);

        int sent = 0;
        for (KufarAd ad : ordered) {
            if (sent >= MAX_NOTIFICATIONS_PER_CHECK) {
                break;
            }
            notifyAd(subscription.getChatId(), subscription, ad);
            sent++;
        }
        if (ordered.size() > sent) {
            telegram.sendMessage(subscription.getChatId(),
                    "…и ещё <b>" + (ordered.size() - sent) + "</b> новых объявлений по подписке «"
                            + AdFormatter.escape(subscription.getName()) + "».",
                    null);
        }
        subscription.setLastNotifiedAt(Instant.now());
        subscription.setNotifiedCount(subscription.getNotifiedCount() + sent);
    }

    /** Первый опрос: запоминаем текущую выдачу, чтобы не завалить чат старыми объявлениями. */
    private void baseline(Subscription subscription, List<KufarAd> ads) {
        List<SeenAd> toPersist = new ArrayList<>();
        for (KufarAd ad : ads) {
            toPersist.add(new SeenAd(subscription.getId(), ad.id()));
        }
        seenRepository.saveAll(toPersist);
        subscription.setBaselineDone(true);
        subscriptionService.save(subscription);

        long matching = ads.stream().filter(ad -> matcher.matches(subscription, ad)).count();
        telegram.sendMessage(subscription.getChatId(),
                "✅ Подписка <b>" + AdFormatter.escape(subscription.getName()) + "</b> активна.\n"
                        + "Сейчас в выдаче " + ads.size() + " объявлений"
                        + (matching > 0 ? " (под фильтр попадает " + matching + ")" : "")
                        + ". Дальше буду присылать только новые — проверка каждые "
                        + (subscription.getIntervalSeconds() / 60) + " мин.",
                null);
        log.info("Базовая линия подписки {}: {} объявлений", subscription.getId(), ads.size());
    }

    private void notifyAd(long chatId, Subscription subscription, KufarAd ad) {
        // Сравниваем с такими же объявлениями (по модели), а не со всей выдачей.
        ComparablePriceService.ComparablePrice comparable = comparablePriceService
                .estimate(ad, subscription.getCategoryId(), subscription.getRegionId())
                .orElse(null);
        String caption = formatter.caption(ad, subscription, comparable);
        // Пауза под рукой: увидел объявление и понял, что дальше не нужно.
        com.nikanenka.telegram.InlineKeyboard keyboard = com.nikanenka.telegram.InlineKeyboard.create()
                .row(com.nikanenka.telegram.InlineKeyboard.Button.callback(
                        "⏸ Пауза подписки", "pause:" + subscription.getId()));
        String image = ad.mainImage();
        if (image != null) {
            if (telegram.sendPhoto(chatId, image, caption, keyboard).isPresent()) {
                return;
            }
            log.debug("Не удалось отправить фото, отправляю текст: {}", ad.id());
        }
        telegram.sendMessage(chatId, caption, keyboard);
    }
}
