package com.yamyam.web;

import com.yamyam.service.RecommendationService;
import com.yamyam.service.RecommendationService.RecommendationResponse;
import com.yamyam.service.Weather;
import com.yamyam.service.WeatherProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 자체 웹(yamyam-web) 전용 추천 API.
 *
 * 제휴사 API(/api/v1/recommendations)와 같은 추천 로직을 쓰되, 브라우저에서 부르므로 API 키 대신
 * 호출 제한(WebClientRateLimiter)과 허용 도메인(CORS)으로 보호한다.
 * 웹은 오늘 날씨와 다섯 음식의 점수만 받고, 음식점 목록은 화면에서 음식을 고를 때마다 바로 바뀌어야 해서 웹이 직접 그린다.
 *
 * 개인정보는 남기지 않는다. 로그에는 약 1km 격자로 반올림한 좌표, 날씨 기준, 처리 시간만 찍는다.
 */
@RestController
@RequestMapping("/api/v1/web")
public class WebRecommendationController {

    private final RecommendationService service;
    private final WeatherProvider weatherProvider;

    public WebRecommendationController(RecommendationService s, WeatherProvider w) {
        this.service = s; this.weatherProvider = w;
    }

    @GetMapping("/today")
    public RecommendationResponse today(@RequestParam double lat, @RequestParam double lng) {
        range("lat", lat, 33.0, 39.0);
        range("lng", lng, 124.0, 132.0);

        long start = System.nanoTime();
        Weather weather = weatherProvider.getWeather(lat, lng);
        RecommendationResponse r = service.recommend(lat, lng, weather, 0.1, 0, 5);  // 음식 점수만 (음식점 0곳)
        long ms = (System.nanoTime() - start) / 1_000_000;
        System.out.printf("[web] grid=%.2f,%.2f basis=%s ms=%d%n", lat, lng, weather.basis(), ms);
        return r;
    }

    private static void range(String field, double v, double min, double max) {
        if (Double.isNaN(v) || v < min || v > max) {
            throw ApiException.invalid(field, field + "는 " + (long) min + " ~ " + (long) max + " 범위여야 합니다");
        }
    }
}
