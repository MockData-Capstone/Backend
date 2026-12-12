package com.mockdata.zipfit.rentdeal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** 추천 범위 안 전월세 실거래가 */
class RentDealIntegrationTest extends ScenarioTestSupport {

	private static final double LAT = 37.5445;
	private static final double LON = 127.0560;

	@MockitoBean
	RentDealSource source;
	@MockitoBean
	DongBoundarySource boundaries;
	@Autowired
	RentDealService rentDealService;

	/** (lat, lon)에서 위·오른쪽으로 size만큼인 네모 경계 */
	private static Optional<List<List<double[]>>> square(double lat, double lon, double size) {
		return Optional.of(List.of(List.of(new double[] {lat, lon}, new double[] {lat + size, lon},
			new double[] {lat + size, lon + size}, new double[] {lat, lon + size})));
	}

	private static Record deal(String dong, String jibun, String name, int deposit, int rent) {
		return new Record(HousingType.ROW_HOUSE, dong, jibun, name, deposit, rent, 29.5, 3, 2015,
			LocalDate.of(2026, 10, Integer.parseInt(jibun.split("-")[0]) % 28 + 1));
	}

	@Test
	@DisplayName("범위 법정동 계약을 거리와 상관없이 좌표로 바꿔 돌려주고, 그룹 조건 범위 안인지와 매물 사이트 링크·동 경계를 붙인다")
	void dealsInRange() throws Exception {
		Scenario s = analyzedWorkspace(); // 분석 초안: 월세 60 이하
		given(source.available()).willReturn(true);
		given(addressLocator.available()).willReturn(true);
		given(addressLocator.regionAt(anyDouble(), anyDouble()))
			.willReturn(Optional.of(new Region("11200", "서울특별시 성동구", "성수동2가")));
		// 이번 달에만 계약이 있다 (다른 달·오피스텔은 Mockito 기본값인 빈 목록)
		given(source.fetch(HousingType.ROW_HOUSE, "11200", YearMonth.now(ZoneId.of("Asia/Seoul")))).willReturn(List.of(
			deal("성수동2가", "10-1", "가까운빌라", 1000, 50),
			deal("성수동2가", "11-2", "비싼빌라", 1000, 80),
			deal("성수동2가", "12-3", "먼빌라", 500, 40),
			deal("성수동1가", "13-4", "다른동빌라", 500, 40)));
		given(addressLocator.locate(anyString())).willReturn(Optional.empty());
		given(addressLocator.locate("서울특별시 성동구 성수동2가 10-1")).willReturn(Optional.of(new double[] {LAT + 0.001, LON}));
		given(addressLocator.locate("서울특별시 성동구 성수동2가 11-2")).willReturn(Optional.of(new double[] {LAT, LON + 0.001}));
		given(addressLocator.locate("서울특별시 성동구 성수동2가 12-3")).willReturn(Optional.of(new double[] {LAT + 0.02, LON}));
		given(boundaries.available()).willReturn(true);
		given(boundaries.boundaryAt(anyDouble(), anyDouble(), eq("성수동2가"))).willReturn(Optional.of(List.of(
			List.of(new double[] {LAT, LON}, new double[] {LAT + 0.01, LON}, new double[] {LAT, LON + 0.01}))));

		mockMvc.perform(bearer(get("/api/workspaces/%d/rent-deals".formatted(s.workspaceId()))
				.param("latitude", String.valueOf(LAT)).param("longitude", String.valueOf(LON)), s.guest()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.available").value(true))
			.andExpect(jsonPath("$.partial").value(false))
			.andExpect(jsonPath("$.links[?(@.site == 'NAVER_LAND')].url").value(
				contains(startsWith("https://fin.land.naver.com/map?center=127.056000-37.544500"))))
			.andExpect(jsonPath("$.deals", hasSize(3))) // 다른 동만 빠진다. 같은 동 먼빌라(2km)는 경계 안이라 남는다
			.andExpect(jsonPath("$.deals[?(@.name == '가까운빌라')].matchesCondition").value(contains(true)))
			.andExpect(jsonPath("$.deals[?(@.name == '비싼빌라')].matchesCondition").value(contains(false)))
			.andExpect(jsonPath("$.deals[?(@.name == '가까운빌라')].address").value(contains("성수동2가 10-1")))
			.andExpect(jsonPath("$.deals[?(@.name == '가까운빌라')].type").value(contains("연립다세대")))
			.andExpect(jsonPath("$.deals[?(@.name == '가까운빌라')].links[0].url").value(
				contains(startsWith("https://fin.land.naver.com/map?center=127.056000-37.545500"))))
			.andExpect(jsonPath("$.dongStats", hasSize(1)))
			.andExpect(jsonPath("$.dongStats[0].dong").value("성수동2가"))
			.andExpect(jsonPath("$.dongStats[0].count").value(0))
			.andExpect(jsonPath("$.dongStats[0].boundary", hasSize(1)))
			.andExpect(jsonPath("$.dongStats[0].boundary[0]", hasSize(3)))
			.andExpect(jsonPath("$.dongStats[0].boundary[0][1][0]").value(LAT + 0.01));
	}

	private static Record detached(String dong, int deposit, int rent, double area) {
		return new Record(HousingType.DETACHED, dong, null, "다가구", deposit, rent, area, null, 2010,
			LocalDate.of(2026, 10, 1));
	}

	@Test
	@DisplayName("단독·다가구는 지도에 찍지 않고 법정동별 건수·중간값·조건에 맞는 수로 묶는다")
	void dongStats() throws Exception {
		Scenario s = analyzedWorkspace(); // 분석 초안: 월세 60 이하
		given(source.available()).willReturn(true);
		given(addressLocator.available()).willReturn(true);
		// 법정동·실거래가는 서비스 메모리에 캐시되므로 다른 테스트와 겹치지 않는 좌표와 시군구를 쓴다
		double lat = 37.5430;
		double lon = 127.0690;
		given(addressLocator.regionAt(anyDouble(), anyDouble()))
			.willReturn(Optional.of(new Region("11215", "서울특별시 광진구", "화양동")));
		given(source.fetch(HousingType.DETACHED, "11215", YearMonth.now(ZoneId.of("Asia/Seoul")))).willReturn(List.of(
			detached("화양동", 300, 30, 20),
			detached("화양동", 500, 40, 30),
			detached("화양동", 1000, 70, 50),
			detached("화양동", 20000, 0, 60),
			detached("자양동", 300, 30, 20)));
		given(addressLocator.locate(anyString())).willReturn(Optional.empty());
		given(addressLocator.locate("서울특별시 광진구 화양동")).willReturn(Optional.of(new double[] {lat, lon}));

		mockMvc.perform(bearer(get("/api/workspaces/%d/rent-deals".formatted(s.workspaceId()))
				.param("latitude", String.valueOf(lat)).param("longitude", String.valueOf(lon)), s.guest()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.deals", hasSize(0)))
			.andExpect(jsonPath("$.dongStats", hasSize(1)))
			.andExpect(jsonPath("$.dongStats[0].dong").value("화양동"))
			.andExpect(jsonPath("$.dongStats[0].latitude").value(lat))
			.andExpect(jsonPath("$.dongStats[0].count").value(4)) // 다른 동은 빠진다
			.andExpect(jsonPath("$.dongStats[0].jeonseCount").value(1))
			.andExpect(jsonPath("$.dongStats[0].matchingCount").value(3)) // 월세 70만 빠진다
			.andExpect(jsonPath("$.dongStats[0].monthly.count").value(3))
			.andExpect(jsonPath("$.dongStats[0].monthly.medianDeposit").value(500))
			.andExpect(jsonPath("$.dongStats[0].monthly.medianMonthlyRent").value(40))
			.andExpect(jsonPath("$.dongStats[0].oneRoom.count").value(2)) // 33㎡ 이하
			.andExpect(jsonPath("$.dongStats[0].oneRoom.medianMonthlyRent").value(35))
			.andExpect(jsonPath("$.dongStats[0].boundary").doesNotExist()); // 경계 키가 없으면(available false) null
	}

	@Test
	@DisplayName("동 경계 조회가 실패해도 실거래가는 그대로 주고, 경계만 null로 둔다")
	void boundaryFailure() throws Exception {
		Scenario s = analyzedWorkspace();
		given(source.available()).willReturn(true);
		given(addressLocator.available()).willReturn(true);
		// 다른 테스트와 캐시가 겹치지 않는 좌표·시군구
		double lat = 35.8535;
		double lon = 128.4888;
		given(addressLocator.regionAt(anyDouble(), anyDouble()))
			.willReturn(Optional.of(new Region("27290", "대구광역시 달서구", "신당동")));
		given(addressLocator.locate(anyString())).willReturn(Optional.empty());
		given(boundaries.available()).willReturn(true);
		given(boundaries.boundaryAt(anyDouble(), anyDouble(), anyString()))
			.willThrow(new RentDealException("브이월드 법정동 경계 조회 실패"));

		mockMvc.perform(bearer(get("/api/workspaces/%d/rent-deals".formatted(s.workspaceId()))
				.param("latitude", String.valueOf(lat)).param("longitude", String.valueOf(lon)), s.guest()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.available").value(true))
			.andExpect(jsonPath("$.partial").value(false))
			.andExpect(jsonPath("$.dongStats", hasSize(1)))
			.andExpect(jsonPath("$.dongStats[0].dong").value("신당동"))
			.andExpect(jsonPath("$.dongStats[0].boundary").doesNotExist());
	}

	@Test
	@DisplayName("singleDong이면 위치가 속한 법정동 하나만 보고, 동 위치는 경계 가운데다")
	void singleDong() throws Exception {
		Scenario s = analyzedWorkspace();
		given(source.available()).willReturn(true);
		given(addressLocator.available()).willReturn(true);
		// 다른 테스트와 캐시가 겹치지 않는 좌표·시군구. 위치 지점만 신당동, 둘레는 호산동이다
		double lat = 35.8600;
		double lon = 128.4700;
		given(addressLocator.regionAt(anyDouble(), anyDouble())).willAnswer(inv ->
			Optional.of(new Region("27291", "대구광역시 달서구", inv.getArgument(0, Double.class) == lat ? "신당동" : "호산동")));
		given(addressLocator.locate(anyString())).willReturn(Optional.of(new double[] {lat, lon}));
		given(boundaries.available()).willReturn(true);
		given(boundaries.boundaryAt(anyDouble(), anyDouble(), eq("신당동"))).willReturn(square(lat - 0.004, lon - 0.004, 0.01));
		given(boundaries.boundaryAt(anyDouble(), anyDouble(), eq("호산동"))).willReturn(square(lat - 0.02, lon, 0.01));

		mockMvc.perform(bearer(get("/api/workspaces/%d/rent-deals".formatted(s.workspaceId()))
				.param("latitude", String.valueOf(lat)).param("longitude", String.valueOf(lon))
				.param("singleDong", "true"), s.guest()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.dongStats", hasSize(1)))
			.andExpect(jsonPath("$.dongStats[0].dong").value("신당동"))
			.andExpect(jsonPath("$.dongStats[0].latitude").value(closeTo(lat + 0.001, 1e-9)))
			.andExpect(jsonPath("$.dongStats[0].longitude").value(closeTo(lon + 0.001, 1e-9)));

		mockMvc.perform(bearer(get("/api/workspaces/%d/rent-deals".formatted(s.workspaceId()))
				.param("latitude", String.valueOf(lat)).param("longitude", String.valueOf(lon)), s.guest()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.dongStats[*].dong").value(contains("신당동", "호산동")));
	}

	@Test
	@DisplayName("주변 법정동은 위치가 속한 동이 먼저, 나머지는 동 가운데가 가까운 순이고 개수를 자른다")
	void dongsAround() {
		given(addressLocator.available()).willReturn(true);
		double lat = 35.8700;
		double lon = 128.4800;
		// 위치 지점은 가동, 북쪽 둘레는 나동(가운데 약 1.1km), 남쪽 둘레는 다동(가운데 약 440m),
		// 나머지 둘레는 라동(경계가 없어 동쪽 둘레 표본 500m를 가운데로 쓴다)
		given(addressLocator.regionAt(anyDouble(), anyDouble())).willAnswer(inv -> {
			double la = inv.getArgument(0, Double.class);
			double lo = inv.getArgument(1, Double.class);
			String dong = la == lat && lo == lon ? "가동" : la > lat + 0.004 ? "나동" : la < lat - 0.004 ? "다동" : "라동";
			return Optional.of(new Region("27292", "대구광역시 달서구", dong));
		});
		given(addressLocator.locate(anyString())).willReturn(Optional.empty());
		given(boundaries.available()).willReturn(true);
		given(boundaries.boundaryAt(anyDouble(), anyDouble(), eq("가동"))).willReturn(square(lat - 0.002, lon - 0.002, 0.004));
		given(boundaries.boundaryAt(anyDouble(), anyDouble(), eq("나동"))).willReturn(square(lat + 0.01, lon, 0.01));
		given(boundaries.boundaryAt(anyDouble(), anyDouble(), eq("다동"))).willReturn(square(lat - 0.005, lon - 0.001, 0.002));
		given(boundaries.boundaryAt(anyDouble(), anyDouble(), eq("라동"))).willReturn(Optional.empty());

		List<RentDealService.DongArea> areas = rentDealService.dongsAround(lat, lon, 500, 3);

		assertThat(areas).extracting(RentDealService.DongArea::dong).containsExactly("가동", "다동", "라동");
		assertThat(areas.get(0).address()).isEqualTo("대구광역시 달서구 가동");
		assertThat(areas.get(1).latitude()).isCloseTo(lat - 0.004, within(1e-9));
		assertThat(rentDealService.dongsAround(lat, lon, 500, 4)).extracting(RentDealService.DongArea::dong)
			.containsExactly("가동", "다동", "라동", "나동");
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
			.andExpect(jsonPath("$.dongStats", hasSize(0)))
			.andExpect(jsonPath("$.links[*].site").value(contains("NAVER_LAND", "DABANG")));

		Long other = createWorkspace(s.host(), "다른방");
		String outsider = signupLocal("outsider@zipfit.com", "password1", "외부인").accessToken();
		mockMvc.perform(bearer(get("/api/workspaces/%d/rent-deals".formatted(other))
				.param("latitude", String.valueOf(LAT)).param("longitude", String.valueOf(LON)), outsider))
			.andExpect(status().is4xxClientError());
	}
}
