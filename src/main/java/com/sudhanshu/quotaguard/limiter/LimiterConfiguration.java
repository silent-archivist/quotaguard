package com.sudhanshu.quotaguard.limiter;

import java.util.List;
import java.util.concurrent.TimeUnit;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(LimiterConfiguration.Settings.class)
class LimiterConfiguration {

	@ConfigurationProperties(prefix = "quotaguard", ignoreUnknownFields = false)
	record Settings(List<QuotaPolicy> policies) {
	}

	@Bean
	InMemoryRateLimiter rateLimiter(Settings settings) {
		long origin = System.nanoTime();
		return new InMemoryRateLimiter(settings.policies(),
				() -> TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - origin));
	}
}
