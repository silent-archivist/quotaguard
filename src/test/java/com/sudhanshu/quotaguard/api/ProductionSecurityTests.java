package com.sudhanshu.quotaguard.api;

import java.nio.file.Files;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sudhanshu.quotaguard.limiter.PermitDecision;
import com.sudhanshu.quotaguard.limiter.RateLimiter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("prod")
@SpringBootTest(properties = {"QG_ISSUER=https://issuer.example", "QG_AUDIENCE=quotaguard",
		"QG_QUOTA_KEY=orders", "QG_LIMIT=3", "QG_WINDOW_MS=1000", "QG_REDIS_URI=redis://localhost:6379"})
@AutoConfigureMockMvc
class ProductionSecurityTests {

	private static final String PATH = "/api/v1/permits/acquire";
	private static RSAKey signingKey;

	@MockitoBean
	private RateLimiter limiter;

	private final MockMvc mvc;

	@Autowired
	ProductionSecurityTests(MockMvc mvc) {
		this.mvc = mvc;
	}

	@DynamicPropertySource
	static void configureKey(DynamicPropertyRegistry registry) throws Exception {
		signingKey = new RSAKeyGenerator(2048).generate();
		var file = Files.createTempFile("quota-public-", ".pem");
		file.toFile().deleteOnExit();
		Files.writeString(file, "-----BEGIN PUBLIC KEY-----\n"
				+ Base64.getMimeEncoder().encodeToString(signingKey.toRSAPublicKey().getEncoded())
				+ "\n-----END PUBLIC KEY-----\n");
		registry.add("QG_PUBLIC_KEY", () -> file.toUri().toString());
	}

	private String bearer(String scope, String audience, Long seconds) throws Exception {
		var claims = new JWTClaimsSet.Builder().issuer("https://issuer.example").audience(audience)
				.subject("service").claim("scope", scope);
		if (seconds != null) {
			claims.expirationTime(Date.from(Instant.now().plusSeconds(seconds)));
		}
		var token = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims.build());
		token.sign(new RSASSASigner(signingKey));
		return "Bearer " + token.serialize();
	}

	@Test
	void rejectsUnauthenticatedAndInvalidTokensBeforeAcquisition() throws Exception {
		mvc.perform(post(PATH)).andExpect(status().isUnauthorized());
		for (var token : new String[]{"Bearer invalid", bearer("quota:orders", "other", 300L),
				bearer("quota:orders", "quotaguard", null), bearer("quota:orders", "quotaguard", -600L)}) {
			mvc.perform(post(PATH).header("Authorization", token)).andExpect(status().isUnauthorized());
		}
		verifyNoInteractions(limiter);
	}

	@Test
	void restrictsConsumptionToTheExactQuotaScope() throws Exception {
		var request = post(PATH).contentType("application/json").content("{\"quotaKey\":\"orders\"}");
		mvc.perform(request.header("Authorization", bearer("quota:other", "quotaguard", 300L)))
				.andExpect(status().isForbidden());
		verifyNoInteractions(limiter);
		when(limiter.acquire("orders")).thenReturn(new PermitDecision(true, 2, 0));
		mvc.perform(post(PATH).contentType("application/json").content("{\"quotaKey\":\"orders\"}")
				.header("Authorization", bearer("quota:orders", "quotaguard", 300L)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.allowed").value(true));
		verify(limiter).acquire("orders");
	}

	@Test
	void separatesPublicProbesFromProtectedMetrics() throws Exception {
		mvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk());
		mvc.perform(get("/actuator/prometheus")).andExpect(status().isUnauthorized());
		mvc.perform(get("/actuator/prometheus").header("Authorization", bearer("quota:orders", "quotaguard", 300L)))
				.andExpect(status().isForbidden());
	}
}
