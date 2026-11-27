package com.nikanenka.antidetect;

import com.nikanenka.config.AppProperties;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Держит «липкий» браузерный профиль на несколько запросов, затем плавно ротирует.
 * Смена профиля на каждом запросе выглядит хуже, чем один стабильный браузер:
 * смена UA ломает связку с уже полученными cookie.
 */
@Component
public class ProfileRotator {

    private final List<BrowserProfile> profiles = BrowserProfiles.all();
    private final int rotateEvery;
    private int index = ThreadLocalRandom.current().nextInt(profiles.size());
    private int used;

    public ProfileRotator(AppProperties properties) {
        this.rotateEvery = Math.max(1, properties.getAntidetect().getRotateEveryRequests());
    }

    public synchronized BrowserProfile current() {
        if (used >= rotateEvery) {
            index = (index + 1) % profiles.size();
            used = 0;
        }
        used++;
        return profiles.get(index);
    }

    /** Принудительно переключиться на другой профиль (например, после блокировки). */
    public synchronized BrowserProfile forceRotate() {
        index = (index + 1) % profiles.size();
        used = 0;
        return profiles.get(index);
    }

    public List<BrowserProfile> profiles() {
        return profiles;
    }
}
