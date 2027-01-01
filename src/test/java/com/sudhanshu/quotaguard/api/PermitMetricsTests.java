package com.sudhanshu.quotaguard.api;

import com.sudhanshu.quotaguard.limiter.CoordinationException;
import com.sudhanshu.quotaguard.limiter.PermitDecision;
import com.sudhanshu.quotaguard.limiter.RateLimiter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.NoSuchElementException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PermitMetricsTests {

	@Test
	void countsEachOutcomeOnceWithoutTaggingClientInput() throws Exception {
		var limiter = mock(RateLimiter.class);
		when(limiter.acquire("private-key")).thenReturn(new PermitDecision(true, 0, 0),
				new PermitDecision(false, 0, 50)).thenThrow(new NoSuchElementException())
				.thenThrow(CoordinationException.class);
		var meters = new SimpleMeterRegistry();
		try {
			var mvc = MockMvcBuilders.standaloneSetup(new PermitController(limiter, meters)).build();
			for (int status : new int[]{200, 200, 404, 503, 400}) {
				mvc.perform(post("/api/v1/permits/acquire").contentType(APPLICATION_JSON)
						.content(status == 400 ? "{}" : "{\"quotaKey\":\"private-key\"}"))
						.andExpect(status().is(status));
			}
			for (var outcome : new String[]{"granted", "denied", "unknown", "invalid", "unavailable"}) {
				assertEquals(1, meters.get("quotaguard.permits").tag("outcome", outcome).counter().count());
			}
			assertEquals(4, meters.get("quotaguard.acquisition").timer().count());
			assertEquals(1, meters.get("quotaguard.coordination.failures").tag("cause", "circuit").counter().count());
			assertTrue(meters.getMeters().stream().noneMatch(m -> m.getId().toString().contains("private-key")));
		} finally {
			meters.close();
		}
	}
}
