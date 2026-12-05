package com.glofox.memberships.web;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.glofox.memberships.domain.Purchase;
import java.time.LocalDate;
import java.util.UUID;

public record PurchaseResponse(
		UUID id,
		@JsonProperty("member_name") String memberName,
		@JsonProperty("plan_id") UUID planId,
		@JsonProperty("plan_name") String planName,
		@JsonProperty("plan_type") String planType,
		Integer credits,
		@JsonProperty("amount_cents") int amountCents,
		String status,
		@JsonProperty("start_date") LocalDate startDate,
		@JsonProperty("transaction_id") String transactionId) {

	static PurchaseResponse from(Purchase p) {
		return new PurchaseResponse(p.id(), p.memberName(), p.planId(), p.planName(),
				p.planType().wireValue(), p.credits(), p.amountCents(),
				p.status().name().toLowerCase(), p.startDate(), p.transactionId());
	}
}
