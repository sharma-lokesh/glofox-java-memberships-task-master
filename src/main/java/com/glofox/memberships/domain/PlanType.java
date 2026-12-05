package com.glofox.memberships.domain;

public enum PlanType {
	UNLIMITED,
	PACK;

	public static PlanType fromSeed(String value) {
		return PlanType.valueOf(value.toUpperCase());
	}

	public String wireValue() {
		return name().toLowerCase();
	}
}
