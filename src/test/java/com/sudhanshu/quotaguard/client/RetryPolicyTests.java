package com.sudhanshu.quotaguard.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RetryPolicyTests {

	private final RetryPolicy policy = new RetryPolicy(5, 2000, 100, 250);

	@Test
	void spreadsRetriesBeyondTheRequiredDelayAndCapsExponentialGrowth() {
		assertEquals(550, policy.delayAfter(1, 0, 500, bound -> 0).orElseThrow());
		assertEquals(600, policy.delayAfter(1, 0, 500, bound -> bound - 1).orElseThrow());
		assertEquals(200, policy.delayAfter(2, 0, 0, bound -> bound - 1).orElseThrow());
		assertEquals(250, policy.delayAfter(4, 0, 0, bound -> bound - 1).orElseThrow());
	}

	@Test
	void stopsAtEitherBudgetWithoutOverflow() {
		assertTrue(policy.delayAfter(5, 0, 0).isEmpty());
		assertTrue(policy.delayAfter(1, 1900, 50).isEmpty());
		assertTrue(policy.delayAfter(1, 2000, 0).isEmpty());
		assertTrue(policy.delayAfter(1, 0, Long.MAX_VALUE).isEmpty());
	}

	@Test
	void rejectsInvalidBudgets() {
		assertThrows(IllegalArgumentException.class, () -> new RetryPolicy(0, 500, 1, 2));
		assertThrows(IllegalArgumentException.class, () -> new RetryPolicy(3, 500, 10, 2));
		assertThrows(IllegalArgumentException.class, () -> policy.delayAfter(1, 0, -1));
	}
}
