package com.sudhanshu.quotaguard.api;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.greaterThan;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
		"quotaguard.policies[0].key=A", "quotaguard.policies[0].limit=1",
		"quotaguard.policies[0].window-ms=60000",
		"quotaguard.policies[1].key=B", "quotaguard.policies[1].limit=2",
		"quotaguard.policies[1].window-ms=60000"
})
@AutoConfigureMockMvc
class PermitControllerTests {

	private static final String PATH = "/api/v1/permits/acquire";
	private final MockMvc mvc;

	@Autowired
	PermitControllerTests(MockMvc mvc) {
		this.mvc = mvc;
	}

	private ResultActions acquire(String json) throws Exception {
		return mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(json));
	}

	@Test
	void invalidRequestsDoNotSpendCapacityAndDenialsAreSuccessfulDecisions() throws Exception {
		acquire("""
				{"quotaKey":"A","permits":2}
				""").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		acquire("{\"quotaKey\":\"A\"}").andExpect(status().isOk())
				.andExpect(content().json("""
						{"allowed":true,"remaining":0,"retryAfterMs":0}
						"""));

		acquire("{\"quotaKey\":\"A\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.allowed").value(false))
				.andExpect(jsonPath("$.remaining").value(0))
				.andExpect(jsonPath("$.retryAfterMs").value(greaterThan(0)));

		acquire("{\"quotaKey\":\"B\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.remaining").value(1));
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "{", "null", "[]", "{}", "{\"quotaKey\":null}", "{\"quotaKey\":\"  \"}",
			"{\"quotaKey\":123}", "{\"quotaKey\":true}", "{\"quotaKey\":[\"A\"]}",
			"{\"quotaKey\":\"A\",\"quotaKey\":\"B\"}", "{\"quotaKey\":\"A\"} {}"})
	void rejectsInvalidJsonOrShape(String body) throws Exception {
		acquire(body).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
	}

	@Test
	void keysAreCaseSensitive() throws Exception {
		acquire("{\"quotaKey\":\"a\"}").andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("UNKNOWN_QUOTA"));
	}
}
