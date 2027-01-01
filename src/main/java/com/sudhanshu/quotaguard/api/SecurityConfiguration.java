package com.sudhanshu.quotaguard.api;

import java.io.IOException;
import java.time.Instant;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtAudienceValidator;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.util.Assert;

import static org.springframework.security.config.Customizer.withDefaults;

@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

	@Bean
	@Profile("!prod")
	SecurityFilterChain local(HttpSecurity http) {
		return http.csrf(csrf -> csrf.disable())
				.authorizeHttpRequests(auth -> auth.anyRequest().permitAll()).build();
	}

	@Bean
	@Profile("prod")
	SecurityFilterChain production(HttpSecurity http) {
		return http.csrf(csrf -> csrf.disable())
				.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.authorizeHttpRequests(auth -> auth
						.requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/liveness",
								"/actuator/health/readiness").permitAll()
						.requestMatchers(HttpMethod.GET, "/actuator/prometheus").hasAuthority("SCOPE_metrics.read")
						.requestMatchers(HttpMethod.POST, "/api/v1/permits/acquire").authenticated()
						.anyRequest().denyAll())
				.oauth2ResourceServer(server -> server.jwt(withDefaults()))
				.build();
	}

	@Bean
	@Profile("prod")
	JwtDecoder jwtDecoder(@Value("${QG_PUBLIC_KEY}") Resource publicKey,
			@Value("${QG_ISSUER}") String issuer, @Value("${QG_AUDIENCE}") String audience) throws IOException {
		Assert.hasText(issuer, "QG_ISSUER is required");
		Assert.hasText(audience, "QG_AUDIENCE is required");
		try (var input = publicKey.getInputStream()) {
			var key = RsaKeyConverters.x509().convert(input);
			var decoder = NimbusJwtDecoder.withPublicKey(key).build();
			decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
					JwtValidators.createDefaultWithIssuer(issuer), new JwtAudienceValidator(audience),
					new JwtClaimValidator<Instant>("exp", Objects::nonNull)));
			return decoder;
		}
	}
}
