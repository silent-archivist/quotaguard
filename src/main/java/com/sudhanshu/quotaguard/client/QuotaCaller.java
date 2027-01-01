package com.sudhanshu.quotaguard.client;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

import com.sudhanshu.quotaguard.limiter.PermitDecision;

/** Blocking caller-side helper. Both callbacks must enforce their own transport deadlines. */
public final class QuotaCaller {

	@FunctionalInterface
	public interface Call<T> {
		T run(long remainingMs) throws IOException, InterruptedException;
	}

	@FunctionalInterface
	interface Sleeper {
		void sleep(long ms) throws InterruptedException;
	}

	private final RetryPolicy policy;
	private final LongSupplier ticks;
	private final Clock clock;
	private final Sleeper sleeper;

	public QuotaCaller(RetryPolicy policy) {
		this(policy, () -> TimeUnit.NANOSECONDS.toMillis(System.nanoTime()), Clock.systemUTC(), Thread::sleep);
	}

	QuotaCaller(RetryPolicy policy, LongSupplier ticks, Clock clock, Sleeper sleeper) {
		this.policy = policy;
		this.ticks = ticks;
		this.clock = clock;
		this.sleeper = sleeper;
	}

	/** Returns the last provider response, or empty if no provider call was made. */
	public <T> Optional<HttpResponse<T>> execute(Call<PermitDecision> acquire,
			Call<HttpResponse<T>> provider, boolean safeToReplay) throws IOException, InterruptedException {
		long start = ticks.getAsLong();
		HttpResponse<T> last = null;
		for (int attempt = 1; ; attempt++) {
			long remaining = policy.budgetMs() - (ticks.getAsLong() - start);
			if (remaining <= 0) {
				break;
			}
			PermitDecision permit = acquire.run(remaining);
			long minimum = permit.retryAfterMs();
			if (permit.allowed()) {
				remaining = policy.budgetMs() - (ticks.getAsLong() - start);
				if (remaining <= 0) {
					break;
				}
				last = provider.run(remaining);
				if (last.statusCode() != 429 || !safeToReplay) {
					break;
				}
				minimum = last.headers().firstValue("Retry-After").map(this::retryAfterMs).orElse(0L);
			}
			var delay = policy.delayAfter(attempt, ticks.getAsLong() - start, minimum);
			if (delay.isEmpty()) {
				break;
			}
			sleeper.sleep(delay.getAsLong());
		}
		return Optional.ofNullable(last);
	}

	private long retryAfterMs(String value) {
		String header = value.trim();
		try {
			if (header.matches("[0-9]+")) {
				return Math.multiplyExact(Long.parseLong(header), 1000L);
			}
			var date = ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME);
			return Math.max(0, Duration.between(clock.instant(), date.toInstant()).toMillis());
		} catch (DateTimeException invalidDate) {
			return 0; // Invalid guidance still uses the policy backoff.
		} catch (ArithmeticException | NumberFormatException overflow) {
			return Long.MAX_VALUE;
		}
	}
}
