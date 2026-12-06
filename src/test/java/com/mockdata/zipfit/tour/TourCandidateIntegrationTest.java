package com.mockdata.zipfit.tour;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.mockdata.zipfit.candidate.repository.CandidateRepository;
import com.mockdata.zipfit.chat.socket.WorkspaceSessionRegistry;
import com.mockdata.zipfit.common.exception.ErrorCode;
import com.mockdata.zipfit.support.ScenarioTestSupport;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;

/** TOUR-10 볼 후보지를 골라 투어를 시작하고, 투어·이력·시작 알림에 그 후보지가 남는다. */
class TourCandidateIntegrationTest extends ScenarioTestSupport {

	@MockitoSpyBean
	WorkspaceSessionRegistry sessionRegistry;
	@Autowired
	CandidateRepository candidateRepository;

	Scenario scenario;
	List<Long> candidateIds;

	/** 분석이 끝나 후보지 2곳이 있는 Workspace (호스트·손님) */
	@BeforeEach
	void setUp() throws Exception {
		doReturn(true).when(sessionRegistry).isConnected(anyLong(), anyLong());
		scenario = analyzedWorkspace();
		candidateIds = addCandidates(scenario, 2);
	}

	@Test
	@DisplayName("고른 후보지가 투어·이력에 남고, 투어 중 후보지가 지워져도 시작 때 이름을 보여 준다")
	void startWithCandidate() throws Exception {
		Long candidateId = candidateIds.get(1);
		String name = candidateRepository.findById(candidateId).orElseThrow().getName();

		Long tourId = tourIdOf(startTour(scenario.guest(), "{\"candidateId\":%d}".formatted(candidateId))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.tour.candidate.candidateId").value(candidateId))
			.andExpect(jsonPath("$.tour.candidate.name").value(name))
			.andExpect(jsonPath("$.tour.gameId").value((Object) null)));
		assertThat(tourStartedMessages(scenario.host())).containsExactly("손님님이 '%s' 실시간 투어를 시작했습니다.".formatted(name));
		assertThat(tourStartedMessages(scenario.guest())).isEmpty();

		mockMvc.perform(bearer(delete("/api/candidates/" + candidateId), scenario.host()))
			.andExpect(status().isNoContent());
		currentTour()
			.andExpect(jsonPath("$.tour.candidate.candidateId").value(candidateId))
			.andExpect(jsonPath("$.tour.candidate.name").value(name));

		mockMvc.perform(bearer(delete("/api/tours/" + tourId), scenario.guest())).andExpect(status().isNoContent());
		mockMvc.perform(bearer(get("/api/workspaces/%d/tours".formatted(scenario.workspaceId())), scenario.host()))
			.andExpect(jsonPath("$.items[0].tourId").value(tourId))
			.andExpect(jsonPath("$.items[0].candidate.candidateId").value(candidateId))
			.andExpect(jsonPath("$.items[0].candidate.name").value(name));
	}

	@Test
	@DisplayName("본문이 없거나 candidateId가 없으면 후보지 없이 시작한다")
	void startWithoutCandidate() throws Exception {
		Long tourId = tourIdOf(startTour(scenario.guest(), "{}")
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.tour.candidate").value((Object) null)));
		mockMvc.perform(bearer(delete("/api/tours/" + tourId), scenario.guest())).andExpect(status().isNoContent());

		mockMvc.perform(bearer(post("/api/workspaces/%d/tours".formatted(scenario.workspaceId())), scenario.host()))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.tour.candidate").value((Object) null));
		mockMvc.perform(bearer(get("/api/workspaces/%d/tours".formatted(scenario.workspaceId())), scenario.host()))
			.andExpect(jsonPath("$.items[0].candidate").value((Object) null));

		// 후보지 없이 시작한 알림은 지금 문구 그대로다.
		assertThat(tourStartedMessages(scenario.host())).containsExactly("손님님이 실시간 투어를 시작했습니다.");
		assertThat(tourStartedMessages(scenario.guest())).containsExactly("호스트님이 실시간 투어를 시작했습니다.");
	}

	@Test
	@DisplayName("다른 그룹의 후보지·없는 후보지는 404, 0 이하 ID는 400이고 투어를 만들지 않는다")
	void rejectsWrongCandidate() throws Exception {
		Long otherWorkspaceId = createWorkspace(scenario.guest(), "다른방");
		mockMvc.perform(json(bearer(post("/api/workspaces/%d/tours".formatted(otherWorkspaceId)), scenario.guest()),
				"{\"candidateId\":%d}".formatted(candidateIds.get(0))))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value(ErrorCode.CANDIDATE_NOT_FOUND.name()));

		startTour(scenario.guest(), "{\"candidateId\":%d}".formatted(Long.MAX_VALUE))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value(ErrorCode.CANDIDATE_NOT_FOUND.name()));
		startTour(scenario.guest(), "{\"candidateId\":0}")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value(ErrorCode.INVALID_INPUT.name()));

		currentTour().andExpect(jsonPath("$.tour").value((Object) null));
		mockMvc.perform(bearer(get("/api/workspaces/%d/tours/current".formatted(otherWorkspaceId)), scenario.guest()))
			.andExpect(jsonPath("$.tour").value((Object) null));
	}

	private ResultActions startTour(String token, String body) throws Exception {
		return mockMvc.perform(json(bearer(post("/api/workspaces/%d/tours".formatted(scenario.workspaceId())), token), body));
	}

	private List<String> tourStartedMessages(String token) throws Exception {
		String body = mockMvc.perform(bearer(get("/api/notifications"), token))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.items[?(@.type == 'TOUR_STARTED')].message");
	}

	private ResultActions currentTour() throws Exception {
		return mockMvc.perform(bearer(get("/api/workspaces/%d/tours/current".formatted(scenario.workspaceId())),
			scenario.host()));
	}

	private static Long tourIdOf(ResultActions result) throws Exception {
		return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.tour.tourId")).longValue();
	}
}
