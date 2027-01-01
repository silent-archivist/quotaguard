package com.sudhanshu.quotaguard.limiter;

import java.util.Locale;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

@Component("coordination")
final class CoordinationHealth implements HealthIndicator, MeterBinder {

	private final RateLimiter limiter;

	CoordinationHealth(RateLimiter limiter) {
		this.limiter = limiter;
	}

	@Override
	public Health health() {
		// A probe must never acquire a permit or consume the circuit recovery attempt.
		if (limiter instanceof RedisRateLimiter redis && !redis.reachable()) {
			return Health.down().build();
		}
		return Health.up().build();
	}

	@Override
	public void bindTo(MeterRegistry registry) {
		if (limiter instanceof RedisRateLimiter redis) {
			for (var state : RedisCircuitBreaker.State.values()) {
				Gauge.builder("quotaguard.redis.circuit", redis, r -> r.circuitState() == state ? 1 : 0)
						.tag("state", state.name().toLowerCase(Locale.ROOT))
						.register(registry);
			}
		}
	}
}
