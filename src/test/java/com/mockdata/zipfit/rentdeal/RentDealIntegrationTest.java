package com.mockdata.zipfit.rentdeal;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.mockdata.zipfit.rentdeal.AddressLocator.Region;
import com.mockdata.zipfit.rentdeal.RentDealSource.Record;
import com.mockdata.zipfit.support.ScenarioTestSupport;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** 추천 범위 안 전월세 실거래가 */
class RentDealIntegrationTest extends ScenarioTestSupport {

	private static final double LAT = 37.5445;
	private static final double LON = 127.0560;

	@MockitoBean
	RentDealSource source;
	@MockitoBean
	AddressLocator locator;

	private static Record deal(String dong, String jibun, String name, int deposit, int rent) {
		return new Record(HousingType.ROW_HOUSE, dong, jibun, name, deposit, rent, 29.5, 3, 2015,
			LocalDate.of(2026, 10, Integer.parseInt(jibun.split("-")[0]) % 28 + 1));
	}

	@Test
	@DisplayName("원 안의 법정동 계약만 좌표로 바꿔 돌려주고, 그룹 조건 범위 안인지와 매물 사이트 링크를 붙인다")
	void dealsInRange() throws Exception {
		Scenario s = analyzedWorkspace(); // 분석 초안: 월세 60 이하
		given(source.available()).willReturn(true);
		given(locator.available()).willReturn(true);
		given(locator.regionAt(anyDouble(), anyDouble()))
			.willReturn(Optional.of(new Region("11200", "서울특별시 성동구", "성수동2가")));
		// 이번 달에만 계약이 있다 (다른 달·오피스텔은 Mockito 기본값인 빈 목록)
		given(source.fetch(HousingType.ROW_HOUSE, "11200", YearMonth.now(ZoneId.of("Asia/Seoul")))).willReturn(List.of(
			deal("성수동2가", "10-1", "가까운빌라", 1000, 50),
			deal("성수동2가", "11-2", "비싼빌라", 1000, 80),
			deal("성수동2가", "12-3", "먼빌라", 500, 40),
			deal("성수동1가", "13-4", "다른동빌라", 500, 40)));
		given(locator.locate(anyString())).willReturn(Optional.empty());
		given(locator.locate("서울특별시 성동구 성수동2가 10-1")).willReturn(Optional.of(new double[] {LAT + 0.001, LON}));
		given(locator.locate("서울특별시 성동구 성수동2가 11-2")).willReturn(Optional.of(new double[] {LAT, LON + 0.001}));
		given(locator.locate("서울특별시 성동구 성수동2가 12-3")).willReturn(Optional.of(new double[] {LAT + 0.02, LON}));

		mockMvc.perform(bearer(get("/api/workspaces/%d/rent-deals".formatted(s.workspaceId()))
				.param("latitude", String.valueOf(LAT)).param("longitude", String.valueOf(LON)), s.guest()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.available").value(true))
			.andExpect(jsonPath("$.partial").value(false))
			.andExpect(jsonPath("$.links[?(@.site == 'NAVER_LAND')].url").value(
				contains(startsWith("https://fin.land.naver.com/map?center=127.056000-37.544500"))))
			.andExpect(jsonPath("$.deals", hasSize(2))) // 먼빌라(2km)·다른 동은 빠진다
			.andExpect(jsonPath("$.deals[?(@.name == '가까운빌라')].matchesCondition").value(contains(true)))
			.andExpect(jsonPath("$.deals[?(@.name == '비싼빌라')].matchesCondition").value(contains(false)))
			.andExpect(jsonPath("$.deals[?(@.name == '가까운빌라')].address").value(contains("성수동2가 10-1")))
			.andExpect(jsonPath("$.deals[?(@.name == '가까운빌라')].type").value(contains("연립다세대")))
			.andExpect(jsonPath("$.deals[?(@.name == '가까운빌라')].links[0].url").value(
				contains(startsWith("https://fin.land.naver.com/map?center=127.056000-37.545500"))));
	}

	@Test
	@DisplayName("서비스 키가 없으면 실거래가 없이 범위 중심의 매물 사이트 링크만 준다")
	void unavailable() throws Exception {
		Scenario s = analyzedWorkspace();
		given(source.available()).willReturn(false);

		mockMvc.perform(bearer(get("/api/workspaces/%d/rent-deals".formatted(s.workspaceId()))
				.param("latitude", String.valueOf(LAT)).param("longitude", String.valueOf(LON)), s.host()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.available").value(false))
			.andExpect(jsonPath("$.deals", hasSize(0)))
			.andExpect(jsonPath("$.links[*].site").value(contains("NAVER_LAND", "ZIGBANG")));

		Long other = createWorkspace(s.host(), "다른방");
		String outsider = signupLocal("outsider@zipfit.com", "password1", "외부인").accessToken();
		mockMvc.perform(bearer(get("/api/workspaces/%d/rent-deals".formatted(other))
				.param("latitude", String.valueOf(LAT)).param("longitude", String.valueOf(LON)), outsider))
			.andExpect(status().is4xxClientError());
	}
}
