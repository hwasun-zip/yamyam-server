package com.yamyam.service;

import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Objects;

@Component
public class WeatherProvider {

    static final String BASE = "https://api.open-meteo.com/v1/forecast";

    private final RestClient client = RestClient.create();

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
                    .uri(BASE + common + "&hourly=temperature_2m,precipitation,relative_humidity_2m,wind_speed_10m&forecast_days=1")
                    .retrieve().body(HourlyResponse.class).hourly();
            Weather day = aggregateDay(h);
            System.out.println("[날씨 API 실제 호출] 하루 예보 lat=" + lat + ", lng=" + lng);  // 캐시 미스일 때만 찍힘
            return day;
        } catch (Exception e) {
            System.out.println("하루 예보 조회 실패, 지금 날씨로 재시도: " + e.getMessage());
        }
        try {
            Current c = client.get()
                    .uri(BASE + common + "&current=temperature_2m,precipitation,relative_humidity_2m,wind_speed_10m")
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
        List<Double> t = clean(h.temperature_2m()), p = clean(h.precipitation()),
                     hu = clean(h.relative_humidity_2m()), w = clean(h.wind_speed_10m());
        if (t.isEmpty() || hu.isEmpty() || w.isEmpty()) throw new IllegalStateException("시간별 예보가 비어 있음");
        return new Weather(avg(t), p.stream().mapToDouble(Double::doubleValue).sum(), avg(hu), avg(w),
                Weather.REALTIME, Weather.DAY);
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
}
