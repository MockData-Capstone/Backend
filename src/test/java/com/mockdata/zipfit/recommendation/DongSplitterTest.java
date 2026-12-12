package com.mockdata.zipfit.recommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.mockdata.zipfit.ai.dto.AiRecommendationResponse.Place;
import com.mockdata.zipfit.recommendation.service.DongSplitter;
import com.mockdata.zipfit.rentdeal.RentDealService;
import com.mockdata.zipfit.rentdeal.RentDealService.DongArea;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 추천 위치(역)를 둘레 법정동 추천으로 나누기 */
class DongSplitterTest {

	private final RentDealService rentDealService = mock(RentDealService.class);
	private final DongSplitter splitter = new DongSplitter(rentDealService);

	private static DongArea dong(String name, double lat, double lon) {
		return new DongArea(name, "대구광역시 달서구 " + name, lat, lon);
	}

	@Test
	@DisplayName("역 하나를 둘레 동마다 추천 하나로 나누고, 좌표는 동 가운데, 이유 앞에 역을 붙인다")
	void splitsStationIntoDongs() {
		given(rentDealService.dongsAround(35.8515, 128.4918, 500, 4))
			.willReturn(List.of(dong("신당동", 35.855, 128.49), dong("호산동", 35.845, 128.48)));

		List<Place> places = splitter.split(List.of(
			new Place("계명대역 인근", 35.8515, 128.4918, 500, "반경 500m에 편의점 15곳.", "123")));

		assertThat(places).extracting(Place::placeName).containsExactly("신당동", "호산동");
		assertThat(places.get(0).latitude()).isEqualTo(35.855);
		assertThat(places.get(0).longitude()).isEqualTo(128.49);
		assertThat(places.get(0).radiusMeters()).isNull();
		assertThat(places.get(0).kakaoPlaceId()).isNull();
		assertThat(places.get(0).reason()).isEqualTo("계명대역 기준: 반경 500m에 편의점 15곳.");
	}

	@Test
	@DisplayName("여러 역에서 같은 동이 나오면 앞 역 것만 남기고, 반경이 없으면 500m로 찾는다")
	void dropsDuplicateDongs() {
		given(rentDealService.dongsAround(35.85, 128.49, 700, 4))
			.willReturn(List.of(dong("신당동", 35.855, 128.49), dong("호산동", 35.845, 128.48)));
		given(rentDealService.dongsAround(35.86, 128.47, 500, 4))
			.willReturn(List.of(dong("호산동", 35.845, 128.48), dong("파호동", 35.87, 128.46)));

		List<Place> places = splitter.split(List.of(
			new Place("계명대역 인근", 35.85, 128.49, 700, "가", null),
			new Place("강창역 인근", 35.86, 128.47, null, null, null)));

		assertThat(places).extracting(Place::placeName).containsExactly("신당동", "호산동", "파호동");
		assertThat(places.get(1).reason()).isEqualTo("계명대역 기준: 가");
		assertThat(places.get(2).reason()).isEqualTo("강창역 주변 동네");
		verify(rentDealService).dongsAround(35.86, 128.47, 500, 4);
	}

	@Test
	@DisplayName("좌표가 없거나, 동을 못 찾거나, 조회가 실패한 위치는 나누지 않고 그대로 둔다")
	void keepsPlaceWhenNoDong() {
		given(rentDealService.dongsAround(eq(35.1), anyDouble(), anyInt(), anyInt())).willReturn(List.of());
		given(rentDealService.dongsAround(eq(35.2), anyDouble(), anyInt(), anyInt()))
			.willThrow(new IllegalStateException("카카오 오류"));
		Place noCoordinate = new Place("어딘가", null, null, null, "이유", null);
		Place noDong = new Place("바다 위", 35.1, 128.1, 500, "이유", "1");
		Place failed = new Place("실패역 인근", 35.2, 128.2, 500, "이유", "2");

		assertThat(splitter.split(List.of(noCoordinate, noDong, failed))).containsExactly(noCoordinate, noDong, failed);
	}
}
