package com.glofox.memberships.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.glofox.memberships.payment.AlwaysSucceedingPaymentGateway;
import com.glofox.memberships.payment.PaymentGateway;
import com.glofox.memberships.service.PurchaseService;
import com.glofox.memberships.storage.memory.InMemoryMembershipStore;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** HTTP contract: status codes, error codes, and JSON field names. */
class PurchaseApiTest {

	private static final String PROMO = "33333333-3333-3333-3333-333333333333";
	private static final String UNLIMITED = "11111111-1111-1111-1111-111111111111";
	private static final String LEGACY = "44444444-4444-4444-4444-444444444444";

	private MockMvc mvc(PaymentGateway gateway) {
		PurchaseService service = new PurchaseService(new InMemoryMembershipStore(), gateway);
		return MockMvcBuilders
				.standaloneSetup(new PlanController(service), new PurchaseController(service))
				.setControllerAdvice(new ApiExceptionHandler())
				.build();
	}

	private static String body(String name, String planId, String date) {
		return """
				{"member_name": %s, "plan_id": %s, "start_date": %s}
				""".formatted(quote(name), quote(planId), quote(date));
	}

	private static String quote(String s) {
		return s == null ? "null" : "\"" + s + "\"";
	}

	@Test
	void listsAllPlansIncludingInactive() throws Exception {
		mvc(new AlwaysSucceedingPaymentGateway()).perform(get("/v1/plans"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(4))
				.andExpect(jsonPath("$[2].remaining_slots").value(5))
				.andExpect(jsonPath("$[3].active").value(false))
				.andExpect(jsonPath("$[0].price_cents").value(8000));
	}

	@Test
	void purchaseReturns201WithIdAndAmount_andCanBeFetched() throws Exception {
		MockMvc mvc = mvc(new AlwaysSucceedingPaymentGateway());

		String response = mvc.perform(post("/v1/memberships/purchases")
						.contentType(MediaType.APPLICATION_JSON)
						.content(body("Alice", UNLIMITED, "2026-09-01")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.amount_cents").value(8000))
				.andExpect(jsonPath("$.start_date").value("2026-09-01"))
				.andExpect(jsonPath("$.status").value("active"))
				.andReturn().getResponse().getContentAsString();

		String id = response.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
		mvc.perform(get("/v1/memberships/purchases/" + id))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.member_name").value("Alice"));
	}

	@Test
	void invalidInputsReturn400() throws Exception {
		MockMvc mvc = mvc(new AlwaysSucceedingPaymentGateway());
		String[] bad = {
				body("", UNLIMITED, "2026-09-01"),
				body("Alice", "not-a-uuid", "2026-09-01"),
				body("Alice", UNLIMITED, "2026-02-30"),
				body("Alice", UNLIMITED, "01/09/2026"),
				body("Alice", UNLIMITED, null),
				"{ not json"
		};
		for (String b : bad) {
			mvc.perform(post("/v1/memberships/purchases").contentType(MediaType.APPLICATION_JSON).content(b))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("invalid_request"));
		}
	}

	@Test
	void unknownPlanIs404_inactivePlanIs422() throws Exception {
		MockMvc mvc = mvc(new AlwaysSucceedingPaymentGateway());

		mvc.perform(post("/v1/memberships/purchases").contentType(MediaType.APPLICATION_JSON)
						.content(body("Alice", "99999999-9999-9999-9999-999999999999", "2026-09-01")))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("plan_not_found"));

		mvc.perform(post("/v1/memberships/purchases").contentType(MediaType.APPLICATION_JSON)
						.content(body("Alice", LEGACY, "2026-09-01")))
				.andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.code").value("plan_inactive"));
	}

	@Test
	void secondUnlimitedIs409() throws Exception {
		MockMvc mvc = mvc(new AlwaysSucceedingPaymentGateway());
		String b = body("Alice", UNLIMITED, "2026-09-01");
		mvc.perform(post("/v1/memberships/purchases").contentType(MediaType.APPLICATION_JSON).content(b))
				.andExpect(status().isCreated());

		mvc.perform(post("/v1/memberships/purchases").contentType(MediaType.APPLICATION_JSON).content(b))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("unlimited_already_active"));
	}

	@Test
	void paymentFailureIs402_andPromoSlotsAreUntouched() throws Exception {
		PaymentGateway declining = (amount, name) -> {
			throw new PaymentGateway.PaymentFailedException("card declined");
		};
		MockMvc mvc = mvc(declining);

		mvc.perform(post("/v1/memberships/purchases").contentType(MediaType.APPLICATION_JSON)
						.content(body("Alice", PROMO, "2026-09-01")))
				.andExpect(status().isPaymentRequired())
				.andExpect(jsonPath("$.code").value("payment_failed"));

		mvc.perform(get("/v1/plans")).andExpect(jsonPath("$[2].remaining_slots").value(5));
	}

	@Test
	void unknownOrMalformedPurchaseIdIs404() throws Exception {
		MockMvc mvc = mvc(new AlwaysSucceedingPaymentGateway());
		mvc.perform(get("/v1/memberships/purchases/99999999-9999-9999-9999-999999999999"))
				.andExpect(status().isNotFound());
		mvc.perform(get("/v1/memberships/purchases/nope")).andExpect(status().isNotFound());
	}
}
