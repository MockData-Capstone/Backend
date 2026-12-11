package com.mockdata.zipfit.rentdeal;

import com.mockdata.zipfit.common.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class RentDealController {

	private final RentDealService rentDealService;

	/**
	 * 추천 범위 안 전월세 실거래가와 네이버 부동산·다방 링크. 저장하지 않으므로 GET이다.
	 * 범위는 위치와 반경 radiusMeters 둘레가 걸친 법정동이다. radiusMeters는 100~1500m로 맞춘다.
	 * singleDong이 true면 반경을 보지 않고 위치가 속한 법정동 하나만 본다 (동 단위 추천·후보지).
	 */
	@GetMapping("/api/workspaces/{workspaceId}/rent-deals")
	public RentDealsResponse find(
		@CurrentUser Long userId,
		@PathVariable Long workspaceId,
		@RequestParam double latitude,
		@RequestParam double longitude,
		@RequestParam(defaultValue = "500") int radiusMeters,
		@RequestParam(defaultValue = "false") boolean singleDong
	) {
		return rentDealService.find(workspaceId, userId, latitude, longitude, radiusMeters, singleDong);
	}
}
