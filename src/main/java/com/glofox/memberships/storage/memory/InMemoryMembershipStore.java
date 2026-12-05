package com.glofox.memberships.storage.memory;

import com.glofox.memberships.config.SeedData;
import com.glofox.memberships.domain.Plan;
import com.glofox.memberships.domain.PlanType;
import com.glofox.memberships.domain.Purchase;
import com.glofox.memberships.storage.MembershipStore;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Repository;

/**
 * Thread-safe in-memory store. Atomicity comes from lock-free primitives (CAS loop for slots,
 * {@code Set.add} for the unlimited seat), so no lock is held while a payment is in flight.
 */
@Repository
public class InMemoryMembershipStore implements MembershipStore {

	/** Immutable plan definitions, in seed order. */
	private final Map<UUID, Plan> plans = new LinkedHashMap<>();
	/** Live inventory, only for plans with limited slots. */
	private final Map<UUID, AtomicInteger> slots = new ConcurrentHashMap<>();
	private final Map<UUID, Purchase> purchases = new ConcurrentHashMap<>();
	private final Set<String> membersWithUnlimited = ConcurrentHashMap.newKeySet();

	public InMemoryMembershipStore() {
		this(SeedData.PLANS);
	}

	public InMemoryMembershipStore(List<SeedData.PlanSeed> seeds) {
		for (SeedData.PlanSeed seed : seeds) {
			plans.put(seed.id(), new Plan(
					seed.id(),
					seed.name(),
					PlanType.fromSeed(seed.type()),
					seed.active(),
					seed.priceCents(),
					seed.credits(),
					seed.remainingSlots()));
			if (seed.remainingSlots() != null) {
				slots.put(seed.id(), new AtomicInteger(seed.remainingSlots()));
			}
		}
	}

	@Override
	public List<Plan> findAllPlans() {
		return plans.values().stream().map(this::withLiveInventory).toList();
	}

	@Override
	public Optional<Plan> findPlan(UUID planId) {
		return Optional.ofNullable(plans.get(planId)).map(this::withLiveInventory);
	}

	@Override
	public Optional<Purchase> findPurchase(UUID purchaseId) {
		return Optional.ofNullable(purchases.get(purchaseId));
	}

	@Override
	public void savePurchase(Purchase purchase) {
		purchases.put(purchase.id(), purchase);
	}

	@Override
	public boolean tryReserveSlot(UUID planId) {
		AtomicInteger counter = slots.get(planId);
		if (counter == null) {
			throw new IllegalArgumentException("Plan has no limited inventory: " + planId);
		}
		while (true) {
			int current = counter.get();
			if (current <= 0) {
				return false;
			}
			if (counter.compareAndSet(current, current - 1)) {
				return true;
			}
		}
	}

	@Override
	public void releaseSlot(UUID planId) {
		AtomicInteger counter = slots.get(planId);
		if (counter != null) {
			counter.incrementAndGet();
		}
	}

	@Override
	public boolean tryReserveUnlimited(String memberKey) {
		return membersWithUnlimited.add(memberKey);
	}

	@Override
	public void releaseUnlimited(String memberKey) {
		membersWithUnlimited.remove(memberKey);
	}

	private Plan withLiveInventory(Plan plan) {
		AtomicInteger counter = slots.get(plan.id());
		if (counter == null) {
			return plan;
		}
		return new Plan(plan.id(), plan.name(), plan.type(), plan.active(), plan.priceCents(),
				plan.credits(), counter.get());
	}
}
