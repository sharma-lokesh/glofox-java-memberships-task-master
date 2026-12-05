package com.glofox.memberships.web;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Raw request body. Fields stay as strings so we can return precise 400s instead of parse errors. */
public record PurchaseRequest(
		@JsonProperty("member_name") String memberName,
		@JsonProperty("plan_id") String planId,
		@JsonProperty("start_date") String startDate) {
}
