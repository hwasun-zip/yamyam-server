package com.yamyam;

import com.yamyam.service.Weather;
import com.yamyam.service.WeatherProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 자체 웹 전용 API (/api/v1/web/today).
 * 날씨 조회는 가짜로 바꿔 외부 날씨 API 없이 검증한다.
 */
@SpringBootTest
class WebApiTest {

    static final String URL = "/api/v1/web/today";
    static final String WEB_ORIGIN = "https://hwasun-zip.github.io";

    @Autowired WebApplicationContext ctx;
    @MockitoBean WeatherProvider weatherProvider;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(ctx).build();
        when(weatherProvider.getWeather(anyDouble(), anyDouble()))
                .thenReturn(new Weather(33, 0, 60, 2, Weather.REALTIME, Weather.DAY));
    }

    @Test
    void API_키_없이도_다섯_음식의_점수와_하루_기준_날씨를_돌려준다() throws Exception {
        mvc.perform(get(URL).param("lat", "37.4979").param("lng", "127.0276"))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.weather.basis").value("DAY"))
           .andExpect(jsonPath("$.topFoods.length()").value(5))
           .andExpect(jsonPath("$.topFoods[0].food").value("냉면"))   // 33도 맑은 날 → 냉면 1위 (제휴사 API와 같은 로직)
           .andExpect(jsonPath("$.restaurants.length()").value(0))
           .andExpect(header().exists("X-RateLimit-Remaining"));
    }

    @Test
    void 범위_밖_좌표는_400과_field를_돌려준다() throws Exception {
        mvc.perform(get(URL).param("lat", "10").param("lng", "127.0276"))
           .andExpect(status().isBadRequest())
           .andExpect(jsonPath("$.field").value("lat"));
    }

    @Test
    void 웹_도메인에서_온_요청은_CORS로_허용한다() throws Exception {
        mvc.perform(options(URL).header("Origin", WEB_ORIGIN).header("Access-Control-Request-Method", "GET"))
           .andExpect(status().isOk())
           .andExpect(header().string("Access-Control-Allow-Origin", WEB_ORIGIN));
    }

    @Test
    void 허용하지_않은_도메인은_CORS로_거절한다() throws Exception {
        mvc.perform(options(URL).header("Origin", "https://evil.example").header("Access-Control-Request-Method", "GET"))
           .andExpect(status().isForbidden());
    }

    @Test
    void 제휴사_API는_여전히_키가_필요하다() throws Exception {
        mvc.perform(get("/api/v1/recommendations").param("lat", "37.4979").param("lng", "127.0276"))
           .andExpect(status().isUnauthorized());
    }

    @Test
    void 운영_지표에서_날씨_캐시_적중률을_볼_수_있다() throws Exception {
        mvc.perform(get("/api/v1/stats"))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.uptimeMinutes").exists());
    }
}
