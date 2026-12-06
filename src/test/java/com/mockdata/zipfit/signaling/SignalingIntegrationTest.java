package com.mockdata.zipfit.signaling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import com.jayway.jsonpath.JsonPath;
import com.mockdata.zipfit.chat.socket.WorkspaceSessionRegistry;
import com.mockdata.zipfit.common.exception.ErrorCode;
import com.mockdata.zipfit.support.ScenarioTestSupport;
import com.mockdata.zipfit.support.TestSocket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** SIG-01~05 시그널링 (방문자: 손님, 시청자: 호스트) */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SignalingIntegrationTest extends ScenarioTestSupport {

	@Value("${local.server.port}")
	int port;
	@MockitoSpyBean
	WorkspaceSessionRegistry sessionRegistry;

	String host;
	String guest;
	String third;
	Long workspaceId;
	Long hostId;
	Long guestId;
	Long tourId;

	@BeforeEach
	void setUp() throws Exception {
		doReturn(true).when(sessionRegistry).isConnected(anyLong(), anyLong());
		host = signupLocal("host@zipfit.com", "password1", "호스트").accessToken();
		workspaceId = createWorkspace(host, "시그널링방");
		guest = joinMember(host, workspaceId, "guest@zipfit.com", "손님");
		third = joinMember(host, workspaceId, "third@zipfit.com", "셋째");
		hostId = userIdOf("host@zipfit.com");
		guestId = userIdOf("guest@zipfit.com");

		String tour = mockMvc.perform(bearer(post("/api/workspaces/%d/tours".formatted(workspaceId)), guest))
			.andReturn().getResponse().getContentAsString();
		tourId = ((Number) JsonPath.read(tour, "$.tour.tourId")).longValue();
		// 투어를 시작하면 녹화가 시작되므로 녹화에 동의하고 들어온다 (TOUR-07).
		mockMvc.perform(bearer(post("/api/tours/%d/participants?recordingConsent=true".formatted(tourId)), host));
	}

	@Test
	@DisplayName("SIG-01 참여자가 아니거나 주소가 잘못됐으면 사유를 담은 close code로 닫는다")
	void rejectsConnection() throws Exception {
		assertThat(connect(third).closeCode()).isEqualTo(4403);
		assertThat(TestSocket.connect(url("/ws/signaling?token=" + host)).closeCode()).isEqualTo(4400);
		assertThat(TestSocket.connect(url("/ws/signaling?tourId=9999&token=" + host)).closeCode()).isEqualTo(4404);
		assertThat(TestSocket.connect(url("/ws/signaling?tourId=" + tourId)).closeCode()).isEqualTo(4401);
	}

	@Test
	@DisplayName("SIG-01~03 JOIN하면 기존 참여자와 지금 호스트를 받고, SDP·ICE는 지정한 상대에게만 간다")
	void joinAndRelay() throws Exception {
		TestSocket visitor = joined(guest);
		TestSocket viewer = connect(host);
		viewer.send("{\"type\":\"JOIN\"}");
		String joined = viewer.nextOfType("JOINED");
		assertThat(JsonPath.<Integer>read(joined, "$.data.hostUserId")).isEqualTo(guestId.intValue());
		assertThat(JsonPath.<Integer>read(joined, "$.data.visitorUserId")).isEqualTo(guestId.intValue());
		assertThat(JsonPath.<List<Object>>read(joined, "$.data.mediaStates")).isEmpty();
		assertThat(JsonPath.<List<Integer>>read(joined, "$.data.peers[*].userId")).containsExactly(guestId.intValue());
		String peerJoined = visitor.nextOfType("PEER_JOINED");
		assertThat(JsonPath.<Integer>read(peerJoined, "$.data.userId")).isEqualTo(hostId.intValue());
		assertThat(JsonPath.<String>read(peerJoined, "$.data.role")).isEqualTo("VIEWER");

		visitor.send("{\"type\":\"OFFER\",\"data\":{\"targetUserId\":%d,\"sdp\":\"%s\"}}".formatted(hostId, "v=0".repeat(4000)));
		String offer = viewer.nextOfType("OFFER");
		assertThat(JsonPath.<Integer>read(offer, "$.data.fromUserId")).isEqualTo(guestId.intValue());
		assertThat(JsonPath.<String>read(offer, "$.data.sdp")).hasSize(12000);
		viewer.send("{\"type\":\"ANSWER\",\"data\":{\"targetUserId\":%d,\"sdp\":\"answer\"}}".formatted(guestId));
		assertThat(JsonPath.<String>read(visitor.nextOfType("ANSWER"), "$.data.sdp")).isEqualTo("answer");

		visitor.send("{\"type\":\"ICE_CANDIDATE\",\"data\":{\"targetUserId\":%d,\"candidate\":{}}}"
			.formatted(userIdOf("third@zipfit.com")));
		assertThat(JsonPath.<String>read(visitor.nextOfType("ERROR"), "$.data.code")).isEqualTo(ErrorCode.PEER_NOT_FOUND.name());
	}

	@Test
	@DisplayName("SIG-04 연결 상태를 보고하면 다른 참여자에게 알리고 투어 상태 조회에 반영한다")
	void connectionState() throws Exception {
		TestSocket visitor = joined(guest);
		TestSocket viewer = joined(host);

		visitor.send("{\"type\":\"CONNECTION_STATE\",\"data\":{\"state\":\"CONNECTED\"}}");
		String state = viewer.nextOfType("PEER_STATE");
		assertThat(JsonPath.<String>read(state, "$.data.state")).isEqualTo("CONNECTED");
		mockMvc.perform(bearer(get("/api/workspaces/%d/tours/current".formatted(workspaceId)), third))
			.andExpect(jsonPath("$.tour.visitorConnected").value(true));

		// 방문자 연결이 끊기면 나머지에게 알리고 "방문자 연결 끊김"이 된다.
		visitor.close();
		assertThat(JsonPath.<Integer>read(viewer.nextOfType("PEER_LEFT"), "$.data.userId")).isEqualTo(guestId.intValue());
		mockMvc.perform(bearer(get("/api/workspaces/%d/tours/current".formatted(workspaceId)), third))
			.andExpect(jsonPath("$.tour.visitorConnected").value(false));
	}

	@Test
	@DisplayName("시청자가 나가면 그 연결만 닫히고, 방문자가 종료하면 모두 TOUR_ENDED를 받고 닫힌다")
	void leaveAndEnd() throws Exception {
		TestSocket visitor = joined(guest);
		TestSocket viewer = joined(host);
		visitor.nextOfType("PEER_JOINED");

		mockMvc.perform(bearer(delete("/api/tours/%d/participants/me".formatted(tourId)), host));
		assertThat(viewer.closeCode()).isEqualTo(4403);
		assertThat(JsonPath.<Integer>read(visitor.nextOfType("PEER_LEFT"), "$.data.userId")).isEqualTo(hostId.intValue());

		mockMvc.perform(bearer(post("/api/tours/%d/participants".formatted(tourId)), host));
		TestSocket again = joined(host);
		mockMvc.perform(bearer(delete("/api/tours/" + tourId), guest));
		assertThat(JsonPath.<String>read(again.nextOfType("TOUR_ENDED"), "$.data.reason")).isEqualTo("VISITOR_ENDED");
		assertThat(again.closeCode()).isEqualTo(4404);
		assertThat(visitor.closeCode()).isEqualTo(4404);
	}

	@Test
	@DisplayName("같은 회원이 다시 접속하면 이전 연결을 닫고, JOIN 전에는 중계하지 않는다")
	void reconnect() throws Exception {
		TestSocket first = connect(host);
		first.send("{\"type\":\"OFFER\",\"data\":{\"targetUserId\":%d}}".formatted(guestId));
		assertThat(JsonPath.<String>read(first.nextOfType("ERROR"), "$.data.code")).isEqualTo(ErrorCode.NOT_JOINED.name());

		TestSocket second = connect(host);
		assertThat(first.closeCode()).isEqualTo(4409);
		second.send("{\"type\":\"JOIN\"}");
		assertThat(second.nextOfType("JOINED")).isNotNull();
		assertThat(second.poll(Duration.ofMillis(200))).isNull();
	}

	@Test
	@DisplayName("SIG-07 캠·마이크 상태는 다른 참여자에게 가고 나중에 들어온 사람은 JOINED로 받으며, 연결이 끝나면 잊고, 형식이 틀리면 오류다")
	void mediaState() throws Exception {
		TestSocket visitor = joined(guest);
		TestSocket viewer = joined(host);
		visitor.send("{\"type\":\"MEDIA_STATE\",\"data\":{\"camera\":true,\"mic\":false,\"device\":\"MOBILE\"}}");
		String state = viewer.nextOfType("MEDIA_STATE");
		assertThat(JsonPath.<Integer>read(state, "$.data.userId")).isEqualTo(guestId.intValue());
		assertThat(JsonPath.<Boolean>read(state, "$.data.camera")).isTrue();
		assertThat(JsonPath.<Boolean>read(state, "$.data.mic")).isFalse();
		assertThat(JsonPath.<String>read(state, "$.data.device")).isEqualTo("MOBILE");
		viewer.send("{\"type\":\"MEDIA_STATE\",\"data\":{\"camera\":false,\"mic\":true,\"device\":\"PC\"}}");
		assertThat(JsonPath.<Integer>read(visitor.nextOfType("MEDIA_STATE"), "$.data.userId")).isEqualTo(hostId.intValue());

		for (String wrong : List.of("{\"camera\":\"on\",\"mic\":true,\"device\":\"PC\"}",
			"{\"camera\":true,\"mic\":true,\"device\":\"TV\"}", "{\"camera\":true,\"mic\":true}")) {
			viewer.send("{\"type\":\"MEDIA_STATE\",\"data\":%s}".formatted(wrong));
			assertThat(JsonPath.<String>read(viewer.nextOfType("ERROR"), "$.data.code"))
				.isEqualTo(ErrorCode.INVALID_SOCKET_MESSAGE.name());
		}
		viewer.send("{\"type\":\"MEDIA_STATE\"}");
		assertThat(JsonPath.<String>read(viewer.nextOfType("ERROR"), "$.data.code"))
			.isEqualTo(ErrorCode.INVALID_SOCKET_MESSAGE.name());

		mockMvc.perform(bearer(post("/api/tours/%d/participants?recordingConsent=true".formatted(tourId)), third));
		TestSocket late = connect(third);
		late.send("{\"type\":\"JOIN\"}");
		String joined = late.nextOfType("JOINED");
		assertThat(JsonPath.<List<Integer>>read(joined, "$.data.mediaStates[*].userId"))
			.containsExactlyInAnyOrder(guestId.intValue(), hostId.intValue());
		assertThat(JsonPath.<List<String>>read(joined, "$.data.mediaStates[?(@.userId == %d)].device".formatted(guestId)))
			.containsExactly("MOBILE");

		// 연결이 끝나면 그 사람의 상태를 잊는다. 다시 들어와 알리기 전에는 JOINED에 없다.
		viewer.close();
		visitor.nextOfType("PEER_LEFT");
		joined(host);
		TestSocket lateAgain = connect(third);
		lateAgain.send("{\"type\":\"JOIN\"}");
		assertThat(JsonPath.<List<Integer>>read(lateAgain.nextOfType("JOINED"), "$.data.mediaStates[*].userId"))
			.containsExactly(guestId.intValue());
	}

	@Test
	@DisplayName("TOUR-11 호스트 넘기기 요청은 대상에게만, 거절은 요청한 호스트에게만 가고, 넘어가면 모두 HOST_CHANGED를 받는다")
	void hostHandoffMessages() throws Exception {
		Long thirdId = userIdOf("third@zipfit.com");
		mockMvc.perform(bearer(post("/api/tours/%d/participants?recordingConsent=true".formatted(tourId)), third));
		TestSocket tourHost = joined(guest);
		TestSocket target = joined(host);
		TestSocket other = joined(third);
		target.send("{\"type\":\"CONNECTION_STATE\",\"data\":{\"state\":\"CONNECTED\"}}");
		tourHost.nextOfType("PEER_STATE");

		requestHandoff();
		String requested = target.nextOfType("HOST_HANDOFF_REQUESTED");
		assertThat(JsonPath.<String>read(requested, "$.data.from.nickname")).isEqualTo("손님");
		assertThat(JsonPath.<String>read(requested, "$.data.expiresAt")).isNotBlank();
		mockMvc.perform(bearer(post("/api/tours/%d/host-handoff/reject".formatted(tourId)), host));
		String rejected = tourHost.nextOfType("HOST_HANDOFF_REJECTED");
		assertThat(JsonPath.<Integer>read(rejected, "$.data.target.userId")).isEqualTo(hostId.intValue());

		requestHandoff();
		target.nextOfType("HOST_HANDOFF_REQUESTED");
		mockMvc.perform(bearer(post("/api/tours/%d/host-handoff/accept".formatted(tourId)), host));
		assertThat(typesBefore(tourHost, "HOST_CHANGED")).doesNotContain("HOST_HANDOFF_REQUESTED");
		assertThat(typesBefore(target, "HOST_CHANGED")).doesNotContain("HOST_HANDOFF_REJECTED");
		List<String> otherTypes = typesBefore(other, "HOST_CHANGED");
		assertThat(otherTypes).doesNotContain("HOST_HANDOFF_REQUESTED", "HOST_HANDOFF_REJECTED");
		mockMvc.perform(bearer(get("/api/workspaces/%d/tours/current".formatted(workspaceId)), third))
			.andExpect(jsonPath("$.tour.host.userId").value(hostId))
			.andExpect(jsonPath("$.tour.participants[?(@.userId == %d)].role".formatted(thirdId)).value("VIEWER"));
		// 넘긴 뒤 다시 접속하면 JOINED의 호스트도 바뀌어 있다.
		TestSocket again = connect(third);
		again.send("{\"type\":\"JOIN\"}");
		String joined = again.nextOfType("JOINED");
		assertThat(JsonPath.<Integer>read(joined, "$.data.hostUserId")).isEqualTo(hostId.intValue());
		assertThat(JsonPath.<Integer>read(joined, "$.data.visitorUserId")).isEqualTo(hostId.intValue());
	}

	private void requestHandoff() throws Exception {
		mockMvc.perform(json(bearer(post("/api/tours/%d/host-handoff".formatted(tourId)), guest),
			"{\"targetUserId\":%d}".formatted(hostId)));
	}

	/** type 메시지가 올 때까지 받은 다른 메시지의 type. type 메시지의 내용도 확인한다(HOST_CHANGED). */
	private List<String> typesBefore(TestSocket socket, String type) throws Exception {
		List<String> types = new ArrayList<>();
		while (true) {
			String message = socket.next();
			String received = JsonPath.read(message, "$.type");
			if (received.equals(type)) {
				assertThat(JsonPath.<Integer>read(message, "$.data.previousHostUserId")).isEqualTo(guestId.intValue());
				assertThat(JsonPath.<Integer>read(message, "$.data.hostUserId")).isEqualTo(hostId.intValue());
				assertThat(JsonPath.<String>read(message, "$.data.hostNickname")).isEqualTo("호스트");
				return types;
			}
			types.add(received);
		}
	}

	private TestSocket joined(String token) throws Exception {
		TestSocket socket = connect(token);
		socket.send("{\"type\":\"JOIN\"}");
		socket.nextOfType("JOINED");
		return socket;
	}

	private TestSocket connect(String token) throws Exception {
		return TestSocket.connect(url("/ws/signaling?tourId=%d&token=%s".formatted(tourId, token)));
	}

	private String url(String path) {
		return "ws://localhost:" + port + path;
	}
}
