package com.glofox.memberships.web;

import com.glofox.memberships.service.PurchaseService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/plans")
public class PlanController {

	private final PurchaseService service;

	public PlanController(PurchaseService service) {
		this.service = service;
	}

	@GetMapping
	public List<PlanResponse> list() {
		return service.listPlans().stream().map(PlanResponse::from).toList();
	}
}
