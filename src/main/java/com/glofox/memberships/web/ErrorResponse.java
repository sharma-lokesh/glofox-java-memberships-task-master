package com.glofox.memberships.web;

/** Uniform error body: stable machine-readable {@code code} plus a human-readable message. */
public record ErrorResponse(String code, String message) {
}
