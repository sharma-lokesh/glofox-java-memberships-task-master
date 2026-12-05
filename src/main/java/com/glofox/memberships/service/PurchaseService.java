package com.glofox.memberships.service;

import com.glofox.memberships.domain.Plan;
import com.glofox.memberships.domain.PlanType;
import com.glofox.memberships.domain.Purchase;
import com.glofox.memberships.domain.PurchaseStatus;
import com.glofox.memberships.payment.PaymentGateway;
import com.glofox.memberships.storage.MembershipStore;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Owns all business rules. Order of operations:
 * <ol>
 *   <li>validate (cheap, no side effects)</li>
 *   <li>reserve the scarce resource atomically (promo slot or the member's unlimited seat)</li>
 *   <li>charge payment (no locks held)</li>
 *   <li>persist the purchase</li>
 * </ol>
 * If anything after step 2 fails, the reservation is released, so a failed payment leaves no
 * purchase and no inventory change.
 */
@Service
public class PurchaseService {

	private final MembershipStore store;
	private final PaymentGateway paymentGateway;

	public PurchaseService(MembershipStore store, PaymentGateway paymentGateway) {
		this.store = store;
		this.paymentGateway = paymentGateway;
	}

	public List<Plan> listPlans() {
		return store.findAllPlans();
	}

	public Purchase getPurchase(UUID id) {
		return store.findPurchase(id).orElseThrow(() -> new MembershipException.PurchaseNotFound(id.toString()));
	}

	public Purchase purchase(String memberName, UUID planId, LocalDate startDate) {
		if (memberName == null || memberName.isBlank()) {
			throw new MembershipException.InvalidRequest("member_name must not be blank");
		}
		String name = memberName.strip();

		Plan plan = store.findPlan(planId)
				.orElseThrow(() -> new MembershipException.PlanNotFound(planId.toString()));
		if (!plan.active()) {
			throw new MembershipException.PlanInactive(planId.toString());
		}

		Runnable release = reserve(plan, name);
		boolean committed = false;
		try {
			PaymentGateway.PaymentResult payment;
			try {
				payment = paymentGateway.charge(plan.priceCents(), name);
			} catch (PaymentGateway.PaymentFailedException e) {
				throw new MembershipException.PaymentDeclined(e.getMessage());
			}

			Purchase purchase = new Purchase(
					UUID.randomUUID(),
					name,
					plan.id(),
					plan.name(),
					plan.type(),
					plan.credits(),
					plan.priceCents(),
					PurchaseStatus.ACTIVE,
					startDate,
					payment.transactionId(),
					Instant.now());
			store.savePurchase(purchase);
			committed = true;
			return purchase;
		} finally {
			if (!committed) {
				release.run();
			}
		}
	}

	/** Takes the reservation for this plan and returns the action that undoes it. */
	private Runnable reserve(Plan plan, String memberName) {
		if (plan.type() == PlanType.UNLIMITED) {
			String key = memberKey(memberName);
			if (!store.tryReserveUnlimited(key)) {
				throw new MembershipException.UnlimitedAlreadyActive(memberName);
			}
			return () -> store.releaseUnlimited(key);
		}
		if (plan.hasLimitedInventory()) {
			if (!store.tryReserveSlot(plan.id())) {
				throw new MembershipException.SoldOut(plan.id().toString());
			}
			return () -> store.releaseSlot(plan.id());
		}
		return () -> { };
	}

	/** Members are identified by name: case-insensitive, whitespace-trimmed. */
	static String memberKey(String memberName) {
		return memberName.strip().toLowerCase(Locale.ROOT);
	}
}
