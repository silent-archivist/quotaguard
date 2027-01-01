package com.sudhanshu.quotaguard.limiter;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import redis.clients.jedis.exceptions.JedisConnectionException;
import redis.clients.jedis.exceptions.JedisDataException;

import static org.junit.jupiter.api.Assertions.*;

class RedisCircuitBreakerTests {

	private final AtomicLong now = new AtomicLong();
	private final RedisCircuitBreaker breaker = new RedisCircuitBreaker(2, 100, now::get);
	private final PermitDecision denial = new PermitDecision(false, 0, 42);

	private void disconnect() {
		assertThrows(JedisConnectionException.class, () -> breaker.execute(() -> {
			throw new JedisConnectionException("offline");
		}));
	}

	private void assertBlocked() {
		assertThrows(CoordinationException.class, () -> breaker.execute(() -> fail("Redis was called")));
	}

	@Test
	void onlyConsecutiveConnectionFailuresOpenTheCircuit() {
		disconnect();
		assertEquals(denial, breaker.execute(() -> denial));
		disconnect();
		assertThrows(JedisDataException.class, () -> breaker.execute(() -> {
			throw new JedisDataException("wrong type");
		}));
		disconnect();
		disconnect();
		now.set(99);
		assertBlocked();
		now.set(100);
		disconnect();
		now.set(199);
		assertBlocked();
		now.set(200);
		assertEquals(denial, breaker.execute(() -> denial));
		assertEquals(denial, breaker.execute(() -> denial));
	}

	@Test
	void onlyOneProbeRunsAndLateSuccessCannotResetTheCircuit() throws Exception {
		var started = new CompletableFuture<Void>();
		var complete = new CompletableFuture<PermitDecision>();
		var slow = CompletableFuture.supplyAsync(() -> breaker.execute(() -> {
			started.complete(null);
			return complete.orTimeout(5, TimeUnit.SECONDS).join();
		}));
		started.get(5, TimeUnit.SECONDS);
		disconnect();
		disconnect();
		complete.complete(denial);
		assertEquals(denial, slow.get(5, TimeUnit.SECONDS));
		assertBlocked();
		now.set(100);
		breaker.execute(() -> {
			assertBlocked();
			return denial;
		});
		assertEquals(denial, breaker.execute(() -> denial));
	}

	@Test
	void rejectsInvalidSettings() {
		assertThrows(IllegalArgumentException.class, () -> new RedisCircuitBreaker(0, 100, now::get));
		assertThrows(IllegalArgumentException.class, () -> new RedisCircuitBreaker(1, 0, now::get));
	}
}
