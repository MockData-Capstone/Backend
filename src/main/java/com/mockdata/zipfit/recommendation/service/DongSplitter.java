package com.mockdata.zipfit.recommendation.service;

import com.mockdata.zipfit.ai.dto.AiRecommendationResponse.Place;
import com.mockdata.zipfit.rentdeal.RentDealService;
import com.mockdata.zipfit.rentdeal.RentDealService.DongArea;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * AI가 고른 추천 위치(대개 지하철역)를 그 둘레의 법정동 추천으로 나눈다 (REC-02).
 * 실제로 살 곳은 역이 아니라 역 주변 동네라서, 동마다 추천 하나로 저장해 후보지로 추가할 수 있게 한다.
 * <ul>
 *   <li>동은 추천 위치 반경(없으면 500m) 둘레가 걸친 법정동이다. 위치가 속한 동이 먼저, 나머지는 가까운 순으로 최대 4개다.</li>
 *   <li>좌표는 동 경계의 가운데, 이유는 "계명대역 기준: …"처럼 AI가 고른 위치를 앞에 붙인다 (거리·시설 수는 그 위치 기준이다).</li>
 *   <li>여러 위치에서 같은 동이 나오면 앞 위치 것만 남긴다.</li>
 *   <li>동을 찾지 못한 위치(좌표 없음, 카카오 키 없음, 조회 실패)는 나누지 않고 그대로 둔다.</li>
 * </ul>
 */
@Slf4j
@Component
public class DongSplitter {

	static final int MAX_DONGS_PER_PLACE = 4;
	static final int DEFAULT_RADIUS = 500;

	private final RentDealService rentDealService;

	public DongSplitter(RentDealService rentDealService) {
		this.rentDealService = rentDealService;
	}

	public List<Place> split(List<Place> places) {
		List<Place> result = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (Place place : places) {
			List<DongArea> dongs = dongsOf(place);
			if (dongs.isEmpty()) {
				result.add(place);
				continue;
			}
			for (DongArea dong : dongs) {
				if (seen.add(dong.address())) {
					result.add(new Place(dong.dong(), dong.latitude(), dong.longitude(), null, basedOn(place), null));
				}
			}
		}
		return result;
	}

	private List<DongArea> dongsOf(Place place) {
		if (place.latitude() == null || place.longitude() == null) {
			return List.of();
		}
		int radius = place.radiusMeters() == null ? DEFAULT_RADIUS : place.radiusMeters();
		try {
			return rentDealService.dongsAround(place.latitude(), place.longitude(), radius, MAX_DONGS_PER_PLACE);
		} catch (RuntimeException e) {
			log.warn("추천 위치를 동으로 나누지 못함: {}", place.placeName(), e);
			return List.of();
		}
	}

	/** "계명대역 인근" + "편의점 15곳" → "계명대역 기준: 편의점 15곳" */
	static String basedOn(Place place) {
		String anchor = place.placeName() == null || place.placeName().isBlank()
			? "추천 위치"
			: place.placeName().strip().replaceFirst("\\s*인근$", "");
		return place.reason() == null || place.reason().isBlank()
			? anchor + " 주변 동네"
			: anchor + " 기준: " + place.reason().strip();
	}
}
