package com.sudhanshu.quotaguard.limiter;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.function.LongSupplier;

public final class InMemoryRateLimiter {

	private final Map<String, Window> windows;
	private final LongSupplier clockMs;

	public InMemoryRateLimiter(List<QuotaPolicy> policies, LongSupplier clockMs) {
		this.clockMs = Objects.requireNonNull(clockMs);
		if (policies == null || policies.isEmpty()) {
			throw new IllegalArgumentException("Configure at least one quota policy");
		}
		Map<String, Window> configured = new HashMap<>();
		for (QuotaPolicy policy : policies) {
			if (configured.putIfAbsent(policy.key(), new Window(policy)) != null) {
				throw new IllegalArgumentException("Duplicate quota key: " + policy.key());
			}
		}
		windows = Map.copyOf(configured);
	}

	public PermitDecision acquire(String key) {
		if (key == null || key.isBlank()) {
			throw new IllegalArgumentException("Quota key must not be blank");
		}
		Window window = windows.get(key);
		if (window == null) {
			throw new NoSuchElementException("Unknown quota key");
		}
		return window.acquire(clockMs);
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
