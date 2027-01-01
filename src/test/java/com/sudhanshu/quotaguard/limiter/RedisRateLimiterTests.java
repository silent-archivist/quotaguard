package com.sudhanshu.quotaguard.limiter;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import redis.clients.jedis.RedisClient;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers(disabledWithoutDocker = true)
class RedisRateLimiterTests {

	@Container
	static final GenericContainer<?> redis = new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);

	// Long-window fixtures start with a known empty database. Only tests bypass the initial wait.
	private void initialize(URI uri, List<QuotaPolicy> policies) throws Exception {
		try (var limiter = new RedisRateLimiter(policies, uri, 1000, breaker());
				var observer = RedisClient.create(uri)) {
			for (var policy : policies) {
				assertThrows(CoordinationException.class, () -> limiter.acquire(policy.key()));
				observer.hset("quotaguard:guard:" + policy.key(), "ready", "0");
			}
		}
	}

	private RedisCircuitBreaker breaker() {
		return new RedisCircuitBreaker(3, 5000, () -> 0L);
	}

	private URI uri() {
		return URI.create("redis://" + redis.getHost() + ":" + redis.getMappedPort(6379));
	}

	@Test
	void replicasShareOneBudgetUnderContentionAndAfterRestart() throws Exception {
		var policies = List.of(new QuotaPolicy("shared", 3, 60000), new QuotaPolicy("other", 1, 60000));
		initialize(uri(), policies);
		try (var first = new RedisRateLimiter(policies, uri(), 1000, breaker());
				var second = new RedisRateLimiter(policies, uri(), 1000, breaker())) {
			int attempts = 20;
			var start = new CyclicBarrier(attempts);
			var pool = Executors.newFixedThreadPool(attempts);
			try {
				var results = new ArrayList<Future<PermitDecision>>();
				for (int i = 0; i < attempts; i++) {
					var replica = i % 2 == 0 ? first : second;
					results.add(pool.submit(() -> {
						start.await(5, TimeUnit.SECONDS);
						return replica.acquire("shared");
					}));
				}
				var remaining = new ArrayList<Integer>();
				for (var future : results) {
					var decision = future.get(10, TimeUnit.SECONDS);
					if (decision.allowed()) {
						remaining.add(decision.remaining());
					} else {
						assertTrue(decision.retryAfterMs() > 0 && decision.retryAfterMs() <= 60000);
					}
				}
				assertEquals(List.of(0, 1, 2), remaining.stream().sorted().toList());
			} finally {
				pool.shutdownNow();
			}
			assertTrue(first.acquire("other").allowed());
			assertFalse(second.acquire("other").allowed());
		}
		try (var restarted = new RedisRateLimiter(policies, uri(), 1000, breaker())) {
			assertFalse(restarted.acquire("shared").allowed());
		}
	}

	@Test
	void prunesExpiredGrantsWithoutResettingTheWholeWindow() throws Exception {
		var policies = List.of(new QuotaPolicy("rolling", 2, 60000));
		initialize(uri(), policies);
		try (var limiter = new RedisRateLimiter(policies, uri(), 1000, breaker());
				var observer = RedisClient.create(uri())) {
			String key = "quotaguard:grants:rolling";
			assertTrue(limiter.acquire("rolling").allowed());
			observer.zadd(key, 0, "expired");
			assertEquals(new PermitDecision(true, 0, 0), limiter.acquire("rolling"));
			assertFalse(limiter.acquire("rolling").allowed());
			assertNull(observer.zscore(key, "expired"));
		}
	}

	@Test
	void expiresIdleHistoryAndRestoresCapacity() throws Exception {
		var policies = List.of(new QuotaPolicy("idle", 1, 500));
		initialize(uri(), policies);
		try (var limiter = new RedisRateLimiter(policies, uri(), 1000, breaker());
				var observer = RedisClient.create(uri())) {
			assertTrue(limiter.acquire("idle").allowed());
			String key = "quotaguard:grants:idle";
			assertTrue(observer.pttl(key) > 0);
			await().atMost(Duration.ofSeconds(5)).until(() -> !observer.exists(key));
			assertTrue(limiter.acquire("idle").allowed());
		}
	}

	@Test
	void timesOutDuringRedisPauseAndRecoversWithoutResettingHistory() throws Exception {
		var policy = new QuotaPolicy("paused", 1, 60000);
		initialize(uri(), List.of(policy));
		var clock = new AtomicLong();
		var circuit = new RedisCircuitBreaker(1, 5000, clock::get);
		try (var limiter = new RedisRateLimiter(List.of(policy), uri(), 150, circuit)) {
			assertTrue(limiter.acquire("paused").allowed());
			var pause = redis.execInContainer("redis-cli", "CLIENT", "PAUSE", "1500", "ALL");
			assertEquals("OK", pause.getStdout().trim());
			assertThrows(CoordinationException.class, () -> limiter.acquire("paused"));

			// Wait for Redis independently. Never replay a timed-out acquisition.
			try (var observer = RedisClient.create(uri())) {
				assertEquals("PONG", observer.ping());
			}
			assertThrows(CoordinationException.class, () -> limiter.acquire("paused"));
			clock.set(5000);
			assertFalse(limiter.acquire("paused").allowed());
		}
	}

	@Test
	void sharesRecoveryAcrossReplicasAfterLostHistoryOrRedisRestart() throws Exception {
		var policies = List.of(new QuotaPolicy("loss", 2, 600));
		try (var first = new RedisRateLimiter(policies, uri(), 1000, breaker());
				var second = new RedisRateLimiter(policies, uri(), 1000, breaker());
				var observer = RedisClient.create(uri())) {
			assertThrows(CoordinationException.class, () -> first.acquire("loss"));
			assertThrows(CoordinationException.class, () -> second.acquire("loss"));
			awaitGrant(first);
			observer.del("quotaguard:grants:loss");
			assertThrows(CoordinationException.class, () -> second.acquire("loss"));
			assertThrows(CoordinationException.class, () -> first.acquire("loss"));
			awaitGrant(second);
			observer.del("quotaguard:guard:loss", "quotaguard:grants:loss");
			assertThrows(CoordinationException.class, () -> first.acquire("loss"));
			awaitGrant(second);
			observer.hset("quotaguard:guard:loss", "run", "previous-process");
			assertThrows(CoordinationException.class, () -> first.acquire("loss"));
			awaitGrant(first);
		}
	}

	private void awaitGrant(RateLimiter limiter) {
		await().atMost(Duration.ofSeconds(4)).ignoreException(CoordinationException.class)
				.until(() -> limiter.acquire("loss").allowed());
	}

	@Test
	void failsClosedOnStorageError() throws Exception {
		var policies = List.of(new QuotaPolicy("broken", 1, 1000));
		initialize(uri(), policies);
		try (var limiter = new RedisRateLimiter(policies, uri(), 1000, breaker());
				var observer = RedisClient.create(uri())) {
			observer.set("quotaguard:grants:broken", "wrong type");
			assertThrows(CoordinationException.class, () -> limiter.acquire("broken"));
		}
	}
}
