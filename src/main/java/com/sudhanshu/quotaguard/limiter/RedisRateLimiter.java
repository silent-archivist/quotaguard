package com.sudhanshu.quotaguard.limiter;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.apache.commons.pool2.impl.GenericObjectPoolConfig;
import org.springframework.core.io.ClassPathResource;
import redis.clients.jedis.Connection;
import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.RedisClient;
import redis.clients.jedis.exceptions.JedisException;

final class RedisRateLimiter implements RateLimiter, AutoCloseable {

	private final QuotaRegistry<QuotaPolicy> policies;
	private final RedisClient client;
	private final String script;
	private final RedisCircuitBreaker breaker;

	RedisRateLimiter(List<QuotaPolicy> policies, URI uri, int timeoutMs, RedisCircuitBreaker breaker)
			throws IOException {
		this.breaker = breaker;
		if (timeoutMs <= 0) {
			throw new IllegalArgumentException("Redis timeout must be positive");
		}
		this.policies = new QuotaRegistry<>(policies, policy -> {
			// Lua uses doubles. Keep integer milliseconds within exact range.
			if (policy.windowMs() > (1L << 52)) {
				throw new IllegalArgumentException("Redis window exceeds supported range");
			}
			return policy;
		});
		script = new ClassPathResource("acquire.lua").getContentAsString(StandardCharsets.UTF_8);
		var pool = new GenericObjectPoolConfig<Connection>();
		pool.setMaxWait(Duration.ofMillis(timeoutMs));
		var config = DefaultJedisClientConfig.builder()
				.connectionTimeoutMillis(timeoutMs)
				.socketTimeoutMillis(timeoutMs)
				.build();
		client = RedisClient.builder().clientConfig(config).fromURI(uri).poolConfig(pool).build();
	}

	@Override
	public PermitDecision acquire(String key) {
		QuotaPolicy policy = policies.get(key);
		try {
			return breaker.execute(() -> evaluate(policy));
		} catch (JedisException e) {
			throw new CoordinationException(e);
		}
	}

	private PermitDecision evaluate(QuotaPolicy policy) {
		List<String> args = List.of(Integer.toString(policy.limit()), Long.toString(policy.windowMs()),
				UUID.randomUUID().toString());
		List<String> keys = List.of("quotaguard:grants:" + policy.key(), "quotaguard:guard:" + policy.key());
		List<?> result = (List<?>) client.eval(script, keys, args);
		return new PermitDecision(result.get(0).equals(1L), Math.toIntExact((Long) result.get(1)),
				(Long) result.get(2));
	}

	boolean reachable() {
		try {
			return "PONG".equals(client.ping());
		} catch (JedisException unavailable) {
			return false;
		}
	}

	RedisCircuitBreaker.State circuitState() {
		return breaker.state();
	}

	@Override
	public void close() {
		client.close();
	}
}
