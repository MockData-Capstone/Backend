package com.mockdata.zipfit.candidate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.mockdata.zipfit.ai.AiClient;
import com.mockdata.zipfit.ai.AiServerException;
import com.mockdata.zipfit.ai.dto.Confidence;
import com.mockdata.zipfit.ai.dto.VehicleAccess;
import com.mockdata.zipfit.ai.dto.VehicleAccessResponse;
import com.mockdata.zipfit.auth.AuthTestSupport;
import com.mockdata.zipfit.candidate.repository.CandidateRepository;
import com.mockdata.zipfit.candidate.service.CandidateService;
import com.mockdata.zipfit.candidate.service.LocationBackfillService;
import com.mockdata.zipfit.chat.service.ChatService;
import com.mockdata.zipfit.common.event.WorkspaceEvent;
import com.mockdata.zipfit.common.exception.ErrorCode;
import com.mockdata.zipfit.location.building.BuildingClient.Building;
import com.mockdata.zipfit.location.place.PlaceSearchClient.Place;
import com.mockdata.zipfit.recommendation.entity.Recommendation;
import com.mockdata.zipfit.recommendation.repository.AnalysisRepository;
import com.mockdata.zipfit.recommendation.repository.RecommendationRepository;
import com.mockdata.zipfit.rentdeal.AddressLocator.FoundAddress;
import com.mockdata.zipfit.rentdeal.RentDealException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.ResultActions;

/** CAND-01~04, LOC-03 */
@RecordApplicationEvents
class CandidateIntegrationTest extends AuthTestSupport {

	@MockitoSpyBean
	AiClient aiClient;
	@Autowired
	ChatService chatService;
	@Autowired
	CandidateRepository candidateRepository;
	@Autowired
	AnalysisRepository analysisRepository;
	@Autowired
	RecommendationRepository recommendationRepository;
	@Autowired
	ApplicationEvents events;
	@Autowired
	LocationBackfillService locationBackfillService;
	@Autowired
	CandidateService candidateService;

	@Test
	@DisplayName("CAND-01 추천 위치를 후보지로 추가하면 입지 정보를 산출하고, 같은 위치는 다시 추가할 수 없다")
	void add() throws Exception {
		Fixture f = analyzedWorkspace();

		add(f.host(), f.workspaceId(), f.recommendationIds().get(0))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.name").value("성수역 인근 주택가"))
			.andExpect(jsonPath("$.latitude").exists())
			.andExpect(jsonPath("$.addedBy.nickname").value("호스트"))
			.andExpect(jsonPath("$.location.slope.grade").exists())
			.andExpect(jsonPath("$.location.slope.estimated").value(true))
			.andExpect(jsonPath("$.location.vehicleAccess.access").exists())
			.andExpect(jsonPath("$.votes.agreeCount").value(0));
		add(f.guest(), f.workspaceId(), f.recommendationIds().get(0))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value(ErrorCode.DUPLICATE_CANDIDATE.name()));
		assertThat(eventTypes()).containsOnlyOnce(CandidateService.CANDIDATE_ADDED);

		mockMvc.perform(bearer(get("/api/workspaces/%d/recommendations".formatted(f.workspaceId())), f.guest()))
			.andExpect(jsonPath("$.items[0].addedAsCandidate").value(true))
			.andExpect(jsonPath("$.items[0].candidateId").exists())
			.andExpect(jsonPath("$.items[1].addedAsCandidate").value(false));
		mockMvc.perform(bearer(get("/api/workspaces/%d/candidates".formatted(f.workspaceId())), f.guest()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].location.slope.averagePercent").exists());
	}

	@Test
	@DisplayName("LOC-02 AI가 건물 외곽선으로 계산한 골목 폭을 저장하고 후보지 입지 정보로 돌려준다")
	void alleyWidth() throws Exception {
		Fixture f = analyzedWorkspace();
		doReturn(new VehicleAccessResponse(VehicleAccess.IMPOSSIBLE, "가장 좁은 곳이 약 2.4m", "건물 외곽선", Confidence.LOW, 2.4))
			.when(aiClient).estimateVehicleAccess(any());

		add(f.host(), f.workspaceId(), f.recommendationIds().get(0))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.location.vehicleAccess.access").value("IMPOSSIBLE"))
			.andExpect(jsonPath("$.location.vehicleAccess.widthMeters").value(2.4));
		mockMvc.perform(bearer(get("/api/workspaces/%d/candidates".formatted(f.workspaceId())), f.guest()))
			.andExpect(jsonPath("$.items[0].location.vehicleAccess.widthMeters").value(2.4));
	}

	@Test
	@DisplayName("CAND-01 좌표가 없거나 다른 Workspace의 추천 위치는 추가할 수 없다")
	void addRejected() throws Exception {
		Fixture f = analyzedWorkspace();
		Recommendation noCoordinates = recommendationRepository.save(new Recommendation(
			analysisRepository.findFirstByWorkspaceIdOrderByIdDesc(f.workspaceId()).orElseThrow(),
			"좌표 없는 곳", null, null, "이유", null));

		add(f.host(), f.workspaceId(), noCoordinates.getId())
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value(ErrorCode.NO_COORDINATES.name()));
		Long otherWorkspace = createWorkspace(f.host(), "다른방");
		add(f.host(), otherWorkspace, f.recommendationIds().get(0))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value(ErrorCode.RECOMMENDATION_NOT_FOUND.name()));
		String outsider = signupLocal("out@zipfit.com", "password1", "외부인").accessToken();
		add(outsider, f.workspaceId(), f.recommendationIds().get(0))
			.andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("CAND-01 검색한 집 주소를 후보지로 추가하면 건물 이름으로 저장하고 입지를 분석한다. 같은 주소는 다시 추가할 수 없다")
	void addByAddress() throws Exception {
		Fixture f = analyzedWorkspace();
		given(addressLocator.available()).willReturn(true);
		given(addressLocator.search("대구 남구 명덕로 100")).willReturn(Optional.of(new FoundAddress(
			35.8501, 128.5802, "대구 남구 대명동 1234-5", "대구 남구 명덕로 100", "대명빌라")));

		addAddress(f.host(), f.workspaceId(), "  대구 남구 명덕로 100 ")
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.name").value("대명빌라"))
			.andExpect(jsonPath("$.recommendationId").doesNotExist())
			.andExpect(jsonPath("$.latitude").value(35.8501))
			.andExpect(jsonPath("$.longitude").value(128.5802))
			.andExpect(jsonPath("$.addedBy.nickname").value("호스트"))
			.andExpect(jsonPath("$.location.vehicleAccess.access").exists());
		addAddress(f.guest(), f.workspaceId(), "대구 남구 명덕로 100")
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value(ErrorCode.DUPLICATE_CANDIDATE.name()));
		assertThat(eventTypes()).containsOnlyOnce(CandidateService.CANDIDATE_ADDED);
	}

	@Test
	@DisplayName("CAND-01 건물 이름이 없는 주소는 도로명 주소를 이름으로 쓴다")
	void addByAddressWithoutBuildingName() throws Exception {
		Fixture f = analyzedWorkspace();
		given(addressLocator.available()).willReturn(true);
		given(addressLocator.search("대명동 1234-6")).willReturn(Optional.of(new FoundAddress(
			35.8502, 128.5803, "대구 남구 대명동 1234-6", "대구 남구 명덕로 102", null)));

		addAddress(f.host(), f.workspaceId(), "대명동 1234-6")
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.name").value("대구 남구 명덕로 102"));
	}

	@Test
	@DisplayName("CAND-01 주소 추가: 못 찾은 주소 404, 카카오 실패 503, 둘 다·둘 다 없음·100자 초과 400, 멤버가 아니면 403")
	void addByAddressRejected() throws Exception {
		Fixture f = analyzedWorkspace();
		given(addressLocator.available()).willReturn(true);
		given(addressLocator.search("없는 주소")).willReturn(Optional.empty());
		given(addressLocator.search("카카오 장애")).willThrow(new RentDealException("down"));

		addAddress(f.host(), f.workspaceId(), "없는 주소")
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value(ErrorCode.ADDRESS_NOT_FOUND.name()));
		addAddress(f.host(), f.workspaceId(), "카카오 장애")
			.andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.code").value(ErrorCode.ADDRESS_SEARCH_UNAVAILABLE.name()));
		String path = "/api/workspaces/%d/candidates".formatted(f.workspaceId());
		mockMvc.perform(json(bearer(post(path), f.host()),
				"{\"recommendationId\":%d,\"address\":\"대명동\"}".formatted(f.recommendationIds().get(0))))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value(ErrorCode.INVALID_INPUT.name()));
		mockMvc.perform(json(bearer(post(path), f.host()), "{\"address\":\"  \"}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value(ErrorCode.INVALID_INPUT.name()));
		addAddress(f.host(), f.workspaceId(), "가".repeat(101))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value(ErrorCode.INVALID_INPUT.name()));
		String outsider = signupLocal("out@zipfit.com", "password1", "외부인").accessToken();
		addAddress(outsider, f.workspaceId(), "없는 주소")
			.andExpect(status().isForbidden());
		assertThat(candidateRepository.count()).isZero();
	}

	@Test
	@DisplayName("LOC 입지 분석에 실패한 항목은 비워 두고 후보지는 추가된다")
	void locationFailureIsolated() throws Exception {
		Fixture f = analyzedWorkspace();
		doThrow(new AiServerException("down")).when(aiClient).estimateSlope(any());

		add(f.host(), f.workspaceId(), f.recommendationIds().get(0))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.location.slope").doesNotExist())
			.andExpect(jsonPath("$.location.vehicleAccess.access").exists());
	}

	@Test
	@DisplayName("CAND-01 후보지는 입지 분석을 기다리지 않고 먼저 추가되고(analyzing), 분석이 끝나면 입지 정보가 채워진다")
	void addFirstAnalyzeLater() throws Exception {
		Fixture f = analyzedWorkspace();
		doAnswer(call -> {
			Thread.sleep(800);
			return call.callRealMethod();
		}).when(aiClient).estimateSlope(any());
		ReflectionTestUtils.setField(candidateService, "analyzeAsync", true);
		try {
			long started = System.nanoTime();
			Long candidateId = candidateIdOf(add(f.host(), f.workspaceId(), f.recommendationIds().get(0))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.location.analyzing").value(true))
				.andExpect(jsonPath("$.location.slope").doesNotExist()));
			assertThat((System.nanoTime() - started) / 1_000_000).isLessThan(700);
			mockMvc.perform(bearer(get("/api/candidates/" + candidateId), f.guest()))
				.andExpect(jsonPath("$.location.analyzing").value(true));

			String body = awaitAnalyzed(candidateId, f.guest());
			assertThat(JsonPath.<Object>read(body, "$.location.slope.grade")).isNotNull();
			assertThat(JsonPath.<Object>read(body, "$.location.vehicleAccess.access")).isNotNull();
			assertThat(candidateService.isLocationAnalyzing(candidateId)).isFalse();
		} finally {
			ReflectionTestUtils.setField(candidateService, "analyzeAsync", false);
		}
	}

	@Test
	@DisplayName("CAND-01 입지를 분석하는 동안 후보지가 제외되면 결과를 버리고 오류 없이 끝난다")
	void removedWhileAnalyzing() throws Exception {
		Fixture f = analyzedWorkspace();
		doAnswer(call -> {
			Thread.sleep(500);
			return call.callRealMethod();
		}).when(aiClient).estimateSlope(any());
		ReflectionTestUtils.setField(candidateService, "analyzeAsync", true);
		try {
			Long candidateId = candidateIdOf(add(f.host(), f.workspaceId(), f.recommendationIds().get(0))
				.andExpect(status().isCreated()));
			mockMvc.perform(bearer(delete("/api/candidates/" + candidateId), f.host()))
				.andExpect(status().is2xxSuccessful());

			Instant deadline = Instant.now().plusSeconds(5);
			while (candidateService.isLocationAnalyzing(candidateId)) {
				assertThat(Instant.now()).isBefore(deadline);
				Thread.sleep(50);
			}
			assertThat(candidateRepository.findById(candidateId)).isEmpty();
			add(f.host(), f.workspaceId(), f.recommendationIds().get(0)).andExpect(status().isCreated());
		} finally {
			ReflectionTestUtils.setField(candidateService, "analyzeAsync", false);
		}
	}

	@Test
	@DisplayName("LOC 입지 분석(경사도·진입성·일조)은 동시에 불러, 걸린 시간이 가장 느린 하나에 가깝다")
	void locationAnalysisRunsConcurrently() throws Exception {
		Fixture f = analyzedWorkspace();
		doAnswer(call -> {
			Thread.sleep(600);
			return call.callRealMethod();
		}).when(aiClient).estimateSlope(any());
		doAnswer(call -> {
			Thread.sleep(600);
			return call.callRealMethod();
		}).when(aiClient).estimateVehicleAccess(any());
		given(buildingClient.available()).willReturn(true);
		given(buildingClient.findBuildings(anyDouble(), anyDouble(), anyInt())).willAnswer(call -> {
			Thread.sleep(600);
			return List.of();
		});

		long started = System.nanoTime();
		add(f.host(), f.workspaceId(), f.recommendationIds().get(0))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.location.slope.grade").exists())
			.andExpect(jsonPath("$.location.vehicleAccess.access").exists())
			.andExpect(jsonPath("$.location.sunlight").exists());
		long elapsedMillis = (System.nanoTime() - started) / 1_000_000;

		// 순서대로 부르면 3 × 600ms = 1.8초 이상 걸린다.
		assertThat(elapsedMillis).isLessThan(1_500);
	}

	@Test
	@DisplayName("LOC-04 후보지를 추가하면 일조·소음을 추정해 입지 정보와 비교표에 함께 담는다")
	void sunlightAndNoise() throws Exception {
		Fixture f = analyzedWorkspace();
		given(placeSearchClient.available()).willReturn(true);
		given(placeSearchClient.searchCategory(eq("SW8"), anyDouble(), anyDouble(), anyInt()))
			.willReturn(List.of(new Place("성수역 2호선", "교통,수송 > 지하철,전철 > 수도권2호선", 120)));
		given(buildingClient.available()).willReturn(true);
		given(buildingClient.findBuildings(anyDouble(), anyDouble(), anyInt()))
			.willAnswer(call -> List.of(tallWallSouthOf(call.getArgument(0), call.getArgument(1))));

		Long candidateId = candidateIdOf(add(f.host(), f.workspaceId(), f.recommendationIds().get(0))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.location.sunlight.grade").value("INSUFFICIENT"))
			.andExpect(jsonPath("$.location.sunlight.totalMinutes").value(0))
			.andExpect(jsonPath("$.location.sunlight.estimated").value(true))
			.andExpect(jsonPath("$.location.noise.grade").value("MEDIUM"))
			.andExpect(jsonPath("$.location.noise.warnings[0].source").value("SUBWAY_STATION"))
			.andExpect(jsonPath("$.location.noise.warnings[0].distanceMeters").value(120))
			.andExpect(jsonPath("$.location.noise.warnings[0].message").value(
				"지하철역 '성수역 2호선'까지 120m — 역 주변 유동 인구 소음이 있을 수 있어요")));
		add(f.host(), f.workspaceId(), f.recommendationIds().get(1)).andExpect(status().isCreated());

		mockMvc.perform(bearer(get("/api/candidates/" + candidateId), f.guest()))
			.andExpect(jsonPath("$.location.noise.warnings.length()").value(1));
		mockMvc.perform(bearer(get("/api/workspaces/%d/comparisons".formatted(f.workspaceId())), f.guest()))
			.andExpect(jsonPath("$.items[0].sunlight.grade").value("INSUFFICIENT"))
			.andExpect(jsonPath("$.items[0].noise.grade").value("MEDIUM"));
	}

	@Test
	@DisplayName("LOC-04 일조 추정에 실패하거나 키가 없으면 그 항목만 비운다")
	void sunlightFailureIsolated() throws Exception {
		Fixture f = analyzedWorkspace();
		given(placeSearchClient.available()).willReturn(true);
		given(buildingClient.available()).willReturn(true);
		given(buildingClient.findBuildings(anyDouble(), anyDouble(), anyInt()))
			.willThrow(new IllegalStateException("브이월드 장애"));

		add(f.host(), f.workspaceId(), f.recommendationIds().get(0))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.location.sunlight").doesNotExist())
			.andExpect(jsonPath("$.location.noise.grade").value("LOW"))
			.andExpect(jsonPath("$.location.noise.warnings").isEmpty())
			.andExpect(jsonPath("$.location.slope.grade").exists());

		given(placeSearchClient.available()).willReturn(false);
		add(f.host(), f.workspaceId(), f.recommendationIds().get(1))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.location.noise").doesNotExist());
	}

	@Test
	@DisplayName("LOC-04 일조·소음이 비어 있는 후보지는 다시 추정해 빈 항목만 채운다")
	void backfillSunlightAndNoise() throws Exception {
		Fixture f = analyzedWorkspace();
		Long candidateId = candidateIdOf(add(f.host(), f.workspaceId(), f.recommendationIds().get(0))
			.andExpect(jsonPath("$.location.sunlight").doesNotExist())
			.andExpect(jsonPath("$.location.noise").doesNotExist()));

		given(placeSearchClient.available()).willReturn(true);
		given(buildingClient.available()).willReturn(true);
		given(buildingClient.findBuildings(anyDouble(), anyDouble(), anyInt()))
			.willThrow(new IllegalStateException("브이월드 장애"));
		assertThat(locationBackfillService.backfill()).isEqualTo(1);
		mockMvc.perform(bearer(get("/api/candidates/" + candidateId), f.guest()))
			.andExpect(jsonPath("$.location.sunlight").doesNotExist())
			.andExpect(jsonPath("$.location.noise.grade").value("LOW"))
			.andExpect(jsonPath("$.location.slope.grade").exists());

		given(placeSearchClient.searchCategory(eq("SW8"), anyDouble(), anyDouble(), anyInt()))
			.willReturn(List.of(new Place("성수역 2호선", "교통,수송 > 지하철,전철 > 수도권2호선", 120)));
		willAnswer(call -> List.of(tallWallSouthOf(call.getArgument(0), call.getArgument(1))))
			.given(buildingClient).findBuildings(anyDouble(), anyDouble(), anyInt());
		assertThat(locationBackfillService.backfill()).isEqualTo(1);
		mockMvc.perform(bearer(get("/api/candidates/" + candidateId), f.guest()))
			.andExpect(jsonPath("$.location.sunlight.grade").value("INSUFFICIENT"))
			.andExpect(jsonPath("$.location.noise.grade").value("LOW"));
		assertThat(locationBackfillService.backfill()).isZero();
	}

	/** 후보지 바로 남쪽(5~15m)에 동서로 200m 뻗은 60m 높이 건물. 동지 하루 종일 해를 가린다. */
	private static Building tallWallSouthOf(double latitude, double longitude) {
		double dLat = 1 / 110_574.0;
		double dLng = 1 / (111_320.0 * Math.cos(Math.toRadians(latitude)));
		return new Building(List.of(
			new double[] {longitude - 100 * dLng, latitude - 5 * dLat},
			new double[] {longitude + 100 * dLng, latitude - 5 * dLat},
			new double[] {longitude + 100 * dLng, latitude - 15 * dLat},
			new double[] {longitude - 100 * dLng, latitude - 15 * dLat}
		), 60);
	}

	@Test
	@DisplayName("CAND-04 멤버는 이름을 바꿀 수 있고, 비우면 바꿀 수 없다")
	void rename() throws Exception {
		Fixture f = analyzedWorkspace();
		Long candidateId = candidateIdOf(add(f.host(), f.workspaceId(), f.recommendationIds().get(0)));

		mockMvc.perform(json(bearer(patch("/api/candidates/" + candidateId), f.guest()), "{\"name\":\" 우리 1순위 \"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("우리 1순위"))
			.andExpect(jsonPath("$.placeName").value("성수역 인근 주택가"));
		mockMvc.perform(json(bearer(patch("/api/candidates/" + candidateId), f.guest()), "{\"name\":\" \"}"))
			.andExpect(status().isBadRequest());
		assertThat(eventTypes()).contains(CandidateService.CANDIDATE_UPDATED);
	}

	@Test
	@DisplayName("CAND-03 멤버면 누가 추가한 후보지든 제외할 수 있고, 그룹 밖 회원은 403, 이미 제외된 후보지는 404다")
	void remove() throws Exception {
		Fixture f = analyzedWorkspace();
		String third = joinedMember(f, "third@zipfit.com", "셋째");
		String outsider = signupLocal("out@zipfit.com", "password1", "외부인").accessToken();
		Long byGuest = candidateIdOf(add(f.guest(), f.workspaceId(), f.recommendationIds().get(0)));
		Long byGuest2 = candidateIdOf(add(f.guest(), f.workspaceId(), f.recommendationIds().get(1)));

		mockMvc.perform(bearer(delete("/api/candidates/" + byGuest), outsider))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value(ErrorCode.NOT_WORKSPACE_MEMBER.name()));
		// 추가하지 않은 일반 멤버도 제외할 수 있다
		mockMvc.perform(bearer(delete("/api/candidates/" + byGuest), third))
			.andExpect(status().isNoContent());
		mockMvc.perform(bearer(delete("/api/candidates/" + byGuest), f.guest()))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value(ErrorCode.CANDIDATE_NOT_FOUND.name()));
		mockMvc.perform(bearer(delete("/api/candidates/" + byGuest2), f.host()))
			.andExpect(status().isNoContent());
		assertThat(eventTypes()).contains(CandidateService.CANDIDATE_REMOVED);
		assertThat(candidateRepository.count()).isZero();
	}

	@Test
	@DisplayName("추가한 멤버가 탈퇴해도 후보지는 남고, Workspace를 삭제하면 함께 지워진다")
	void lifecycle() throws Exception {
		Fixture f = analyzedWorkspace();
		add(f.guest(), f.workspaceId(), f.recommendationIds().get(0)).andExpect(status().isCreated());

		mockMvc.perform(bearer(delete("/api/users/me"), f.guest())).andExpect(status().isNoContent());
		mockMvc.perform(bearer(get("/api/workspaces/%d/candidates".formatted(f.workspaceId())), f.host()))
			.andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].addedBy").doesNotExist());

		mockMvc.perform(bearer(delete("/api/workspaces/" + f.workspaceId()), f.host())).andExpect(status().isNoContent());
		assertThat(candidateRepository.count()).isZero();
		assertThat(analysisRepository.count()).isZero();
	}

	/** 호스트와 손님이 있고, 성수 대화로 분석이 끝난 Workspace */
	private Fixture analyzedWorkspace() throws Exception {
		String host = signupLocal("host@zipfit.com", "password1", "호스트").accessToken();
		Long workspaceId = createWorkspace(host, "후보지방");
		Fixture partial = new Fixture(host, null, workspaceId, List.of());
		String guest = joinedMember(partial, "guest@zipfit.com", "손님");
		Long hostId = userRepository.findByEmailAndPasswordIsNotNull("host@zipfit.com").orElseThrow().getId();
		chatService.send(workspaceId, hostId, "c-1", "성수 투룸 월세 60만");

		String path = "/api/workspaces/%d/recommendations".formatted(workspaceId);
		mockMvc.perform(bearer(post(path), host)).andExpect(status().isAccepted());
		Instant deadline = Instant.now().plusSeconds(5);
		String body;
		do {
			assertThat(Instant.now()).isBefore(deadline);
			Thread.sleep(50);
			body = mockMvc.perform(bearer(get(path), host)).andReturn().getResponse().getContentAsString();
		} while ("IN_PROGRESS".equals(JsonPath.read(body, "$.analysis.status")));
		List<Integer> ids = JsonPath.read(body, "$.items[*].recommendationId");
		return new Fixture(host, guest, workspaceId, ids.stream().map(Integer::longValue).toList());
	}

	private String joinedMember(Fixture f, String email, String nickname) throws Exception {
		String token = signupLocal(email, "password1", nickname).accessToken();
		String invitation = mockMvc.perform(bearer(post("/api/workspaces/%d/invitations".formatted(f.workspaceId())), f.host()))
			.andReturn().getResponse().getContentAsString();
		mockMvc.perform(bearer(post("/api/invitations/%s/accept".formatted(JsonPath.<String>read(invitation, "$.token"))), token))
			.andExpect(status().isOk());
		return token;
	}

	private Long createWorkspace(String token, String name) throws Exception {
		String body = mockMvc.perform(json(bearer(post("/api/workspaces"), token), "{\"name\":\"%s\"}".formatted(name)))
			.andReturn().getResponse().getContentAsString();
		return ((Number) JsonPath.read(body, "$.id")).longValue();
	}

	private ResultActions add(String token, Long workspaceId, Long recommendationId) throws Exception {
		return mockMvc.perform(json(bearer(post("/api/workspaces/%d/candidates".formatted(workspaceId)), token),
			"{\"recommendationId\":%d}".formatted(recommendationId)));
	}

	private ResultActions addAddress(String token, Long workspaceId, String address) throws Exception {
		return mockMvc.perform(json(bearer(post("/api/workspaces/%d/candidates".formatted(workspaceId)), token),
			"{\"address\":\"%s\"}".formatted(address)));
	}

	private static Long candidateIdOf(ResultActions result) throws Exception {
		return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.candidateId")).longValue();
	}

	/** 뒤에서 하는 입지 분석이 끝날 때까지 상세를 다시 읽는다. */
	private String awaitAnalyzed(Long candidateId, String token) throws Exception {
		Instant deadline = Instant.now().plusSeconds(5);
		String body;
		do {
			assertThat(Instant.now()).isBefore(deadline);
			Thread.sleep(50);
			body = mockMvc.perform(bearer(get("/api/candidates/" + candidateId), token))
				.andReturn().getResponse().getContentAsString();
		} while (Boolean.TRUE.equals(JsonPath.read(body, "$.location.analyzing")));
		return body;
	}

	private List<String> eventTypes() {
		return events.stream(WorkspaceEvent.class).map(WorkspaceEvent::type).toList();
	}

	private record Fixture(String host, String guest, Long workspaceId, List<Long> recommendationIds) {
	}
}
