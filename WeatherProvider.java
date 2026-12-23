package com.yamyam.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * 오늘 날씨 조회. 앞 단계가 실패하면 다음 단계로 넘어간다.
 *  1) Open-Meteo 하루 예보
 *  2) MET Norway 앞으로 24시간 예보: Open-Meteo가 막혔을 때 쓰는 예비 API
 *  3) Open-Meteo 지금 날씨
 *  4) 기본값 (20도, 비 없음)
 *
 * 2)를 넣은 이유: 배포 서버에서 Open-Meteo가 429(Daily API request limit exceeded)를 돌려주는 일이 있었다.
 * 무료 한도는 IP별로 세는데 무료 서버는 나가는 IP를 다른 서비스와 함께 써서, 우리 호출이 적어도 막힐 수 있다.
 * MET Norway는 API 키가 없고, User-Agent에 연락 가능한 주소를 넣는 것이 조건이다. (데이터: CC BY 4.0)
 */
@Component
public class WeatherProvider {

    // 웹은 4초 안에 답이 없으면 브라우저 계산으로 넘어간다. 한 곳이 느려도 다음 단계로 갈 수 있게 짧게 끊는다
    private static final Duration TIMEOUT = Duration.ofSeconds(2);
    private static final String USER_AGENT = "yamyam-server/1.0 github.com/hwasun-zip/yamyam-server";
    private static final int DAY_HOURS = 24;

    private final RestClient client;
    private final String openMeteoUrl;
    private final String metNorwayUrl;

    public WeatherProvider(
            @Value("${yamyam.weather.open-meteo-url:https://api.open-meteo.com/v1/forecast}") String openMeteoUrl,
            @Value("${yamyam.weather.met-norway-url:https://api.met.no/weatherapi/locationforecast/2.0/compact}") String metNorwayUrl) {
        this.openMeteoUrl = openMeteoUrl;
        this.metNorwayUrl = metNorwayUrl;
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(TIMEOUT);
        f.setReadTimeout(TIMEOUT);
        this.client = RestClient.builder().requestFactory(f).defaultHeader("User-Agent", USER_AGENT).build();
    }

    // 좌표를 약 1km 격자로 반올림한 값을 캐시 키로 사용 → 근처 좌표는 같은 캐시 재사용
    // 날씨 API 장애로 만든 기본값은 캐시하지 않는다 → 장애가 풀리면 다음 요청부터 바로 실시간 날씨로 복구
    @Cacheable(value = "weather",
            key = "T(java.lang.Math).round(#lat*100)/100.0 + ',' + T(java.lang.Math).round(#lng*100)/100.0",
            unless = "#result.source() == 'FALLBACK'")
    public Weather getWeather(double lat, double lng) {
        // 모델은 '하루 평균 기온, 하루 강수량 합계' 같은 일 단위 날씨로 학습했다.
        // 그래서 지금 이 순간 날씨보다 오늘 시간별 예보를 하루 값으로 묶은 값이 학습 조건에 맞다. (웹과 같은 기준)
        // RestClient가 주소를 한 번 더 인코딩하므로 '/'를 미리 %2F로 바꾸지 않는다 (바꾸면 %252F가 되어 400 Invalid timezone)
        String common = "?latitude=" + lat + "&longitude=" + lng + "&wind_speed_unit=ms&timezone=Asia/Seoul";
        try {
            Hourly h = client.get()
                    .uri(openMeteoUrl + common + "&hourly=temperature_2m,precipitation,relative_humidity_2m,wind_speed_10m&forecast_days=1")
                    .retrieve().body(HourlyResponse.class).hourly();
            Weather day = aggregateDay(h);
            System.out.println("[날씨 API 실제 호출] 하루 예보 lat=" + lat + ", lng=" + lng);  // 캐시 미스일 때만 찍힘
            return day;
        } catch (Exception e) {
            System.out.println("하루 예보 조회 실패, 예비 날씨 API로 재시도: " + e.getMessage());
        }
        try {
            // MET Norway는 좌표를 소수점 4자리까지만 받는다 (5자리 이상이면 403)
            String at = String.format(Locale.ROOT, "?lat=%.4f&lon=%.4f", lat, lng);
            Weather next = aggregateNext24(client.get().uri(metNorwayUrl + at).retrieve().body(MetResponse.class));
            System.out.println("[날씨 API 실제 호출] 예비 API(MET Norway) 24시간 예보 lat=" + lat + ", lng=" + lng);
            return next;
        } catch (Exception e) {
            System.out.println("예비 날씨 API 조회 실패, 지금 날씨로 재시도: " + e.getMessage());
        }
        try {
            Current c = client.get()
                    .uri(openMeteoUrl + common + "&current=temperature_2m,precipitation,relative_humidity_2m,wind_speed_10m")
                    .retrieve().body(CurrentResponse.class).current();
            System.out.println("[날씨 API 실제 호출] 지금 날씨 lat=" + lat + ", lng=" + lng);
            return new Weather(c.temperature_2m(), c.precipitation(),
                    c.relative_humidity_2m(), c.wind_speed_10m(), Weather.REALTIME, Weather.NOW);
        } catch (Exception e) {
            System.out.println("날씨 조회 실패, 기본값 사용: " + e.getMessage());
            return new Weather(20, 0, 60, 2, Weather.FALLBACK);
        }
    }

    /** 시간별 예보를 하루 평균(기온, 습도, 풍속)과 하루 합계(강수량)로 묶는다. 빈 값(null)은 건너뛴다. */
    static Weather aggregateDay(Hourly h) {
        return aggregate(h, Weather.DAY);
    }

    /**
     * MET Norway 예보에서 앞으로 24시간을 하루 값으로 묶는다.
     * 이 API는 지난 시간을 주지 않아 '오늘 하루'를 만들 수 없다. 대신 24시간을 채워 하루 평균, 하루 합계라는 학습 기준을 지킨다.
     * 먼 미래는 6시간 간격이라 1시간 강수량(next_1_hours)이 있는 시각만 쓴다.
     */
    static Weather aggregateNext24(MetResponse r) {
        List<MetData> hours = r.properties().timeseries().stream()
                .map(MetStep::data).filter(d -> d.next_1_hours() != null).limit(DAY_HOURS).toList();
        if (hours.size() < DAY_HOURS) throw new IllegalStateException("24시간 예보가 모자람: " + hours.size() + "시간");
        return aggregate(new Hourly(
                hours.stream().map(d -> d.instant().details().air_temperature()).toList(),
                hours.stream().map(d -> d.next_1_hours().details().precipitation_amount()).toList(),
                hours.stream().map(d -> d.instant().details().relative_humidity()).toList(),
                hours.stream().map(d -> d.instant().details().wind_speed()).toList()), Weather.NEXT24);
    }

    private static Weather aggregate(Hourly h, String basis) {
        List<Double> t = clean(h.temperature_2m()), p = clean(h.precipitation()),
                     hu = clean(h.relative_humidity_2m()), w = clean(h.wind_speed_10m());
        if (t.isEmpty() || hu.isEmpty() || w.isEmpty()) throw new IllegalStateException("시간별 예보가 비어 있음");
        return new Weather(avg(t), p.stream().mapToDouble(Double::doubleValue).sum(), avg(hu), avg(w),
                Weather.REALTIME, basis);
    }

    private static List<Double> clean(List<Double> v) {
        return v == null ? List.of() : v.stream().filter(Objects::nonNull).filter(d -> !d.isNaN()).toList();
    }
    private static double avg(List<Double> v) { return v.stream().mapToDouble(Double::doubleValue).average().orElse(0); }

    public record HourlyResponse(Hourly hourly) {}
    public record Hourly(List<Double> temperature_2m, List<Double> precipitation,
                         List<Double> relative_humidity_2m, List<Double> wind_speed_10m) {}
    public record CurrentResponse(Current current) {}
    public record Current(double temperature_2m, double precipitation,
                          double relative_humidity_2m, double wind_speed_10m) {}

    // MET Norway Locationforecast 2.0 응답 중 쓰는 값만
    public record MetResponse(MetProperties properties) {}
    public record MetProperties(List<MetStep> timeseries) {}
    public record MetStep(String time, MetData data) {}
    public record MetData(MetInstant instant, MetNext next_1_hours) {}
    public record MetInstant(MetInstantDetails details) {}
    public record MetInstantDetails(Double air_temperature, Double relative_humidity, Double wind_speed) {}
    public record MetNext(MetNextDetails details) {}
    public record MetNextDetails(Double precipitation_amount) {}
}
