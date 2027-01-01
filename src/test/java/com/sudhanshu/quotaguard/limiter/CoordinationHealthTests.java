package com.sudhanshu.quotaguard.limiter;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Status;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CoordinationHealthTests {

	@Test
	void probesConnectivityWithoutTouchingQuotaAndReportsLiveState() {
		var redis = mock(RedisRateLimiter.class);
		var health = new CoordinationHealth(redis);
		when(redis.reachable()).thenReturn(false, true);
		assertEquals(Status.DOWN, health.health().getStatus());
		assertEquals(Status.UP, health.health().getStatus());
		verify(redis, never()).acquire(anyString());

		var meters = new SimpleMeterRegistry();
		try {
			health.bindTo(meters);
			for (var state : RedisCircuitBreaker.State.values()) {
				when(redis.circuitState()).thenReturn(state);
				var gauges = meters.get("quotaguard.redis.circuit").gauges();
				assertEquals(3, gauges.size());
				for (var gauge : gauges) {
					boolean active = state.name().equalsIgnoreCase(gauge.getId().getTag("state"));
					assertEquals(active ? 1 : 0, gauge.value());
				}
			}
		} finally {
			meters.close();
		}
	}
}
