package com.glofox.memberships.domain;

import java.util.UUID;

/**
 * A membership plan as seen at a point in time. {@code remainingSlots} is a snapshot of live
 * inventory; null means inventory is unlimited.
 */
public record Plan(
		UUID id,
		String name,
		PlanType type,
		boolean active,
		int priceCents,
		Integer credits,
		Integer remainingSlots) {

	public boolean hasLimitedInventory() {
		return remainingSlots != null;
	}
}
