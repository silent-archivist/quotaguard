package com.sudhanshu.quotaguard.limiter;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.function.Function;

final class QuotaRegistry<T> {

	private final Map<String, T> entries;

	QuotaRegistry(List<QuotaPolicy> policies, Function<QuotaPolicy, T> factory) {
		if (policies == null || policies.isEmpty()) {
			throw new IllegalArgumentException("Configure at least one quota policy");
		}
		Map<String, T> configured = new HashMap<>();
		for (QuotaPolicy policy : policies) {
			if (configured.putIfAbsent(policy.key(), factory.apply(policy)) != null) {
				throw new IllegalArgumentException("Duplicate quota key: " + policy.key());
			}
		}
		entries = Map.copyOf(configured);
	}

	T get(String key) {
		if (key == null || key.isBlank()) {
			throw new IllegalArgumentException("Quota key must not be blank");
		}
		T entry = entries.get(key);
		if (entry == null) {
			throw new NoSuchElementException("Unknown quota key");
		}
		return entry;
	}
}
