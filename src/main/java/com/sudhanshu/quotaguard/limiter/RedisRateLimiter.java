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

	RedisRateLimiter(List<QuotaPolicy> policies, URI uri, int timeoutMs) throws IOException {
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
		List<String> args = List.of(Integer.toString(policy.limit()), Long.toString(policy.windowMs()),
				UUID.randomUUID().toString());
		try {
			List<?> result = (List<?>) client.eval(script, List.of("quotaguard:grants:" + key), args);
			return new PermitDecision(result.get(0).equals(1L), Math.toIntExact((Long) result.get(1)),
					(Long) result.get(2));
		} catch (JedisException e) {
			throw new CoordinationException(e);
		}
	}

	@Override
	public void close() {
		client.close();
	}
}
