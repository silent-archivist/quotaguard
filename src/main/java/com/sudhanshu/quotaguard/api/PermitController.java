package com.sudhanshu.quotaguard.api;

import java.util.NoSuchElementException;

import com.sudhanshu.quotaguard.limiter.CoordinationException;
import com.sudhanshu.quotaguard.limiter.PermitDecision;
import com.sudhanshu.quotaguard.limiter.RateLimiter;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
class PermitController {

	private final RateLimiter limiter;

	PermitController(RateLimiter limiter) {
		this.limiter = limiter;
	}

	@PostMapping(path = "/api/v1/permits/acquire", consumes = MediaType.APPLICATION_JSON_VALUE,
			produces = MediaType.APPLICATION_JSON_VALUE)
	PermitDecision acquire(@RequestBody JsonNode request) {
		// Check the original JSON type before any scalar-to-string conversion.
		JsonNode key = request.path("quotaKey");
		if (request.size() != 1 || !key.isString() || key.stringValue().isBlank()) {
			throw new IllegalArgumentException("Expected one nonblank quotaKey string");
		}
		return limiter.acquire(key.stringValue());
	}

	@ExceptionHandler({HttpMessageNotReadableException.class, IllegalArgumentException.class})
	@ResponseStatus(HttpStatus.BAD_REQUEST)
	ApiError invalidRequest() {
		return new ApiError("INVALID_REQUEST");
	}

	@ExceptionHandler(NoSuchElementException.class)
	@ResponseStatus(HttpStatus.NOT_FOUND)
	ApiError unknownQuota() {
		return new ApiError("UNKNOWN_QUOTA");
	}

	@ExceptionHandler(CoordinationException.class)
	@ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
	ApiError unavailable() {
		return new ApiError("COORDINATION_UNAVAILABLE");
	}

	record ApiError(String code) {
	}
}
