package com.glofox.memberships.storage;

import com.glofox.memberships.domain.Plan;
import com.glofox.memberships.domain.Purchase;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence port. The reserve/release operations are the atomic primitives the service relies
 * on for its invariants; a database-backed store would implement them with conditional updates
 * (e.g. {@code UPDATE ... SET remaining = remaining - 1 WHERE remaining > 0}) and a unique
 * partial index on (member, active unlimited).
 */
public interface MembershipStore {

	List<Plan> findAllPlans();

	Optional<Plan> findPlan(UUID planId);

	Optional<Purchase> findPurchase(UUID purchaseId);

	void savePurchase(Purchase purchase);

	/** Atomically takes one slot. Returns false if none are left. Only valid for limited plans. */
	boolean tryReserveSlot(UUID planId);

	/** Gives back a slot taken by {@link #tryReserveSlot}. */
	void releaseSlot(UUID planId);

	/** Atomically claims the member's single active-unlimited seat. False if already held. */
	boolean tryReserveUnlimited(String memberKey);

	/** Gives back a seat taken by {@link #tryReserveUnlimited}. */
	void releaseUnlimited(String memberKey);
}
