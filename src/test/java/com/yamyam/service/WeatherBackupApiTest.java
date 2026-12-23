package com.yamyam.service;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** 배포 서버에서 겪은 429(하루 한도 초과)를 가짜 서버로 재현해, 예비 API로 넘어가는지 확인한다. */
class WeatherBackupApiTest {

    private static final String LIMIT = "{\"error\":true,\"reason\":\"Daily API request limit exceeded. Please try again tomorrow.\"}";

    private HttpServer server;
    private WeatherProvider provider;
    private volatile int openStatus, metStatus;
    private volatile String openBody, metBody;
    private final List<String> metRequests = new CopyOnWriteArrayList<>();
    private volatile String metUserAgent;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/open", x -> reply(x, openStatus, openBody));
        server.createContext("/met", x -> {
            metRequests.add(x.getRequestURI().getQuery());
            metUserAgent = x.getRequestHeaders().getFirst("User-Agent");
            reply(x, metStatus, metBody);
        });
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        provider = new WeatherProvider(base + "/open", base + "/met");
        openStatus = 429; openBody = LIMIT;
        metStatus = 200; metBody = met(30);
    }

    @AfterEach
    void stop() { server.stop(0); }

    @Test
    void 하루_한도를_넘으면_예비_API의_24시간_예보로_계산한다() {
        Weather w = provider.getWeather(37.49791234, 127.02761234);
        assertThat(w.source()).isEqualTo(Weather.REALTIME);
        assertThat(w.basis()).isEqualTo(Weather.NEXT24);
        assertThat(w.temp()).isCloseTo(11.5, within(1e-9));     // 0~23도 평균. 25번째 시각부터는 쓰지 않는다
        assertThat(w.precip()).isCloseTo(12.0, within(1e-9));   // 0.5mm x 24시간 합계
        assertThat(w.humidity()).isCloseTo(80.0, within(1e-9));
        assertThat(w.wind()).isCloseTo(2.0, within(1e-9));
    }

    @Test
    void 예비_API_이용_조건을_지킨다() {
        provider.getWeather(37.49791234, 127.02761234);
        assertThat(metRequests).containsExactly("lat=37.4979&lon=127.0276");   // 소수점 4자리까지
        assertThat(metUserAgent).contains("yamyam-server").contains("github.com/hwasun-zip");
    }

    @Test
    void 기존_API가_되면_예비_API를_부르지_않는다() {
        openStatus = 200;
        openBody = "{\"hourly\":{\"temperature_2m\":[1,3],\"precipitation\":[0,1],\"relative_humidity_2m\":[50,70],\"wind_speed_10m\":[1,3]}}";
        assertThat(provider.getWeather(37.5, 127.0).basis()).isEqualTo(Weather.DAY);
        assertThat(metRequests).isEmpty();
    }

    @Test
    void 둘_다_막히면_기본값을_쓰고_표시한다() {
        metStatus = 403; metBody = "{}";
        assertThat(provider.getWeather(37.5, 127.0).source()).isEqualTo(Weather.FALLBACK);
    }

    @Test
    void 예보가_24시간보다_짧으면_쓰지_않는다() {
        metBody = met(10);
        assertThat(provider.getWeather(37.5, 127.0).source()).isEqualTo(Weather.FALLBACK);
    }

    /** 기온이 0도부터 1도씩 오르는 시간별 예보. 끝에 1시간 강수량이 없는 6시간 간격 예보를 하나 붙인다. */
    private static String met(int hours) {
        StringBuilder b = new StringBuilder("{\"type\":\"Feature\",\"properties\":{\"meta\":{},\"timeseries\":[");
        for (int i = 0; i < hours; i++) b.append(step(i, true)).append(',');
        return b.append(step(99, false)).append("]}}").toString();
    }

    private static String step(int temp, boolean hourly) {
        return "{\"time\":\"t\",\"data\":{\"instant\":{\"details\":{\"air_temperature\":" + temp
                + ",\"relative_humidity\":80.0,\"wind_speed\":2.0,\"cloud_area_fraction\":1.0}}"
                + (hourly ? ",\"next_1_hours\":{\"summary\":{\"symbol_code\":\"rain\"},\"details\":{\"precipitation_amount\":0.5}}" : "")
                + ",\"next_6_hours\":{\"details\":{\"precipitation_amount\":3.0}}}}";
    }

    private static void reply(com.sun.net.httpserver.HttpExchange x, int status, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().add("Content-Type", "application/json");
        x.sendResponseHeaders(status, b.length);
        x.getResponseBody().write(b);
        x.close();
    }
}
