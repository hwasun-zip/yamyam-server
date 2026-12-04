package com.yamyam.web;

import com.github.benmanes.caffeine.cache.stats.CacheStats;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.management.ManagementFactory;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 운영 지표. 날씨 캐시가 실제 트래픽에서 외부 API 호출을 얼마나 줄였는지 본다.
 * 서버가 다시 시작되면 0부터 다시 센다 (메모리에만 둔다). 개인정보는 없다.
 */
@RestController
@RequestMapping("/api/v1")
public class StatsController {

    private final CacheManager cacheManager;

    public StatsController(CacheManager cacheManager) { this.cacheManager = cacheManager; }

    @GetMapping("/stats")
    public Map<String, Object> stats() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("uptimeMinutes", ManagementFactory.getRuntimeMXBean().getUptime() / 60_000);
        if (cacheManager.getCache("weather") instanceof CaffeineCache c) {
            CacheStats s = c.getNativeCache().stats();
            Map<String, Object> w = new LinkedHashMap<>();
            w.put("requests", s.requestCount());
            w.put("hits", s.hitCount());
            w.put("misses", s.missCount());      // 외부 날씨 API를 실제로 부른 횟수 (기본값으로 대신한 경우 포함)
            w.put("hitRate", Math.round(s.hitRate() * 1000) / 1000.0);
            w.put("cachedGrids", c.getNativeCache().estimatedSize());
            out.put("weatherCache", w);
        }
        return out;
    }
}
