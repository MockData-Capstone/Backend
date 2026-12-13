package com.mockdata.zipfit.location.controller;

import com.mockdata.zipfit.common.security.CurrentUser;
import com.mockdata.zipfit.location.dto.AddressLocationResponse;
import com.mockdata.zipfit.location.service.AddressLocationService;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class LocationController {

	public static final int MAX_ADDRESS_LENGTH = 100;

	private final AddressLocationService addressLocationService;

	/** LOC-03 검색창에 넣은 주소(또는 장소 이름)의 좌표와 입지 정보(경사도·차량 진입성·일조·소음) */
	@GetMapping("/api/locations/analysis")
	public AddressLocationResponse analyze(
		@CurrentUser Long userId,
		@RequestParam @NotBlank @Size(max = MAX_ADDRESS_LENGTH) String address,
		@RequestParam(required = false) Long workspaceId
	) {
		return addressLocationService.analyze(userId, address, workspaceId);
	}
}
