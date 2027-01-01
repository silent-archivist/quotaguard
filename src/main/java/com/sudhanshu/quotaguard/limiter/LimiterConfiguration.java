package com.sudhanshu.quotaguard.limiter;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(LimiterConfiguration.Settings.class)
class LimiterConfiguration {

	enum Backend { MEMORY, REDIS }

	@ConfigurationProperties(prefix = "quotaguard", ignoreUnknownFields = false)
	record Settings(List<QuotaPolicy> policies, @DefaultValue("MEMORY") Backend backend,
			@DefaultValue("redis://localhost:6379") URI redisUri,
			@DefaultValue("500") int redisTimeoutMs) {
	}

	@Bean
	RateLimiter rateLimiter(Settings settings) throws IOException {
		if (settings.backend() == Backend.REDIS) {
			return new RedisRateLimiter(settings.policies(), settings.redisUri(), settings.redisTimeoutMs());
		}
		long origin = System.nanoTime();
		return new InMemoryRateLimiter(settings.policies(),
				() -> TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - origin));
	}
}
