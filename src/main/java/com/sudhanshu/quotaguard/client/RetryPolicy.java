package com.sudhanshu.quotaguard.client;

import java.util.OptionalLong;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongUnaryOperator;

/** Per logical request. Attempt one includes the initial permit acquisition. */
public record RetryPolicy(int maxAttempts, long budgetMs, int initialBackoffMs, int maxBackoffMs) {

	public RetryPolicy {
		if (maxAttempts < 1 || budgetMs < 1 || initialBackoffMs < 1 || maxBackoffMs < initialBackoffMs) {
			throw new IllegalArgumentException("Invalid retry budget or backoff range");
		}
	}

	public OptionalLong delayAfter(int attempt, long elapsedMs, long minimumMs) {
		return delayAfter(attempt, elapsedMs, minimumMs, bound -> ThreadLocalRandom.current().nextLong(bound));
	}

	OptionalLong delayAfter(int attempt, long elapsedMs, long minimumMs, LongUnaryOperator random) {
		if (attempt < 1 || elapsedMs < 0 || minimumMs < 0) {
			throw new IllegalArgumentException("Invalid attempt, elapsed time or minimum delay");
		}
		long remaining = budgetMs - elapsedMs;
		if (attempt >= maxAttempts || minimumMs >= remaining) {
			return OptionalLong.empty();
		}
		long ceiling = Math.min(maxBackoffMs, (long) initialBackoffMs << Math.min(attempt - 1, 31));
		long floor = Math.max(1, ceiling / 2);
		long backoff = floor + random.applyAsLong(ceiling - floor + 1);
		// Add jitter after the mandatory delay so callers do not all wake at expiry.
		return backoff >= remaining - minimumMs ? OptionalLong.empty() : OptionalLong.of(minimumMs + backoff);
	}
}
