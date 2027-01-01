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
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(LimiterConfiguration.Settings.class)
class LimiterConfiguration {

	enum Backend { MEMORY, REDIS }

	@ConfigurationProperties(prefix = "quotaguard", ignoreUnknownFields = false)
	record Settings(List<QuotaPolicy> policies, @DefaultValue("MEMORY") Backend backend,
			@DefaultValue("redis://localhost:6379") URI redisUri,
			@DefaultValue("500") int redisTimeoutMs,
			@DefaultValue("3") int redisFailureThreshold,
			@DefaultValue("5000") int redisCooldownMs) {
	}

	@Bean
	RateLimiter rateLimiter(Settings settings, Environment environment) throws IOException {
		if (environment.matchesProfiles("prod")) {
			if (settings.backend() != Backend.REDIS || settings.redisUri().getHost() == null) {
				throw new IllegalArgumentException("Production requires Redis with an explicit host");
			}
			if (settings.policies() == null || settings.policies().stream()
					.anyMatch(policy -> !policy.key().matches("[A-Za-z0-9._-]+"))) {
				throw new IllegalArgumentException("Production quota keys must be scope-safe identifiers");
			}
		}
		if (settings.backend() == Backend.REDIS) {
			var breaker = new RedisCircuitBreaker(settings.redisFailureThreshold(), settings.redisCooldownMs(),
					() -> TimeUnit.NANOSECONDS.toMillis(System.nanoTime()));
			return new RedisRateLimiter(settings.policies(), settings.redisUri(), settings.redisTimeoutMs(), breaker);
		}
		long origin = System.nanoTime();
		return new InMemoryRateLimiter(settings.policies(),
				() -> TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - origin));
	}
}
