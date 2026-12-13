package com.mockdata.zipfit.location;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.mockdata.zipfit.ai.AiClient;
import com.mockdata.zipfit.ai.AiServerException;
import com.mockdata.zipfit.ai.dto.Confidence;
import com.mockdata.zipfit.ai.dto.ExtractedConditions;
import com.mockdata.zipfit.ai.dto.SlopeRequest;
import com.mockdata.zipfit.ai.dto.VehicleAccess;
import com.mockdata.zipfit.ai.dto.VehicleAccessRequest;
import com.mockdata.zipfit.ai.dto.VehicleAccessResponse;
import com.mockdata.zipfit.common.exception.ErrorCode;
import com.mockdata.zipfit.recommendation.service.RecommendationService;
import com.mockdata.zipfit.rentdeal.AddressLocator.FoundAddress;
import com.mockdata.zipfit.rentdeal.RentDealException;
import com.mockdata.zipfit.support.ScenarioTestSupport;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;

/** LOC-03 검색창에 넣은 주소의 입지 정보 */
class AddressLocationIntegrationTest extends ScenarioTestSupport {

	private static final String PATH = "/api/locations/analysis";
	private static final String QUERY = "대구 남구 대명동 1234-5";
	private static final FoundAddress FOUND = new FoundAddress(35.8501, 128.5802, "대구 남구 대명동 1234-5",
		"대구 남구 명덕로 100", "대명빌라");

	@MockitoSpyBean
	AiClient aiClient;
	@MockitoSpyBean
	RecommendationService recommendationService;

	private String token;

	@BeforeEach
	void signup() throws Exception {
		token = signupLocal("user@zipfit.com", "password1", "사용자").accessToken();
		given(addressLocator.available()).willReturn(true);
		given(addressLocator.search(anyString())).willReturn(Optional.empty());
		given(addressLocator.search(QUERY)).willReturn(Optional.of(FOUND));
	}

	private ResultActions search(String address) throws Exception {
		return mockMvc.perform(bearer(get(PATH).param("address", address), token));
	}

	@Test
	@DisplayName("주소를 좌표로 바꾸고 그 좌표로 경사도·차량 진입성을 계산해 돌려준다 (앞뒤 공백은 지운다)")
	void analyzeAddress() throws Exception {
		doReturn(new VehicleAccessResponse(VehicleAccess.IMPOSSIBLE, "도로접면 세로(불), 2층", "토지특성(도로접면)·건물 층수",
			Confidence.LOW, null)).when(aiClient).estimateVehicleAccess(any());

		search("  " + QUERY + " ")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.query").value(QUERY))
			.andExpect(jsonPath("$.address").value("대구 남구 대명동 1234-5"))
			.andExpect(jsonPath("$.roadAddress").value("대구 남구 명덕로 100"))
			.andExpect(jsonPath("$.placeName").value("대명빌라"))
			.andExpect(jsonPath("$.latitude").value(35.8501))
			.andExpect(jsonPath("$.longitude").value(128.5802))
			.andExpect(jsonPath("$.destinations").isEmpty())
			.andExpect(jsonPath("$.location.slope.destination").value("가장 가까운 지하철역"))
			.andExpect(jsonPath("$.location.slope.estimated").value(true))
			.andExpect(jsonPath("$.location.vehicleAccess.access").value("IMPOSSIBLE"))
			.andExpect(jsonPath("$.location.vehicleAccess.source").value("토지특성(도로접면)·건물 층수"))
			.andExpect(jsonPath("$.location.sunlight").doesNotExist())
			.andExpect(jsonPath("$.location.noise").doesNotExist());
		verify(aiClient).estimateVehicleAccess(new VehicleAccessRequest(35.8501, 128.5802));
		verify(aiClient).estimateSlope(new SlopeRequest(35.8501, 128.5802, List.of()));
	}

	@Test
	@DisplayName("workspaceId를 주면 그룹 대화에서 나온 목적지(최대 3곳)까지 경사를 잰다")
	void groupDestinations() throws Exception {
		Scenario s = analyzedWorkspace();
		doReturn(Optional.of(new ExtractedConditions("대명동", null, null, null, 60, null, null, null, List.of(),
			List.of("계명대학교", "반월당역", "동대구역", "대구역"), null, null)))
			.when(recommendationService).getLatestConditions(s.workspaceId());

		mockMvc.perform(bearer(get(PATH).param("address", QUERY).param("workspaceId", s.workspaceId().toString()),
				s.guest()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.destinations.length()").value(3))
			.andExpect(jsonPath("$.location.slope.destination").value("계명대학교"));
		verify(aiClient).estimateSlope(new SlopeRequest(35.8501, 128.5802, List.of("계명대학교", "반월당역", "동대구역")));
	}

	@Test
	@DisplayName("그룹 멤버가 아니면 workspaceId를 줄 수 없고, 주소 검색도 하지 않는다")
	void notMember() throws Exception {
		Scenario s = analyzedWorkspace();

		mockMvc.perform(bearer(get(PATH).param("address", QUERY).param("workspaceId", s.workspaceId().toString()), token))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value(ErrorCode.NOT_WORKSPACE_MEMBER.name()));
		verify(addressLocator, never()).search(anyString());
	}

	@Test
	@DisplayName("주소는 비어 있으면 안 되고 100자까지 받는다")
	void addressLength() throws Exception {
		search(" ").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value(ErrorCode.INVALID_INPUT.name()));
		mockMvc.perform(bearer(get(PATH), token)).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value(ErrorCode.INVALID_INPUT.name()));
		search("가".repeat(101)).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value(ErrorCode.INVALID_INPUT.name()));
		search("가".repeat(100)).andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value(ErrorCode.ADDRESS_NOT_FOUND.name()));
	}

	@Test
	@DisplayName("주소를 찾지 못하면 404, 입지 계산은 하지 않는다")
	void notFound() throws Exception {
		search("없는주소 999").andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value(ErrorCode.ADDRESS_NOT_FOUND.name()));
		verify(aiClient, never()).estimateVehicleAccess(any());
	}

	@Test
	@DisplayName("카카오 키가 없거나 카카오 호출에 실패하면 503")
	void searchUnavailable() throws Exception {
		given(addressLocator.search(QUERY)).willThrow(new RentDealException("카카오 주소 조회 실패"));
		search(QUERY).andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.code").value(ErrorCode.ADDRESS_SEARCH_UNAVAILABLE.name()));

		given(addressLocator.available()).willReturn(false);
		search(QUERY).andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.code").value(ErrorCode.ADDRESS_SEARCH_UNAVAILABLE.name()));
	}

	@Test
	@DisplayName("AI 서버가 실패한 항목은 비워 두고 나머지는 돌려준다")
	void aiFailureIsolated() throws Exception {
		doThrow(new AiServerException("down")).when(aiClient).estimateVehicleAccess(any());

		search(QUERY).andExpect(status().isOk())
			.andExpect(jsonPath("$.latitude").value(35.8501))
			.andExpect(jsonPath("$.location.vehicleAccess").doesNotExist())
			.andExpect(jsonPath("$.location.slope.grade").exists());
	}

	@Test
	@DisplayName("로그인하지 않으면 401")
	void unauthorized() throws Exception {
		mockMvc.perform(get(PATH).param("address", QUERY)).andExpect(status().isUnauthorized());
	}
}
