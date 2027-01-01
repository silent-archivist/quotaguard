package com.sudhanshu.quotaguard.limiter;

public interface RateLimiter {
	PermitDecision acquire(String key);
}
