package com.sudhanshu.quotaguard.limiter;

import java.util.function.LongSupplier;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import redis.clients.jedis.exceptions.JedisConnectionException;

final class RedisCircuitBreaker {

	private static final Logger log = LoggerFactory.getLogger(RedisCircuitBreaker.class);

	enum State { CLOSED, OPEN, HALF_OPEN }

	private final int threshold;
	private final int cooldownMs;
	private final LongSupplier clockMs;
	private State state = State.CLOSED;
	private int failures;
	private long openedAt;
	private long generation;

	RedisCircuitBreaker(int threshold, int cooldownMs, LongSupplier clockMs) {
		if (threshold <= 0 || cooldownMs <= 0) {
			throw new IllegalArgumentException("Redis failure threshold and cooldown must be positive");
		}
		this.threshold = threshold;
		this.cooldownMs = cooldownMs;
		this.clockMs = clockMs;
	}

	PermitDecision execute(Supplier<PermitDecision> acquisition) {
		long ticket = admit();
		// Never hold the state lock during network I/O.
		try {
			PermitDecision decision = acquisition.get();
			complete(ticket, true);
			return decision;
		} catch (RuntimeException e) {
			// A key-specific Lua error should not disable healthy quotas.
			complete(ticket, !(e instanceof JedisConnectionException));
			throw e;
		}
	}

	synchronized State state() {
		return state;
	}

	private void transition(State next) {
		if (state != next) {
			log.atInfo().addKeyValue("previous", state).addKeyValue("current", next)
					.log("Redis circuit changed");
			state = next;
		}
	}

	private synchronized long admit() {
		if (state == State.OPEN && clockMs.getAsLong() - openedAt >= cooldownMs) {
			transition(State.HALF_OPEN);
		} else if (state != State.CLOSED) {
			throw new CoordinationException(null);
		}
		return generation;
	}

	private synchronized void complete(long ticket, boolean connected) {
		// A slow call from before the outage cannot close a newer circuit.
		if (ticket != generation) {
			return;
		}
		if (connected) {
			failures = 0;
			transition(State.CLOSED);
		} else if (state == State.HALF_OPEN || ++failures >= threshold) {
			transition(State.OPEN);
			openedAt = clockMs.getAsLong();
			generation++;
		}
	}
}
