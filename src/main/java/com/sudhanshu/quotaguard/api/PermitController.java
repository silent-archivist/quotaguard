package com.sudhanshu.quotaguard.api;

import java.security.Principal;
import java.util.NoSuchElementException;

import com.sudhanshu.quotaguard.limiter.CoordinationException;
import com.sudhanshu.quotaguard.limiter.PermitDecision;
import com.sudhanshu.quotaguard.limiter.RateLimiter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
class PermitController {

	private final RateLimiter limiter;
	private final Timer acquisition;
	private final MeterRegistry meters;

	PermitController(RateLimiter limiter, MeterRegistry meters) {
		this.meters = meters;
		this.acquisition = meters.timer("quotaguard.acquisition");
		meters.counter("quotaguard.coordination.failures", "cause", "redis");
		meters.counter("quotaguard.coordination.failures", "cause", "circuit");
		for (String outcome : new String[]{"granted", "denied", "invalid", "unknown", "unavailable"}) {
			meters.counter("quotaguard.permits", "outcome", outcome);
		}
		this.limiter = limiter;
	}

	@PostMapping(path = "/api/v1/permits/acquire", consumes = MediaType.APPLICATION_JSON_VALUE,
			produces = MediaType.APPLICATION_JSON_VALUE)
	PermitDecision acquire(@RequestBody JsonNode request, Principal principal) {
		// Check the original JSON type before any scalar-to-string conversion.
		JsonNode key = request.path("quotaKey");
		if (request.size() != 1 || !key.isString() || key.stringValue().isBlank()) {
			throw new IllegalArgumentException("Expected one nonblank quotaKey string");
		}
		if (principal instanceof JwtAuthenticationToken jwt && !jwt.getAuthorities()
				.contains(new SimpleGrantedAuthority("SCOPE_quota:" + key.stringValue()))) {
			throw new AccessDeniedException("Quota access denied");
		}
		PermitDecision decision = acquisition.record(() -> limiter.acquire(key.stringValue()));
		count(decision.allowed() ? "granted" : "denied");
		return decision;
	}

	private void count(String outcome) {
		meters.counter("quotaguard.permits", "outcome", outcome).increment();
	}

	@ExceptionHandler({HttpMessageNotReadableException.class, IllegalArgumentException.class})
	@ResponseStatus(HttpStatus.BAD_REQUEST)
	ApiError invalidRequest() {
		count("invalid");
		return new ApiError("INVALID_REQUEST");
	}

	@ExceptionHandler(NoSuchElementException.class)
	@ResponseStatus(HttpStatus.NOT_FOUND)
	ApiError unknownQuota() {
		count("unknown");
		return new ApiError("UNKNOWN_QUOTA");
	}

	@ExceptionHandler(CoordinationException.class)
	@ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
	ApiError unavailable(CoordinationException error) {
		String cause = error.getCause() == null ? "circuit" : "redis";
		meters.counter("quotaguard.coordination.failures", "cause", cause).increment();
		count("unavailable");
		return new ApiError("COORDINATION_UNAVAILABLE");
	}

	record ApiError(String code) {
	}
}
