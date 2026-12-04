package com.yamyam.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 자체 웹 경로의 IP별, 서버 전체 분당 호출 제한. 시계를 고정해 분 경계에서 흔들리지 않게 한다. */
class WebClientRateLimiterTest {

    static MockHttpServletResponse call(WebClientRateLimiter it, String ip) {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/web/today");
        req.addHeader("X-Forwarded-For", ip + ", 10.0.0.1");   // 첫 값이 실제 접속자, 뒤는 중간 프록시
        MockHttpServletResponse res = new MockHttpServletResponse();
        it.preHandle(req, res, new Object());
        return res;
    }

    @Test
    void IP별_한도를_넘으면_429와_다음_분까지_남은_초를_알려준다() {
        WebClientRateLimiter it = new WebClientRateLimiter(2, 100,
                Clock.fixed(Instant.parse("2026-12-04T03:00:40Z"), ZoneOffset.UTC));
        assertThat(call(it, "1.1.1.1").getHeader("X-RateLimit-Remaining")).isEqualTo("1");
        assertThat(call(it, "1.1.1.1").getHeader("X-RateLimit-Remaining")).isEqualTo("0");
        assertThatThrownBy(() -> call(it, "1.1.1.1"))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.code()).isEqualTo("RATE_LIMITED");
                    assertThat(e.headers().get("Retry-After")).isEqualTo("20");
                });
        // 다른 사람은 영향을 받지 않는다
        assertThat(call(it, "2.2.2.2").getHeader("X-RateLimit-Remaining")).isEqualTo("1");
    }

    @Test
    void IP를_바꿔_가며_불러도_서버_전체_한도에서_막힌다() {
        WebClientRateLimiter it = new WebClientRateLimiter(100, 3,
                Clock.fixed(Instant.parse("2026-12-04T03:00:00Z"), ZoneOffset.UTC));
        call(it, "1.0.0.1"); call(it, "1.0.0.2"); call(it, "1.0.0.3");
        assertThatThrownBy(() -> call(it, "1.0.0.4")).isInstanceOf(ApiException.class);
    }

    @Test
    void 다음_분이_되면_다시_부를_수_있다() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-04T03:00:59Z"));
        WebClientRateLimiter it = new WebClientRateLimiter(1, 100, clock);
        call(it, "1.1.1.1");
        assertThatThrownBy(() -> call(it, "1.1.1.1")).isInstanceOf(ApiException.class);
        clock.now = Instant.parse("2026-12-04T03:01:00Z");
        assertThat(call(it, "1.1.1.1").getHeader("X-RateLimit-Remaining")).isEqualTo("0");
    }

    @Test
    void CORS_사전_요청은_세지_않는다() {
        WebClientRateLimiter it = new WebClientRateLimiter(1, 1,
                Clock.fixed(Instant.parse("2026-12-04T03:00:00Z"), ZoneOffset.UTC));
        MockHttpServletRequest pre = new MockHttpServletRequest("OPTIONS", "/api/v1/web/today");
        for (int i = 0; i < 5; i++) it.preHandle(pre, new MockHttpServletResponse(), new Object());
        assertThat(call(it, "1.1.1.1").getHeader("X-RateLimit-Remaining")).isEqualTo("0");
    }

    static class MutableClock extends Clock {
        Instant now;
        MutableClock(Instant now) { this.now = now; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
