package com.sudhanshu.quotaguard.limiter;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class InMemoryRateLimiterTests {

	private final AtomicLong now = new AtomicLong();
	private final QuotaPolicy policy = new QuotaPolicy("A", 3, 1000);
	private final InMemoryRateLimiter limiter = new InMemoryRateLimiter(
			List.of(policy, new QuotaPolicy("B", 1, 500)), now::get);

	@Test
	void countsSimultaneousGrantsAndExpiresThemTogether() {
		for (int remaining = 2; remaining >= 0; remaining--) {
			assertEquals(new PermitDecision(true, remaining, 0), limiter.acquire("A"));
		}
		assertEquals(new PermitDecision(false, 0, 1000), limiter.acquire("A"));
		now.set(1000);
		assertEquals(new PermitDecision(true, 2, 0), limiter.acquire("A"));
	}

	@Test
	void expiresOnlyGrantsAtLeastOneWindowOld() {
		limiter.acquire("A");
		now.set(200);
		limiter.acquire("A");
		now.set(500);
		limiter.acquire("A");
		now.set(999);
		assertEquals(new PermitDecision(false, 0, 1), limiter.acquire("A"));
		now.set(1000);
		assertEquals(new PermitDecision(true, 0, 0), limiter.acquire("A"));
		assertEquals(new PermitDecision(false, 0, 200), limiter.acquire("A"));
		now.set(1200);
		assertEquals(new PermitDecision(true, 0, 0), limiter.acquire("A"));
	}

	@Test
	void isolatesKeysAndRejectsInvalidRequestsWithoutSpendingCapacity() {
		assertThrows(IllegalArgumentException.class, () -> limiter.acquire(null));
		assertThrows(IllegalArgumentException.class, () -> limiter.acquire(" "));
		assertThrows(NoSuchElementException.class, () -> limiter.acquire("a"));
		assertTrue(limiter.acquire("B").allowed());
		assertEquals(new PermitDecision(false, 0, 500), limiter.acquire("B"));
		assertEquals(new PermitDecision(true, 2, 0), limiter.acquire("A"));
	}

	@Test
	void rejectsInvalidAndDuplicatePolicies() {
		assertThrows(IllegalArgumentException.class, () -> new QuotaPolicy(" ", 1, 1));
		assertThrows(IllegalArgumentException.class, () -> new QuotaPolicy("A", 0, 1));
		assertThrows(IllegalArgumentException.class, () -> new QuotaPolicy("A", 1, -1));
		assertThrows(IllegalArgumentException.class, () -> new InMemoryRateLimiter(List.of(), now::get));
		assertThrows(IllegalArgumentException.class,
				() -> new InMemoryRateLimiter(List.of(policy, policy), now::get));
	}

	@Test
	void grantsExactlyThreeOfTwentyConcurrentAttempts() throws Exception {
		int attempts = 20;
		var start = new CyclicBarrier(attempts);
		var pool = Executors.newFixedThreadPool(attempts);
		try {
			var results = new ArrayList<Future<PermitDecision>>();
			for (int i = 0; i < attempts; i++) {
				results.add(pool.submit(() -> {
					start.await(5, TimeUnit.SECONDS);
					return limiter.acquire("A");
				}));
			}
			int granted = 0;
			for (var result : results) {
				PermitDecision decision = result.get(10, TimeUnit.SECONDS);
				if (decision.allowed()) {
					granted++;
				} else {
					assertEquals(1000, decision.retryAfterMs());
				}
			}
			assertEquals(3, granted);
		} finally {
			pool.shutdownNow();
		}
	}
}
