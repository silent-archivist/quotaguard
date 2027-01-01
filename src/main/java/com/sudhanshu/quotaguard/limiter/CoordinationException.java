package com.sudhanshu.quotaguard.limiter;

public final class CoordinationException extends RuntimeException {
	CoordinationException(Throwable cause) {
		super("Unable to confirm quota decision", cause);
	}
}
