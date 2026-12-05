package com.glofox.memberships.service;

/** Base for all expected, client-facing failures. Carries a stable machine-readable code. */
public abstract class MembershipException extends RuntimeException {

	private final String code;

	protected MembershipException(String code, String message) {
		super(message);
		this.code = code;
	}

	public String code() {
		return code;
	}

	public static class InvalidRequest extends MembershipException {
		public InvalidRequest(String message) {
			super("invalid_request", message);
		}
	}

	public static class PlanNotFound extends MembershipException {
		public PlanNotFound(String planId) {
			super("plan_not_found", "Plan not found: " + planId);
		}
	}

	public static class PurchaseNotFound extends MembershipException {
		public PurchaseNotFound(String purchaseId) {
			super("purchase_not_found", "Purchase not found: " + purchaseId);
		}
	}

	public static class PlanInactive extends MembershipException {
		public PlanInactive(String planId) {
			super("plan_inactive", "Plan is not available for purchase: " + planId);
		}
	}

	public static class UnlimitedAlreadyActive extends MembershipException {
		public UnlimitedAlreadyActive(String memberName) {
			super("unlimited_already_active",
					"Member already has an active unlimited membership: " + memberName);
		}
	}

	public static class SoldOut extends MembershipException {
		public SoldOut(String planId) {
			super("sold_out", "No slots remaining for plan: " + planId);
		}
	}

	public static class PaymentDeclined extends MembershipException {
		public PaymentDeclined(String message) {
			super("payment_failed", message);
		}
	}
}
