package com.glofox.memberships.web;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.glofox.memberships.domain.Plan;
import java.util.UUID;

public record PlanResponse(
		UUID id,
		String name,
		String type,
		boolean active,
		@JsonProperty("price_cents") int priceCents,
		Integer credits,
		@JsonProperty("remaining_slots") Integer remainingSlots) {

	static PlanResponse from(Plan plan) {
		return new PlanResponse(plan.id(), plan.name(), plan.type().wireValue(), plan.active(),
				plan.priceCents(), plan.credits(), plan.remainingSlots());
	}
}
