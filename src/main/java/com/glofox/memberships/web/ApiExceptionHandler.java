package com.glofox.memberships.web;

import com.glofox.memberships.service.MembershipException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Single place that maps domain failures to HTTP.
 * 400 bad input | 402 payment declined | 404 not found | 409 state conflict | 422 inactive plan.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

	@ExceptionHandler(MembershipException.class)
	public ResponseEntity<ErrorResponse> handleDomain(MembershipException e) {
		return ResponseEntity.status(statusFor(e)).body(new ErrorResponse(e.code(), e.getMessage()));
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	public ResponseEntity<ErrorResponse> handleUnreadable(HttpMessageNotReadableException e) {
		return ResponseEntity.badRequest()
				.body(new ErrorResponse("invalid_request", "Request body is missing or not valid JSON"));
	}

	private static HttpStatus statusFor(MembershipException e) {
		if (e instanceof MembershipException.InvalidRequest) {
			return HttpStatus.BAD_REQUEST;
		}
		if (e instanceof MembershipException.PlanNotFound || e instanceof MembershipException.PurchaseNotFound) {
			return HttpStatus.NOT_FOUND;
		}
		if (e instanceof MembershipException.PlanInactive) {
			return HttpStatus.UNPROCESSABLE_ENTITY;
		}
		if (e instanceof MembershipException.UnlimitedAlreadyActive || e instanceof MembershipException.SoldOut) {
			return HttpStatus.CONFLICT;
		}
		if (e instanceof MembershipException.PaymentDeclined) {
			return HttpStatus.PAYMENT_REQUIRED;
		}
		return HttpStatus.INTERNAL_SERVER_ERROR;
	}
}
