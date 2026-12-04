package com.yamyam.service;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/** 시간별 예보를 모델 학습 기준(일 단위)으로 묶는 계산. 웹(yamyam-web)의 loadToday와 같은 규칙이다. */
class WeatherDayAggregationTest {

    @Test
    void 기온_습도_풍속은_평균_강수량은_합계로_묶는다() {
        Weather w = WeatherProvider.aggregateDay(new WeatherProvider.Hourly(
                List.of(10.0, 20.0, 30.0), List.of(0.0, 2.5, 1.5), List.of(40.0, 60.0, 80.0), List.of(1.0, 2.0, 3.0)));
        assertThat(w.temp()).isCloseTo(20.0, within(1e-9));
        assertThat(w.precip()).isCloseTo(4.0, within(1e-9));
        assertThat(w.humidity()).isCloseTo(60.0, within(1e-9));
        assertThat(w.wind()).isCloseTo(2.0, within(1e-9));
        assertThat(w.source()).isEqualTo(Weather.REALTIME);
        assertThat(w.basis()).isEqualTo(Weather.DAY);
    }

    @Test
    void 빈_값은_건너뛰고_계산한다() {
        Weather w = WeatherProvider.aggregateDay(new WeatherProvider.Hourly(
                Arrays.asList(10.0, null, 30.0), Arrays.asList(null, 1.0), List.of(50.0), List.of(2.0)));
        assertThat(w.temp()).isCloseTo(20.0, within(1e-9));
        assertThat(w.precip()).isCloseTo(1.0, within(1e-9));
    }

    @Test
    void 기온이_비어_있으면_실패로_보고_지금_날씨로_넘어가게_한다() {
        assertThatThrownBy(() -> WeatherProvider.aggregateDay(new WeatherProvider.Hourly(
                List.of(), List.of(), List.of(50.0), List.of(2.0)))).isInstanceOf(IllegalStateException.class);
    }
}
