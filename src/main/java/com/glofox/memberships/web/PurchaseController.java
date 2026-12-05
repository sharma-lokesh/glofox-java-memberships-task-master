package com.glofox.memberships.web;

import com.glofox.memberships.service.MembershipException;
import com.glofox.memberships.service.PurchaseService;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Thin handler: shape validation and mapping only. Business rules live in the service. */
@RestController
@RequestMapping("/v1/memberships/purchases")
public class PurchaseController {

	private final PurchaseService service;

	public PurchaseController(PurchaseService service) {
		this.service = service;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public PurchaseResponse create(@RequestBody PurchaseRequest request) {
		if (request == null || request.memberName() == null || request.memberName().isBlank()) {
			throw new MembershipException.InvalidRequest("member_name must not be blank");
		}
		UUID planId = parseUuid(request.planId(), "plan_id");
		LocalDate startDate = parseDate(request.startDate());
		return PurchaseResponse.from(service.purchase(request.memberName(), planId, startDate));
	}

	@GetMapping("/{id}")
	public PurchaseResponse get(@PathVariable String id) {
		UUID purchaseId;
		try {
			purchaseId = UUID.fromString(id);
		} catch (IllegalArgumentException e) {
			// A malformed id cannot exist, so report it the same way as an unknown one.
			throw new MembershipException.PurchaseNotFound(id);
		}
		return PurchaseResponse.from(service.getPurchase(purchaseId));
	}

	private static UUID parseUuid(String value, String field) {
		if (value == null || value.isBlank()) {
			throw new MembershipException.InvalidRequest(field + " is required");
		}
		try {
			return UUID.fromString(value.strip());
		} catch (IllegalArgumentException e) {
			throw new MembershipException.InvalidRequest(field + " must be a valid UUID");
		}
	}

	private static LocalDate parseDate(String value) {
		if (value == null || value.isBlank()) {
			throw new MembershipException.InvalidRequest("start_date is required");
		}
		try {
			return LocalDate.parse(value.strip());
		} catch (DateTimeParseException e) {
			throw new MembershipException.InvalidRequest("start_date must be a valid date in YYYY-MM-DD format");
		}
	}
}
