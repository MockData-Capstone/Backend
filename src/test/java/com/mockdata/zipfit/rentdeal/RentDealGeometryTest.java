package com.mockdata.zipfit.rentdeal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 법정동 경계 가운데 계산 */
class RentDealGeometryTest {

	@Test
	@DisplayName("가장 넓은 고리의 무게중심을 [위도, 경도]로 준다 (고리 방향과 상관없다)")
	void centerOfLargestRing() {
		List<double[]> small = List.of(new double[] {0, 0}, new double[] {0.001, 0}, new double[] {0, 0.001});
		List<double[]> big = List.of(new double[] {35.0, 128.0}, new double[] {35.0, 128.04},
			new double[] {35.02, 128.04}, new double[] {35.02, 128.0});

		double[] center = RentDealService.centerOf(List.of(small, big)).orElseThrow();
		assertThat(center[0]).isCloseTo(35.01, within(1e-9));
		assertThat(center[1]).isCloseTo(128.02, within(1e-9));
		assertThat(RentDealService.centerOf(List.of(big.reversed())).orElseThrow()[0]).isCloseTo(35.01, within(1e-9));
	}

	@Test
	@DisplayName("ㄷ자처럼 무게중심이 경계 밖이면 비어 있고, 경계가 없거나 점이 모자라도 비어 있다")
	void centerOutside() {
		// 가운데가 빈 ㄷ자: 위도 0~3, 경도 0~3에서 위도 1~2, 경도 1~3이 빠졌다
		List<double[]> u = List.of(new double[] {0, 0}, new double[] {0, 3}, new double[] {1, 3}, new double[] {1, 1},
			new double[] {2, 1}, new double[] {2, 3}, new double[] {3, 3}, new double[] {3, 0});

		assertThat(RentDealService.centerOf(List.of(u))).isEmpty();
		assertThat(RentDealService.contains(u, 0.5, 2)).isTrue();
		assertThat(RentDealService.contains(u, 1.5, 2)).isFalse();
		assertThat(RentDealService.centerOf(null)).isEmpty();
		assertThat(RentDealService.centerOf(List.of(List.of(new double[] {0, 0}, new double[] {1, 1})))).isEmpty();
	}
}
