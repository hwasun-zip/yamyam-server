package com.yamyam.service;

/**
 * 추천에 쓴 날씨.
 * source: REALTIME(실시간 조회) / FALLBACK(날씨 API 장애로 기본값 사용) / REQUEST(요청에 직접 넣은 값)
 * 제휴사가 기본값으로 만든 추천인지 구분할 수 있게 한다. (docs/api-spec.md 6.4)
 *
 * basis: 날씨 값을 무엇으로 계산했는지.
 *   DAY  오늘 시간별 예보를 하루 평균(기온, 습도, 풍속)과 하루 합계(강수량)로 묶은 값.
 *        모델이 일 단위 날씨로 학습되어 기본은 이 값을 쓴다.
 *   NEXT24  Open-Meteo가 막혀 예비 API(MET Norway)의 앞으로 24시간 예보를 하루 값으로 묶은 값.
 *   NOW  하루 예보를 받지 못해 지금 이 순간의 날씨로 대신한 값.
 *   그 밖에는 source와 같다 (REQUEST, FALLBACK).
 */
public record Weather(double temp, double precip, double humidity, double wind, String source, String basis) {
    public static final String REALTIME = "REALTIME";
    public static final String FALLBACK = "FALLBACK";
    public static final String REQUEST = "REQUEST";

    public static final String DAY = "DAY";
    public static final String NEXT24 = "NEXT24";
    public static final String NOW = "NOW";

    /** 요청에 넣은 값이나 기본값처럼 basis가 source와 같은 경우. */
    public Weather(double temp, double precip, double humidity, double wind, String source) {
        this(temp, precip, humidity, wind, source, source);
    }
}
