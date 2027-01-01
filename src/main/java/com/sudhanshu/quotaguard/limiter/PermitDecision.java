package com.sudhanshu.quotaguard.limiter;

public record PermitDecision(boolean allowed, int remaining, long retryAfterMs) {
}
