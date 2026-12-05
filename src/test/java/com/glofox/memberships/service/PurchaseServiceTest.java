package com.glofox.memberships.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.glofox.memberships.config.SeedData;
import com.glofox.memberships.domain.Purchase;
import com.glofox.memberships.payment.AlwaysSucceedingPaymentGateway;
import com.glofox.memberships.payment.PaymentGateway;
import com.glofox.memberships.storage.memory.InMemoryMembershipStore;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Highest-risk behaviours: rules live in the service, so they are tested there without HTTP. */
class PurchaseServiceTest {

	private static final LocalDate START = LocalDate.of(2026, 9, 1);

	private InMemoryMembershipStore store;
	private PurchaseService service;

	@BeforeEach
	void setUp() {
		store = new InMemoryMembershipStore();
		service = new PurchaseService(store, new AlwaysSucceedingPaymentGateway());
	}

	private int promoSlots() {
		return store.findPlan(SeedData.LAUNCH_PROMO_PACK_ID).orElseThrow().remainingSlots();
	}

	@Test
	void successfulPurchaseChargesPlanPriceInCentsAndIsRetrievable() {
		Purchase p = service.purchase("Alice", SeedData.TEN_CLASS_PACK_ID, START);

		assertEquals(5_000, p.amountCents());
		assertEquals(START, p.startDate());
		assertEquals(p, service.getPurchase(p.id()));
	}

	@Test
	void inactivePlanIsRejected() {
		assertThrows(MembershipException.PlanInactive.class,
				() -> service.purchase("Alice", SeedData.LEGACY_PLAN_ID, START));
	}

	@Test
	void unknownPlanIsRejected() {
		assertThrows(MembershipException.PlanNotFound.class,
				() -> service.purchase("Alice", UUID.randomUUID(), START));
	}

	@Test
	void blankMemberNameIsRejected() {
		assertThrows(MembershipException.InvalidRequest.class,
				() -> service.purchase("   ", SeedData.TEN_CLASS_PACK_ID, START));
	}

	@Test
	void memberCannotHoldTwoUnlimitedMemberships_evenWithDifferentCaseOrSpacing() {
		service.purchase("Alice", SeedData.MONTHLY_UNLIMITED_ID, START);

		assertThrows(MembershipException.UnlimitedAlreadyActive.class,
				() -> service.purchase(" alice ", SeedData.MONTHLY_UNLIMITED_ID, START));
	}

	@Test
	void memberWithUnlimitedCanStillBuyPacks_andOthersCanBuyUnlimited() {
		service.purchase("Alice", SeedData.MONTHLY_UNLIMITED_ID, START);

		service.purchase("Alice", SeedData.TEN_CLASS_PACK_ID, START);
		service.purchase("Bob", SeedData.MONTHLY_UNLIMITED_ID, START);
	}

	@Test
	void promoPurchaseDecrementsInventory_andSellsOutAtZero() {
		for (int i = 0; i < 5; i++) {
			service.purchase("member-" + i, SeedData.LAUNCH_PROMO_PACK_ID, START);
		}
		assertEquals(0, promoSlots());

		assertThrows(MembershipException.SoldOut.class,
				() -> service.purchase("late", SeedData.LAUNCH_PROMO_PACK_ID, START));
		assertEquals(0, promoSlots());
	}

	@Test
	void failedPayment_leavesNoPurchaseAndDoesNotConsumePromoInventory() {
		PurchaseService failing = new PurchaseService(store, declineAll());

		assertThrows(MembershipException.PaymentDeclined.class,
				() -> failing.purchase("Alice", SeedData.LAUNCH_PROMO_PACK_ID, START));

		assertEquals(5, promoSlots());
	}

	@Test
	void failedPayment_doesNotBlockMemberFromBuyingUnlimitedLater() {
		PurchaseService failing = new PurchaseService(store, declineAll());
		assertThrows(MembershipException.PaymentDeclined.class,
				() -> failing.purchase("Alice", SeedData.MONTHLY_UNLIMITED_ID, START));

		// The seat must have been released, so a retry with a working gateway succeeds.
		service.purchase("Alice", SeedData.MONTHLY_UNLIMITED_ID, START);
	}

	@Test
	void unexpectedGatewayError_alsoReleasesReservation() {
		PaymentGateway exploding = (amount, name) -> {
			throw new IllegalStateException("gateway down");
		};
		PurchaseService broken = new PurchaseService(store, exploding);

		assertThrows(IllegalStateException.class,
				() -> broken.purchase("Alice", SeedData.LAUNCH_PROMO_PACK_ID, START));

		assertEquals(5, promoSlots());
	}

	@Test
	void unknownPurchaseIdIsNotFound() {
		assertThrows(MembershipException.PurchaseNotFound.class, () -> service.getPurchase(UUID.randomUUID()));
	}

	@Test
	void concurrentPromoPurchases_neverOversell() throws Exception {
		int attempts = 100;
		ExecutorService pool = Executors.newFixedThreadPool(32);
		CountDownLatch go = new CountDownLatch(1);
		AtomicInteger sold = new AtomicInteger();
		AtomicInteger soldOut = new AtomicInteger();
		List<Future<?>> futures = new ArrayList<>();

		for (int i = 0; i < attempts; i++) {
			String member = "member-" + i;
			futures.add(pool.submit(() -> {
				go.await();
				try {
					service.purchase(member, SeedData.LAUNCH_PROMO_PACK_ID, START);
					sold.incrementAndGet();
				} catch (MembershipException.SoldOut e) {
					soldOut.incrementAndGet();
				}
				return null;
			}));
		}
		go.countDown();
		for (Future<?> f : futures) {
			f.get();
		}
		pool.shutdown();

		assertEquals(5, sold.get());
		assertEquals(attempts - 5, soldOut.get());
		assertEquals(0, promoSlots());
	}

	@Test
	void concurrentUnlimitedPurchasesForSameMember_onlyOneWins() throws Exception {
		int attempts = 50;
		ExecutorService pool = Executors.newFixedThreadPool(16);
		CountDownLatch go = new CountDownLatch(1);
		AtomicInteger sold = new AtomicInteger();
		List<Future<?>> futures = new ArrayList<>();

		for (int i = 0; i < attempts; i++) {
			futures.add(pool.submit(() -> {
				go.await();
				try {
					service.purchase("Alice", SeedData.MONTHLY_UNLIMITED_ID, START);
					sold.incrementAndGet();
				} catch (MembershipException.UnlimitedAlreadyActive e) {
					// expected for all but one
				}
				return null;
			}));
		}
		go.countDown();
		for (Future<?> f : futures) {
			f.get();
		}
		pool.shutdown();

		assertEquals(1, sold.get());
	}

	@Test
	void concurrentPromoPurchasesWithFlakyPayment_inventoryMatchesSuccesses() throws Exception {
		AtomicInteger calls = new AtomicInteger();
		PaymentGateway everyOtherFails = (amount, name) -> {
			if (calls.incrementAndGet() % 2 == 0) {
				throw new PaymentGateway.PaymentFailedException("declined");
			}
			return new PaymentGateway.PaymentResult("txn-" + UUID.randomUUID());
		};
		PurchaseService flaky = new PurchaseService(store, everyOtherFails);

		int attempts = 200;
		ExecutorService pool = Executors.newFixedThreadPool(32);
		AtomicInteger sold = new AtomicInteger();
		List<Future<?>> futures = new ArrayList<>();
		for (int i = 0; i < attempts; i++) {
			String member = "member-" + i;
			futures.add(pool.submit(() -> {
				try {
					flaky.purchase(member, SeedData.LAUNCH_PROMO_PACK_ID, START);
					sold.incrementAndGet();
				} catch (MembershipException e) {
					// declined or sold out
				}
				return null;
			}));
		}
		for (Future<?> f : futures) {
			f.get();
		}
		pool.shutdown();

		assertTrue(sold.get() <= 5);
		assertEquals(5 - sold.get(), promoSlots());
	}

	private static PaymentGateway declineAll() {
		return (amount, name) -> {
			throw new PaymentGateway.PaymentFailedException("card declined");
		};
	}
}
