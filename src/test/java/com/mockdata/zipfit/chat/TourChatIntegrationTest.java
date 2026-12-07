package com.mockdata.zipfit.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.mockdata.zipfit.ai.AiClient;
import com.mockdata.zipfit.ai.dto.AiRecommendationRequest;
import com.mockdata.zipfit.chat.repository.ChatMessageRepository;
import com.mockdata.zipfit.chat.service.ChatService;
import com.mockdata.zipfit.common.exception.BusinessException;
import com.mockdata.zipfit.common.exception.ErrorCode;
import com.mockdata.zipfit.support.ScenarioTestSupport;
import com.mockdata.zipfit.support.TestSocket;
import java.util.List;
import com.mockdata.zipfit.tour.entity.TourEnums.ConnectionState;
import com.mockdata.zipfit.tour.service.TourService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** 집보기 대화: 집보기 화면에서 보낸 메시지를 그룹 대화에 투어 ID와 함께 저장한다 (CHAT-01·02) */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TourChatIntegrationTest extends ScenarioTestSupport {

	@Value("${local.server.port}")
	int port;
	@Autowired
	ChatMessageRepository messageRepository;
	@Autowired
	JdbcTemplate jdbcTemplate;
	@Autowired
	TourService tourService;
	@MockitoSpyBean
	AiClient aiClient;

	Scenario scenario;
	String third;
	Long hostId;
	Long guestId;
	Long thirdId;
	Long candidateId;
	/** 호스트가 후보지를 골라 시작하고 손님이 참여한 투어 (셋째는 참여하지 않음) */
	Long tourId;

	@BeforeEach
	void setUp() throws Exception {
		scenario = analyzedWorkspace();
		third = joinMember(scenario.host(), scenario.workspaceId(), "third@zipfit.com", "셋째");
		hostId = userIdOf("host@zipfit.com");
		guestId = userIdOf("guest@zipfit.com");
		thirdId = userIdOf("third@zipfit.com");
		candidateId = addCandidates(scenario, 1).getFirst();
		tourId = startTour(scenario.host(), scenario.workspaceId(), candidateId);
		mockMvc.perform(bearer(post("/api/tours/%d/participants?recordingConsent=true".formatted(tourId)), scenario.guest()))
			.andExpect(status().isCreated());
	}

	@Test
	@DisplayName("B1 참여자가 집보기 화면에서 보낸 메시지는 투어 ID를 붙여 저장하고, 멤버 전원에게 집보기 정보와 함께 보낸다")
	void sendsTourMessage() throws Exception {
		TestSocket guestSocket = connect(scenario.guest());
		TestSocket thirdSocket = connect(third);

		guestSocket.send("""
			{"type":"CHAT_SEND","data":{"clientMessageId":"t-1","content":"여기 창문 크다","tourId":%d}}""".formatted(tourId));

		String received = thirdSocket.nextOfType("CHAT_MESSAGE");
		assertThat(JsonPath.<String>read(received, "$.data.content")).isEqualTo("여기 창문 크다");
		assertThat(JsonPath.<Integer>read(received, "$.data.tour.tourId")).isEqualTo(tourId.intValue());
		assertThat(JsonPath.<String>read(received, "$.data.tour.visitor.nickname")).isEqualTo("호스트");
		assertThat(JsonPath.<Integer>read(received, "$.data.tour.candidate.candidateId")).isEqualTo(candidateId.intValue());
		assertThat(JsonPath.<String>read(received, "$.data.tour.candidate.name")).isNotBlank();
		assertThat(jdbcTemplate.queryForObject("select tour_id from chat_message where client_message_id = 't-1'", Long.class))
			.isEqualTo(tourId);

		// 그룹 화면에서 보낸 메시지는 tourId 없이 저장되고, 기록 조회는 둘을 구분해 준다.
		chatService.send(scenario.workspaceId(), thirdId, "g-1", "잘 보고 와");
		mockMvc.perform(bearer(get("/api/workspaces/%d/messages".formatted(scenario.workspaceId())), third))
			.andExpect(jsonPath("$.items[-2].clientMessageId").value("t-1"))
			.andExpect(jsonPath("$.items[-2].tour.tourId").value(tourId))
			.andExpect(jsonPath("$.items[-2].tour.visitor.userId").value(hostId))
			.andExpect(jsonPath("$.items[-1].clientMessageId").value("g-1"))
			.andExpect(jsonPath("$.items[-1].tour").doesNotExist());
		guestSocket.close();
		thirdSocket.close();
	}

	@Test
	@DisplayName("B1 호스트를 넘겨도 집보기 정보의 이름은 시작한 사람이고, 후보지 없이 시작한 투어는 candidate가 비어 있다")
	void tagKeepsStarter() throws Exception {
		tourService.reportConnectionState(tourId, guestId, ConnectionState.CONNECTED);
		mockMvc.perform(json(bearer(post("/api/tours/%d/host-handoff".formatted(tourId)), scenario.host()),
			"{\"targetUserId\":%d}".formatted(guestId))).andExpect(status().isCreated());
		mockMvc.perform(bearer(post("/api/tours/%d/host-handoff/accept".formatted(tourId)), scenario.guest()))
			.andExpect(status().isOk());

		ChatService.SendResult handedOver = chatService.send(scenario.workspaceId(), guestId, "t-1", "이제 제가 찍어요", tourId);
		assertThat(handedOver.message().tour().visitor().nickname()).isEqualTo("호스트");

		mockMvc.perform(bearer(delete("/api/tours/" + tourId), scenario.guest())).andExpect(status().isNoContent());
		Long noCandidateTour = startTour(scenario.guest(), scenario.workspaceId(), null);
		ChatService.SendResult result = chatService.send(scenario.workspaceId(), guestId, "t-2", "후보지 없이 왔어", noCandidateTour);

		assertThat(result.message().tour().tourId()).isEqualTo(noCandidateTour);
		assertThat(result.message().tour().visitor().nickname()).isEqualTo("손님");
		assertThat(result.message().tour().candidate()).isNull();
	}

	@Test
	@DisplayName("B2 참여하지 않았거나 나간 사람, 끝난 투어, 다른 그룹·없는 투어로는 집보기 메시지를 보낼 수 없다")
	void rejectsNonParticipants() throws Exception {
		assertSendFails(thirdId, tourId, ErrorCode.NOT_TOUR_PARTICIPANT);
		assertSendFails(guestId, 999_999L, ErrorCode.TOUR_NOT_FOUND);

		// 다른 그룹의 진행 중인 투어 (손님은 그 그룹 멤버이자 참여자지만 이 그룹 대화에는 붙일 수 없다)
		Long otherWorkspace = createWorkspace(scenario.guest(), "다른방");
		Long otherTour = startTour(scenario.guest(), otherWorkspace, null);
		assertSendFails(guestId, otherTour, ErrorCode.TOUR_NOT_FOUND);

		mockMvc.perform(bearer(delete("/api/tours/%d/participants/me".formatted(tourId)), scenario.guest()))
			.andExpect(status().isNoContent());
		assertSendFails(guestId, tourId, ErrorCode.NOT_TOUR_PARTICIPANT);

		mockMvc.perform(bearer(delete("/api/tours/" + tourId), scenario.host())).andExpect(status().isNoContent());
		assertSendFails(hostId, tourId, ErrorCode.TOUR_NOT_IN_PROGRESS);

		// 소켓으로 보내도 보낸 연결에만 ERROR로 알리고 연결은 유지한다.
		TestSocket thirdSocket = connect(third);
		thirdSocket.send("""
			{"type":"CHAT_SEND","data":{"clientMessageId":"t-9","content":"나도","tourId":%d}}""".formatted(tourId));
		String error = thirdSocket.nextOfType("ERROR");
		assertThat(JsonPath.<String>read(error, "$.data.code")).isEqualTo(ErrorCode.TOUR_NOT_IN_PROGRESS.name());
		assertThat(JsonPath.<String>read(error, "$.data.requestId")).isEqualTo("t-9");
		thirdSocket.send("""
			{"type":"CHAT_SEND","data":{"clientMessageId":"g-1","content":"다음엔 같이 가요"}}""");
		assertThat(JsonPath.<String>read(thirdSocket.nextOfType("CHAT_MESSAGE"), "$.data.clientMessageId")).isEqualTo("g-1");
		assertThat(messageRepository.count()).isEqualTo(2);
		thirdSocket.close();
	}

	@Test
	@DisplayName("B7 AI 분석에 집보기 대화도 넣고, 앞에 [집보기]를 붙인다 (후보지 이름은 넣지 않는다)")
	void analysisIncludesTourMessages() throws Exception {
		String candidateName = jdbcTemplate.queryForObject("select name from candidate where id = ?", String.class, candidateId);
		chatService.send(scenario.workspaceId(), guestId, "t-1", "여기 월세 55래", tourId);
		chatService.send(scenario.workspaceId(), thirdId, "g-1", "좋아 보인다");
		mockMvc.perform(bearer(delete("/api/tours/" + tourId), scenario.host())).andExpect(status().isNoContent());
		Long noCandidateTour = startTour(scenario.guest(), scenario.workspaceId(), null);
		chatService.send(scenario.workspaceId(), guestId, "t-2", "역에서 걸어서 7분", noCandidateTour);

		String path = "/api/workspaces/%d/recommendations".formatted(scenario.workspaceId());
		mockMvc.perform(bearer(post(path), scenario.host())).andExpect(status().isAccepted());
		ArgumentCaptor<AiRecommendationRequest> request = ArgumentCaptor.forClass(AiRecommendationRequest.class);
		verify(aiClient, timeout(5000).times(2)).recommend(request.capture());

		List<String> contents = request.getValue().messages().stream().map(AiRecommendationRequest.Message::content).toList();
		assertThat(contents).endsWith("[집보기] 여기 월세 55래", "좋아 보인다", "[집보기] 역에서 걸어서 7분");
		assertThat(contents).noneMatch(content -> content.contains(candidateName));
		assertThat(request.getValue().messages().stream().map(AiRecommendationRequest.Message::speaker).toList())
			.doesNotContain("손님", "셋째");
	}

	private void assertSendFails(Long userId, Long tour, ErrorCode expected) {
		long before = messageRepository.count();
		assertThatThrownBy(() -> chatService.send(scenario.workspaceId(), userId, "x-" + System.nanoTime(), "메시지", tour))
			.isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getErrorCode()).isEqualTo(expected));
		assertThat(messageRepository.count()).isEqualTo(before);
	}

	private Long startTour(String token, Long workspaceId, Long candidate) throws Exception {
		String body = mockMvc.perform(json(bearer(post("/api/workspaces/%d/tours".formatted(workspaceId)), token),
				candidate == null ? "{}" : "{\"candidateId\":%d}".formatted(candidate)))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		return ((Number) JsonPath.read(body, "$.tour.tourId")).longValue();
	}

	private TestSocket connect(String token) throws Exception {
		return TestSocket.connect("ws://localhost:%d/ws/workspaces?workspaceId=%d&token=%s"
			.formatted(port, scenario.workspaceId(), token));
	}
}
