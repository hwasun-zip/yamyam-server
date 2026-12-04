package com.yamyam.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 자체 웹(yamyam-web) 전용 경로의 호출 제한.
 *
 * 웹은 브라우저에서 돌아서 API 키를 넣으면 누구나 꺼내 쓸 수 있다. (docs/api-spec.md 2장)
 * 그래서 웹 경로는 키 없이 열고, 대신 아래 두 가지로 막는다.
 *   1. IP별 분당 한도: 한 사람이 새로고침을 반복해도 날씨 API 호출이 폭증하지 않게 한다.
 *   2. 서버 전체 분당 한도: IP를 바꿔 가며 부르는 경우에도 외부 날씨 API 한도를 지킨다.
 * 허용 도메인(CORS)은 WebConfig에서 따로 건다. CORS는 브라우저만 지키므로 호출 제한이 실제 방어선이다.
 *
 * IP는 프록시가 붙인 X-Forwarded-For의 첫 값을 쓴다. 클라이언트가 이 값을 꾸밀 수 있어 IP 한도는 최선의 노력이고,
 * 꾸며도 넘을 수 없는 것이 서버 전체 한도다. 서버 1대 기준이며, 여러 대면 Redis 같은 공유 저장소로 옮긴다.
 */
@Component
public class WebClientRateLimiter implements HandlerInterceptor {

    private final int perIpPerMinute;
    private final int globalPerMinute;
    private final Clock clock;

    private final AtomicLong currentMinute = new AtomicLong(-1);
    private final AtomicInteger globalCount = new AtomicInteger();
    private final Map<String, AtomicInteger> perIp = new ConcurrentHashMap<>();

    @Autowired
    public WebClientRateLimiter(@Value("${yamyam.web.per-ip-per-minute}") int perIpPerMinute,
                                @Value("${yamyam.web.global-per-minute}") int globalPerMinute) {
        this(perIpPerMinute, globalPerMinute, Clock.systemUTC());
    }

    WebClientRateLimiter(int perIpPerMinute, int globalPerMinute, Clock clock) {
        this.perIpPerMinute = perIpPerMinute; this.globalPerMinute = globalPerMinute; this.clock = clock;
    }

    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) {
        // CORS 사전 요청(OPTIONS)은 실제 호출이 아니므로 세지 않는다
        if ("OPTIONS".equalsIgnoreCase(req.getMethod())) return true;

        long nowSec = clock.millis() / 1000;
        long minute = nowSec / 60;
        // 분이 바뀌면 지난 분의 기록을 통째로 비운다. IP 기록이 계속 쌓이지 않는다
        long prev = currentMinute.get();
        if (prev != minute && currentMinute.compareAndSet(prev, minute)) {
            perIp.clear();
            globalCount.set(0);
        }

        int ipUsed = perIp.computeIfAbsent(clientIp(req), k -> new AtomicInteger()).incrementAndGet();
        int globalUsed = globalCount.incrementAndGet();
        res.setHeader("X-RateLimit-Limit", String.valueOf(perIpPerMinute));
        res.setHeader("X-RateLimit-Remaining", String.valueOf(Math.max(0, perIpPerMinute - ipUsed)));

        if (ipUsed > perIpPerMinute || globalUsed > globalPerMinute) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "잠시 뒤 다시 시도해 주세요", null,
                    Map.of("Retry-After", String.valueOf(60 - nowSec % 60)));
        }
        return true;
    }

    static String clientIp(HttpServletRequest req) {
        String xff = req.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) return xff.split(",")[0].trim();
        return req.getRemoteAddr();
    }
}
