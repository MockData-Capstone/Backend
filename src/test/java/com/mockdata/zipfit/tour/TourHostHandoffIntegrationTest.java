package com.mockdata.zipfit.tour;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.mockdata.zipfit.chat.socket.WorkspaceSessionRegistry;
import com.mockdata.zipfit.common.event.WorkspaceEvent;
import com.mockdata.zipfit.common.exception.BusinessException;
import com.mockdata.zipfit.common.exception.ErrorCode;
import com.mockdata.zipfit.support.ScenarioTestSupport;
import com.mockdata.zipfit.tour.dto.HostHandoffResponse;
import com.mockdata.zipfit.tour.entity.TourEnums.ConnectionState;
import com.mockdata.zipfit.tour.service.TourEvent;
import com.mockdata.zipfit.tour.service.TourScheduler;
import com.mockdata.zipfit.tour.service.TourService;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.ResultActions;

/** TOUR-11 호스트 넘기기 (손님이 시작해 호스트이고, 그룹 호스트·셋째가 참여한 투어) */
@RecordApplicationEvents
class TourHostHandoffIntegrationTest extends ScenarioTestSupport {

	@MockitoSpyBean
	WorkspaceSessionRegistry sessionRegistry;
	@Autowired
	TourService tourService;
	@Autowired
	TourScheduler tourScheduler;
	@Autowired
	ApplicationEvents events;

	String host;
	String guest;
	String third;
	Long workspaceId;
	Long hostId;
	Long guestId;
	Long thirdId;
	Long tourId;

	/** 손님(투어 호스트)과 그룹 호스트는 연결됨, 셋째는 아직 연결 중(CONNECTING) */
	@BeforeEach
	void setUp() throws Exception {
		doReturn(true).when(sessionRegistry).isConnected(anyLong(), anyLong());
		host = signupLocal("host@zipfit.com", "password1", "호스트").accessToken();
		workspaceId = createWorkspace(host, "투어방");
		guest = joinMember(host, workspaceId, "guest@zipfit.com", "손님");
		third = joinMember(host, workspaceId, "third@zipfit.com", "셋째");
		hostId = userIdOf("host@zipfit.com");
		guestId = userIdOf("guest@zipfit.com");
		thirdId = userIdOf("third@zipfit.com");
		String body = mockMvc.perform(bearer(post("/api/workspaces/%d/tours".formatted(workspaceId)), guest))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		tourId = ((Number) JsonPath.read(body, "$.tour.tourId")).longValue();
		join(host);
		join(third);
		tourService.reportConnectionState(tourId, guestId, ConnectionState.CONNECTED);
		tourService.reportConnectionState(tourId, hostId, ConnectionState.CONNECTED);
	}

	@Test
	@DisplayName("TOUR-11 지금 호스트만 요청하고, 대상은 지금 연결된 다른 참여자여야 하며, 요청만으로는 호스트가 바뀌지 않는다")
	void request() throws Exception {
		requestHandoff(host, thirdId)
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value(ErrorCode.ONLY_VISITOR_ALLOWED.name()));
		requestHandoff(guest, guestId)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value(ErrorCode.HOST_HANDOFF_TARGET_UNAVAILABLE.name()));
		// 셋째는 아직 연결 중, 999999는 참여하지 않은 회원
		requestHandoff(guest, thirdId)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value(ErrorCode.HOST_HANDOFF_TARGET_UNAVAILABLE.name()));
		requestHandoff(guest, 999_999L)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value(ErrorCode.HOST_HANDOFF_TARGET_UNAVAILABLE.name()));
		mockMvc.perform(json(bearer(post("/api/tours/%d/host-handoff".formatted(tourId)), guest), "{}"))
			.andExpect(status().isBadRequest());

		Instant before = Instant.now();
		String body = requestHandoff(guest, hostId)
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.tourId").value(tourId))
			.andExpect(jsonPath("$.from.userId").value(guestId))
			.andExpect(jsonPath("$.from.nickname").value("손님"))
			.andExpect(jsonPath("$.target.userId").value(hostId))
			.andExpect(jsonPath("$.target.nickname").value("호스트"))
			.andReturn().getResponse().getContentAsString();
		Instant expiresAt = Instant.parse(JsonPath.read(body, "$.expiresAt"));
		assertThat(expiresAt).isBetween(before.plusSeconds(60), Instant.now().plusSeconds(60));
		assertThat(events.stream(TourEvent.class).filter(e -> e.type().equals(TourEvent.HOST_HANDOFF_REQUESTED))
			.map(e -> ((HostHandoffResponse) e.data()).target().userId())).containsExactly(hostId);

		current().andExpect(jsonPath("$.tour.host.userId").value(guestId));
	}

	@Test
	@DisplayName("TOUR-11 대상이 수락하면 호스트와 역할이 바뀌고 알림이 가며, 넘긴 사람은 나갈 수 있고 종료는 새 호스트만 한다")
	void accept() throws Exception {
		requestHandoff(guest, hostId).andExpect(status().isCreated());
		acceptHandoff(third)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value(ErrorCode.NO_HOST_HANDOFF_REQUEST.name()));

		acceptHandoff(host)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.host.userId").value(hostId))
			.andExpect(jsonPath("$.host.nickname").value("호스트"))
			.andExpect(jsonPath("$.hostConnected").value(true))
			.andExpect(jsonPath("$.visitor.nickname").value("손님"))
			.andExpect(jsonPath("$.participants[?(@.nickname == '호스트')].role").value("VISITOR"))
			.andExpect(jsonPath("$.participants[?(@.nickname == '손님')].role").value("VIEWER"));
		acceptHandoff(host)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value(ErrorCode.NO_HOST_HANDOFF_REQUEST.name()));
		assertThat(events.stream(TourEvent.class).filter(e -> e.type().equals(TourEvent.HOST_CHANGED)).map(TourEvent::data))
			.containsExactly(new TourEvent.HostChanged(tourId, guestId, hostId, "호스트"));
		assertThat(events.stream(WorkspaceEvent.class).map(WorkspaceEvent::type)).contains(TourService.TOUR_HOST_CHANGED);

		// 넘긴 사람은 종료·재참여할 수 없고 나갈 수 있다. 새 호스트는 나가기 대신 종료한다.
		mockMvc.perform(bearer(delete("/api/tours/" + tourId), guest))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value(ErrorCode.ONLY_VISITOR_ALLOWED.name()));
		mockMvc.perform(bearer(post("/api/tours/%d/rejoin".formatted(tourId)), guest)).andExpect(status().isForbidden());
		mockMvc.perform(bearer(delete("/api/tours/%d/participants/me".formatted(tourId)), host))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value(ErrorCode.VISITOR_CANNOT_LEAVE.name()));
		mockMvc.perform(bearer(delete("/api/tours/%d/participants/me".formatted(tourId)), guest))
			.andExpect(status().isNoContent());
		mockMvc.perform(bearer(delete("/api/tours/" + tourId), host)).andExpect(status().isNoContent());
		mockMvc.perform(bearer(get("/api/workspaces/%d/tours".formatted(workspaceId)), third))
			.andExpect(jsonPath("$.items[0].endReason").value("VISITOR_ENDED"))
			.andExpect(jsonPath("$.items[0].visitor.nickname").value("손님"));
	}

	@Test
	@DisplayName("TOUR-11 거절하면 요청한 호스트에게만 알리고 그대로이며, 60초가 지났거나 새 요청으로 바뀐 요청은 수락할 수 없다")
	void rejectExpireReplace() throws Exception {
		requestHandoff(guest, hostId);
		rejectHandoff(third)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value(ErrorCode.NO_HOST_HANDOFF_REQUEST.name()));
		rejectHandoff(host).andExpect(status().isNoContent());
		assertThat(events.stream(TourEvent.class).filter(e -> e.type().equals(TourEvent.HOST_HANDOFF_REJECTED))
			.map(e -> ((HostHandoffResponse) e.data()).from().userId())).containsExactly(guestId);
		acceptHandoff(host).andExpect(status().isConflict());
		current().andExpect(jsonPath("$.tour.host.userId").value(guestId));

		// 요청 뒤 60초가 지난 시각이면 수락할 수 없다.
		requestHandoff(guest, hostId);
		assertThatThrownBy(() -> tourService.acceptHostHandoff(tourId, hostId, Instant.now().plusSeconds(61)))
			.isInstanceOfSatisfying(BusinessException.class,
				e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NO_HOST_HANDOFF_REQUEST));

		// 새로 요청하면 앞 요청을 받은 사람은 수락할 수 없다.
		tourService.reportConnectionState(tourId, thirdId, ConnectionState.CONNECTED);
		requestHandoff(guest, thirdId).andExpect(status().isCreated());
		acceptHandoff(host).andExpect(status().isConflict());
		acceptHandoff(third).andExpect(status().isOk()).andExpect(jsonPath("$.host.userId").value(thirdId));
	}

	@Test
	@DisplayName("TOUR-11 넘기면 끊김 대기가 풀리고, 이후 3분 대기는 새 호스트 기준이며 넘긴 사람이 끊기거나 그룹에서 나가도 이어진다")
	void newHostKeepsTourAlive() throws Exception {
		// 손님(호스트) 연결이 끊긴 채로 연결된 셋째에게 넘긴다.
		tourService.reportConnectionState(tourId, guestId, ConnectionState.DISCONNECTED);
		tourService.reportConnectionState(tourId, thirdId, ConnectionState.CONNECTED);
		requestHandoff(guest, thirdId).andExpect(status().isCreated());
		acceptHandoff(third).andExpect(status().isOk());
		tourScheduler.check(Instant.now().plus(Duration.ofMinutes(4)));
		current().andExpect(jsonPath("$.tour.status").value("IN_PROGRESS"));

		mockMvc.perform(bearer(delete("/api/workspaces/%d/members/%d".formatted(workspaceId, guestId)), host))
			.andExpect(status().isNoContent());
		current()
			.andExpect(jsonPath("$.tour.status").value("IN_PROGRESS"))
			.andExpect(jsonPath("$.tour.participantCount").value(2));

		tourService.reportConnectionState(tourId, thirdId, ConnectionState.DISCONNECTED);
		tourScheduler.check(Instant.now().plus(Duration.ofMinutes(4)));
		mockMvc.perform(bearer(get("/api/workspaces/%d/tours".formatted(workspaceId)), host))
			.andExpect(jsonPath("$.items[0].endReason").value("VISITOR_TIMEOUT"));
	}

	@Test
	@DisplayName("TOUR-11 넘겨받은 호스트가 그룹에서 나가면 투어가 끝난다")
	void newHostRemoved() throws Exception {
		tourService.reportConnectionState(tourId, thirdId, ConnectionState.CONNECTED);
		requestHandoff(guest, thirdId);
		acceptHandoff(third).andExpect(status().isOk());

		mockMvc.perform(bearer(delete("/api/workspaces/%d/members/%d".formatted(workspaceId, thirdId)), host))
			.andExpect(status().isNoContent());
		mockMvc.perform(bearer(get("/api/workspaces/%d/tours".formatted(workspaceId)), host))
			.andExpect(jsonPath("$.items[0].endReason").value("VISITOR_LEFT_WORKSPACE"));
		requestHandoff(guest, hostId)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value(ErrorCode.TOUR_NOT_IN_PROGRESS.name()));
	}

	private void join(String token) throws Exception {
		mockMvc.perform(bearer(post("/api/tours/%d/participants?recordingConsent=true".formatted(tourId)), token))
			.andExpect(status().isCreated());
	}

	private ResultActions current() throws Exception {
		return mockMvc.perform(bearer(get("/api/workspaces/%d/tours/current".formatted(workspaceId)), host));
	}

	private ResultActions requestHandoff(String token, Long targetUserId) throws Exception {
		return mockMvc.perform(json(bearer(post("/api/tours/%d/host-handoff".formatted(tourId)), token),
			"{\"targetUserId\":%d}".formatted(targetUserId)));
	}

	private ResultActions acceptHandoff(String token) throws Exception {
		return mockMvc.perform(bearer(post("/api/tours/%d/host-handoff/accept".formatted(tourId)), token));
	}

	private ResultActions rejectHandoff(String token) throws Exception {
		return mockMvc.perform(bearer(post("/api/tours/%d/host-handoff/reject".formatted(tourId)), token));
	}
}
