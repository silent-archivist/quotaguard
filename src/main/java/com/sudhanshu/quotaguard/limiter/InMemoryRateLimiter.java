package com.sudhanshu.quotaguard.limiter;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;

public final class InMemoryRateLimiter implements RateLimiter {

	private final QuotaRegistry<Window> windows;
	private final LongSupplier clockMs;

	public InMemoryRateLimiter(List<QuotaPolicy> policies, LongSupplier clockMs) {
		this.clockMs = Objects.requireNonNull(clockMs);
		windows = new QuotaRegistry<>(policies, Window::new);
	}

	@Override
	public PermitDecision acquire(String key) {
		return windows.get(key).acquire(clockMs);
	}

	private static final class Window {

		private final QuotaPolicy policy;
		private final ArrayDeque<Long> grants = new ArrayDeque<>();

		private Window(QuotaPolicy policy) {
			this.policy = policy;
		}

		private synchronized PermitDecision acquire(LongSupplier clockMs) {
			// Sample under the lock so timestamps follow the order of decisions.
			long now = clockMs.getAsLong();
			while (!grants.isEmpty() && now - grants.getFirst() >= policy.windowMs()) {
				grants.removeFirst();
			}
			if (grants.size() == policy.limit()) {
				long oldestAge = now - grants.getFirst();
				return new PermitDecision(false, 0, policy.windowMs() - oldestAge);
			}
			grants.addLast(now);
			return new PermitDecision(true, policy.limit() - grants.size(), 0);
		}
	}
}
