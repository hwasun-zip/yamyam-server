package com.yamyam.config;

import com.yamyam.web.PartnerApiKeyInterceptor;
import com.yamyam.web.WebClientRateLimiter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 경로별 보호 방식.
 * - 제휴사 추천 API: API 키 (서버끼리 호출하므로 키를 숨길 수 있다)
 * - 자체 웹 전용 API: 키 대신 호출 제한 + 허용 도메인(CORS) (브라우저라 키를 숨길 수 없다)
 * - 쿠폰 API: 제휴사에 열지 않는 자체 채널 전용이라 사용자 본인확인으로 따로 보호한다. (docs/api-spec.md 1장)
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final PartnerApiKeyInterceptor partnerApiKeyInterceptor;
    private final WebClientRateLimiter webClientRateLimiter;
    private final String[] allowedOrigins;

    public WebConfig(PartnerApiKeyInterceptor p, WebClientRateLimiter w,
                     @Value("${yamyam.web.allowed-origins}") String[] allowedOrigins) {
        this.partnerApiKeyInterceptor = p; this.webClientRateLimiter = w; this.allowedOrigins = allowedOrigins;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(partnerApiKeyInterceptor).addPathPatterns("/api/v1/recommendations");
        registry.addInterceptor(webClientRateLimiter).addPathPatterns("/api/v1/web/**");
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/v1/web/**")
                .allowedOrigins(allowedOrigins)
                .allowedMethods("GET")
                .exposedHeaders("X-RateLimit-Limit", "X-RateLimit-Remaining", "Retry-After")
                .maxAge(3600);
    }
}
