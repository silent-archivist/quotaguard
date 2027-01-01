package com.sudhanshu.quotaguard.limiter;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class LimiterConfigurationTests {

	private final ApplicationContextRunner context = new ApplicationContextRunner()
			.withUserConfiguration(LimiterConfiguration.class)
			.withPropertyValues("quotaguard.policies[0].key=A", "quotaguard.policies[0].limit=2",
					"quotaguard.policies[0].window-ms=1000");

	@Test
	void bindsConfiguredPolicy() {
		context.run(app -> assertThat(app.getBean(InMemoryRateLimiter.class).acquire("A"))
				.isEqualTo(new PermitDecision(true, 1, 0)));
	}

	@Test
	void rejectsUnboundedRedisWaits() {
		context.withPropertyValues("quotaguard.backend=redis", "quotaguard.redis-timeout-ms=0")
				.run(app -> assertThat(app.getStartupFailure())
						.hasRootCauseMessage("Redis timeout must be positive"));
	}

	@Test
	void productionRefusesProcessLocalQuotas() {
		context.withPropertyValues("spring.profiles.active=prod", "quotaguard.backend=memory")
				.run(app -> assertThat(app.getStartupFailure())
						.hasRootCauseMessage("Production requires Redis with an explicit host"));
	}

	@Test
	void productionRefusesKeysThatCannotBeOneScope() {
		context.withPropertyValues("spring.profiles.active=prod", "quotaguard.backend=redis",
				"quotaguard.policies[0].key=two scopes")
				.run(app -> assertThat(app.getStartupFailure())
						.hasRootCauseMessage("Production quota keys must be scope-safe identifiers"));
	}

	@Test
	void duplicateKeysPreventStartup() {
		context.withPropertyValues("quotaguard.policies[1].key=A", "quotaguard.policies[1].limit=1",
				"quotaguard.policies[1].window-ms=500")
				.run(app -> assertThat(app.getStartupFailure())
						.hasRootCauseMessage("Duplicate quota key: A"));
	}
}
