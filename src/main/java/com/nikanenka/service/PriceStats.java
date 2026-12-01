package com.nikanenka.service;

import com.nikanenka.kufar.KufarAd;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Оценка «рынка» по текущей выдаче подписки.
 *
 * Медиана устойчивее среднего: пара объявлений «за 1 рубль» или «за миллион»
 * не сдвинет её, а значит сигнал «ниже рынка» не будет врать.
 */
public final class PriceStats {

    private PriceStats() {
    }

    /**
     * Медиана цен в копейках по объявлениям, у которых цена есть.
     *
     * @return null, если выборка слишком маленькая (меньше minSamples)
     */
    public static Long medianByn(List<KufarAd> ads, int minSamples) {
        if (ads == null) {
            return null;
        }
        List<Long> prices = new ArrayList<>();
        for (KufarAd ad : ads) {
            if (ad.priceByn() != null && ad.priceByn() > 0) {
                prices.add(ad.priceByn());
            }
        }
        if (prices.size() < Math.max(3, minSamples)) {
            return null;
        }
        Collections.sort(prices);
        int middle = prices.size() / 2;
        if (prices.size() % 2 == 1) {
            return prices.get(middle);
        }
        return (prices.get(middle - 1) + prices.get(middle)) / 2;
    }

    /** Насколько цена ниже медианы в процентах (0 — на уровне, 25 — на четверть дешевле). */
    public static int discountPercent(long priceByn, long medianByn) {
        if (medianByn <= 0 || priceByn <= 0) {
            return 0;
        }
        return (int) Math.round((1.0 - (double) priceByn / medianByn) * 100);
    }
}
