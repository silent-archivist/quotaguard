package com.sudhanshu.quotaguard.client;

import java.io.IOException;
import java.net.http.HttpHeaders;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import com.sudhanshu.quotaguard.limiter.PermitDecision;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class QuotaCallerTests {

	private final AtomicLong now = new AtomicLong();
	private final QuotaCaller caller = new QuotaCaller(new RetryPolicy(3, 5000, 1, 1), now::get,
			Clock.fixed(Instant.EPOCH, ZoneOffset.UTC), now::addAndGet);
	private final PermitDecision grant = new PermitDecision(true, 0, 0);
	private final AtomicInteger attempts = new AtomicInteger();

	@SuppressWarnings("unchecked")
	private HttpResponse<String> response(int status, String retryAfter) {
		HttpResponse<String> response = mock(HttpResponse.class);
		when(response.statusCode()).thenReturn(status);
		when(response.headers()).thenReturn(HttpHeaders.of(Map.of("Retry-After", List.of(retryAfter)), (k, v) -> true));
		return response;
	}

	@ParameterizedTest
	@ValueSource(strings = {"2", "Thu, 1 Jan 1970 00:00:02 GMT"})
	void respectsProviderAndPermitDelaysAndReacquires(String header) throws Exception {
		var result = caller.execute(ms -> attempts.incrementAndGet() == 2
				? new PermitDecision(false, 0, 100) : grant,
				ms -> attempts.get() == 1 ? response(429, header) : response(200, ""), true);
		assertEquals(200, result.orElseThrow().statusCode());
		assertEquals(3, attempts.get());
		assertEquals(2102, now.get());
	}

	@Test
	void stopsWhenUnsafeOrBeyondDeadline() throws Exception {
		for (boolean safe : List.of(false, true)) {
			var result = caller.execute(ms -> grant, ms -> response(429, safe ? "99999999999999999999" : "1"), safe);
			assertEquals(429, result.orElseThrow().statusCode());
			assertEquals(0, now.get());
		}
	}

	@Test
	void malformedGuidanceUsesBoundedBackoff() throws Exception {
		caller.execute(ms -> grant, ms -> response(429, "invalid"), true);
		assertEquals(2, now.get());
	}

	@Test
	void neverUsesALateGrantOrReplaysAnAmbiguousAcquisition() throws Exception {
		assertTrue(caller.execute(ms -> {
			now.addAndGet(ms);
			return grant;
		}, ms -> fail(), true).isEmpty());
		assertThrows(IOException.class, () -> caller.execute(ms -> {
			attempts.incrementAndGet();
			throw new IOException();
		}, ms -> fail(), true));
		assertEquals(1, attempts.get());
	}
}
