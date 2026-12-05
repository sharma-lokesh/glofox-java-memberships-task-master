package com.glofox.memberships.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Immutable record of a completed purchase. Plan details are snapshotted so later plan changes
 * never rewrite history.
 */
public record Purchase(
		UUID id,
		String memberName,
		UUID planId,
		String planName,
		PlanType planType,
		Integer credits,
		int amountCents,
		PurchaseStatus status,
		LocalDate startDate,
		String transactionId,
		Instant createdAt) {
}
