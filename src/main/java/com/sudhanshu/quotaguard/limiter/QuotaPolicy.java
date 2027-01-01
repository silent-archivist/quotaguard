package com.sudhanshu.quotaguard.limiter;

public record QuotaPolicy(String key, int limit, long windowMs) {

	public QuotaPolicy {
		if (key == null || key.isBlank()) {
			throw new IllegalArgumentException("Quota key must not be blank");
		}
		if (limit <= 0 || windowMs <= 0) {
			throw new IllegalArgumentException("Quota limit and windowMs must be positive");
		}
	}
}
