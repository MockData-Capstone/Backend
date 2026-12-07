package com.mockdata.zipfit.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.mockdata.zipfit.chat.socket.WorkspaceSessionRegistry;
import com.mockdata.zipfit.common.exception.ErrorCode;
import com.mockdata.zipfit.notification.entity.Notification;
import com.mockdata.zipfit.notification.entity.NotificationType;
import com.mockdata.zipfit.notification.repository.NotificationRepository;
import com.mockdata.zipfit.notification.service.ChatNotificationScheduler;
import com.mockdata.zipfit.notification.service.WebPushSender;
import com.mockdata.zipfit.notification.socket.NotificationSessionRegistry;
import com.mockdata.zipfit.support.ScenarioTestSupport;
import com.mockdata.zipfit.support.TestSocket;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;

/** NOTI-01~05 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class NotificationIntegrationTest extends ScenarioTestSupport {

	@Value("${local.server.port}")
	int port;
	@MockitoSpyBean
	WorkspaceSessionRegistry workspaceSessions;
	@MockitoSpyBean
	WebPushSender webPushSender;
	@Autowired
	NotificationSessionRegistry notificationSessions;
	@Autowired
	ChatNotificationScheduler chatNotifications;
	@Autowired
	NotificationRepository notificationRepository;

	@Test
	@DisplayName("새 멤버 입장은 기존 멤버에게만 알리고, 들어온 본인에게는 보내지 않는다")
	void memberJoined() throws Exception {
		String host = signupLocal("host@zipfit.com", "password1", "호스트").accessToken();
		Long workspaceId = createWorkspace(host, "알림방");
		String guest = joinMember(host, workspaceId, "guest@zipfit.com", "손님");

		notifications(host)
			.andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].type").value("MEMBER_JOINED"))
			.andExpect(jsonPath("$.items[0].message").value("손님님이 들어왔습니다."))
			.andExpect(jsonPath("$.items[0].workspaceName").value("알림방"))
			.andExpect(jsonPath("$.items[0].read").value(false))
			.andExpect(jsonPath("$.unreadCount").value(1));
		notifications(guest).andExpect(jsonPath("$.items.length()").value(0));
		mockMvc.perform(bearer(get("/api/notifications/unread-count"), host))
			.andExpect(jsonPath("$.unreadCount").value(1));
	}

	@Test
	@DisplayName("새 메시지는 Workspace별로 읽지 않은 1건에 묶고, 그 Workspace를 보고 있는 멤버에게는 보내지 않는다")
	void chatMessages() throws Exception {
		String host = signupLocal("host@zipfit.com", "password1", "호스트").accessToken();
		Long workspaceId = createWorkspace(host, "채팅알림방");
		String guest = joinMember(host, workspaceId, "guest@zipfit.com", "손님");
		Long guestId = userIdOf("guest@zipfit.com");
		Long hostId = userIdOf("host@zipfit.com");
		mockMvc.perform(bearer(patch("/api/notifications/read-all"), host));
		subscribe(host, "https://push.example/host").andExpect(status().isCreated());

		chatService.send(workspaceId, guestId, "c-1", "안녕");
		chatService.send(workspaceId, guestId, "c-2", "성수 어때");
		// 알림함은 바로 남고, 웹 푸시는 묶어서 나중에 보낸다 (chatPushAfterQuiet).
		verify(webPushSender, never()).send(any(), any());
		String body = notifications(host).andReturn().getResponse().getContentAsString();
		List<String> types = JsonPath.read(body, "$.items[?(@.read == false)].type");
		assertThat(types).containsExactly("NEW_MESSAGE");
		assertThat(JsonPath.<List<Integer>>read(body, "$.items[?(@.type == 'NEW_MESSAGE')].count")).containsExactly(2);
		assertThat(JsonPath.<List<String>>read(body, "$.items[?(@.type == 'NEW_MESSAGE')].message"))
			.containsExactly("새 메시지가 2개 있습니다.");
		notifications(guest).andExpect(jsonPath("$.items.length()").value(0));

		// 채팅 화면(Workspace 소켓)을 보고 있으면 새 메시지 알림을 보내지 않는다.
		mockMvc.perform(bearer(patch("/api/notifications/read-all"), host)).andExpect(jsonPath("$.updatedCount").value(1));
		doReturn(true).when(workspaceSessions).isConnected(eq(workspaceId), eq(hostId));
		chatService.send(workspaceId, guestId, "c-3", "보고 있지?");
		mockMvc.perform(bearer(get("/api/notifications/unread-count"), host)).andExpect(jsonPath("$.unreadCount").value(0));
	}

	@Test
	@DisplayName("채팅 푸시는 그룹 대화가 2분 조용해지면 1번 보내고, 같은 사람에게 같은 그룹 푸시는 5분에 최대 1번이다")
	void chatPushAfterQuiet() throws Exception {
		ChatRoom room = chatRoom("조용알림방");
		chatService.send(room.workspaceId(), room.guestId(), "c-1", "안녕");
		Instant before = Instant.now();
		chatService.send(room.workspaceId(), room.guestId(), "c-2", "성수 어때");
		Instant after = Instant.now();

		chatNotifications.check(before.plusSeconds(119));
		verify(webPushSender, never()).send(any(), any());
		chatNotifications.check(after.plus(Duration.ofMinutes(2)));
		verify(webPushSender).send(any(), argThat(n -> n.message().equals("새 메시지가 2개 있습니다.")));
		chatNotifications.check(after.plus(Duration.ofMinutes(3)));
		verify(webPushSender, times(1)).send(any(), any());

		// 2분 시점에 푸시한 뒤 새 메시지가 와도 5분이 지나기 전(7분 시점 전)에는 다시 보내지 않는다.
		chatService.send(room.workspaceId(), room.guestId(), "c-3", "어때?");
		chatNotifications.check(after.plus(Duration.ofMinutes(6)));
		verify(webPushSender, times(1)).send(any(), any());
		chatNotifications.check(after.plus(Duration.ofMinutes(7)));
		verify(webPushSender).send(any(), argThat(n -> n.message().equals("새 메시지가 3개 있습니다.")));
		verify(webPushSender, times(2)).send(any(), any());
	}

	@Test
	@DisplayName("대화가 10분 내내 이어져도 채팅 푸시는 첫 대기 뒤 10분에 1번 보낸다")
	void chatPushDuringLongConversation() throws Exception {
		ChatRoom room = chatRoom("긴대화방");
		Instant start = Instant.now();
		chatService.send(room.workspaceId(), room.guestId(), "c-1", "안녕");
		Notification unread = notificationRepository.findFirstByUserIdAndWorkspaceIdAndTypeAndReadFalse(
			room.hostId(), room.workspaceId(), NotificationType.NEW_MESSAGE).orElseThrow();

		// 1분마다 메시지가 오는 대화: 메시지 시각을 정해 NotificationTrigger와 같은 메서드로 대기 목록에 넣는다.
		for (int minute = 1; minute <= 9; minute++) {
			Instant at = start.plus(Duration.ofMinutes(minute));
			chatNotifications.onChatMessage(room.workspaceId(), List.of(unread), at);
			chatNotifications.check(at.plusSeconds(30));
		}
		verify(webPushSender, never()).send(any(), any());
		for (int minute = 10; minute <= 14; minute++) {
			Instant at = start.plus(Duration.ofMinutes(minute));
			chatNotifications.onChatMessage(room.workspaceId(), List.of(unread), at);
			chatNotifications.check(at.plusSeconds(30));
		}
		verify(webPushSender, times(1)).send(any(), any());
	}

	@Test
	@DisplayName("푸시를 기다리는 사이 그룹 화면을 열었으면, 다시 닫았어도 채팅 푸시를 보내지 않는다")
	void chatPushSkippedAfterOpeningWorkspace() throws Exception {
		ChatRoom room = chatRoom("화면열기방");
		chatService.send(room.workspaceId(), room.guestId(), "c-1", "안녕");
		Instant after = Instant.now();

		TestSocket socket = TestSocket.connect("ws://localhost:%d/ws/workspaces?workspaceId=%d&token=%s"
			.formatted(port, room.workspaceId(), room.host()));
		awaitWorkspaceConnected(room.workspaceId(), room.hostId(), true);
		socket.close();
		awaitWorkspaceConnected(room.workspaceId(), room.hostId(), false);

		chatNotifications.check(after.plus(Duration.ofMinutes(2)));
		verify(webPushSender, never()).send(any(), any());
	}

	@Test
	@DisplayName("푸시를 기다리는 사이 새 메시지 알림을 읽었으면 채팅 푸시를 보내지 않는다")
	void chatPushSkippedAfterRead() throws Exception {
		ChatRoom room = chatRoom("읽음방");
		chatService.send(room.workspaceId(), room.guestId(), "c-1", "안녕");
		Instant after = Instant.now();
		Notification unread = notificationRepository.findFirstByUserIdAndWorkspaceIdAndTypeAndReadFalse(
			room.hostId(), room.workspaceId(), NotificationType.NEW_MESSAGE).orElseThrow();
		mockMvc.perform(bearer(patch("/api/notifications/%d/read".formatted(unread.getId())), room.host()))
			.andExpect(status().isOk());

		chatNotifications.check(after.plus(Duration.ofMinutes(2)));
		verify(webPushSender, never()).send(any(), any());
	}

	@Test
	@DisplayName("한 사람의 채팅 푸시가 실패해도 다른 멤버에게는 보낸다")
	void chatPushFailureIsolated() throws Exception {
		ChatRoom room = chatRoom("푸시실패방");
		String third = joinMember(room.host(), room.workspaceId(), "third@zipfit.com", "셋째");
		Long thirdId = userIdOf("third@zipfit.com");
		subscribe(third, "https://push.example/third").andExpect(status().isCreated());
		doThrow(new IllegalStateException("푸시 서버 오류")).when(webPushSender)
			.send(argThat(s -> s != null && room.hostId().equals(s.getUserId())), any());

		chatService.send(room.workspaceId(), room.guestId(), "c-1", "안녕");
		chatNotifications.check(Instant.now().plus(Duration.ofMinutes(2)));
		verify(webPushSender).send(argThat(s -> s != null && thirdId.equals(s.getUserId())), any());
	}

	@Test
	@DisplayName("AI 분석 완료와 후보지 추가(투표 필요)를 알리고, 지워진 후보지의 알림은 링크를 비활성으로 표시한다")
	void analysisAndCandidate() throws Exception {
		Scenario s = analyzedWorkspace();
		notifications(s.guest()).andExpect(jsonPath("$.items[0].type").value("ANALYSIS_COMPLETED"));

		Long candidateId = addCandidates(s, 1).getFirst();
		notifications(s.guest())
			.andExpect(jsonPath("$.items[0].type").value("VOTE_NEEDED"))
			.andExpect(jsonPath("$.items[0].targetId").value(candidateId))
			.andExpect(jsonPath("$.items[0].linkActive").value(true));
		mockMvc.perform(bearer(delete("/api/candidates/" + candidateId), s.host()));
		notifications(s.guest()).andExpect(jsonPath("$.items[0].linkActive").value(false));
	}

	@Test
	@DisplayName("NOTI-02·03 최신순 커서로 넘기고, 읽음 처리는 본인 알림만 바꾸며, 나간 Workspace의 알림은 빠진다")
	void pagingAndRead() throws Exception {
		String host = signupLocal("host@zipfit.com", "password1", "호스트").accessToken();
		Long workspaceId = createWorkspace(host, "페이지방");
		String guest = joinMember(host, workspaceId, "guest@zipfit.com", "손님");
		joinMember(host, workspaceId, "third@zipfit.com", "셋째");
		joinMember(host, workspaceId, "fourth@zipfit.com", "넷째");

		String first = mockMvc.perform(bearer(get("/api/notifications").param("size", "2"), host))
			.andExpect(jsonPath("$.items[0].message").value("넷째님이 들어왔습니다."))
			.andExpect(jsonPath("$.hasNext").value(true))
			.andReturn().getResponse().getContentAsString();
		mockMvc.perform(bearer(get("/api/notifications").param("size", "2").param("cursor", JsonPath.<String>read(first, "$.nextCursor")), host))
			.andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].message").value("손님님이 들어왔습니다."))
			.andExpect(jsonPath("$.hasNext").value(false));
		mockMvc.perform(bearer(get("/api/notifications").param("cursor", "bad"), host))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value(ErrorCode.INVALID_CURSOR.name()));

		Integer notificationId = JsonPath.read(first, "$.items[0].notificationId");
		mockMvc.perform(bearer(patch("/api/notifications/%d/read".formatted(notificationId)), guest))
			.andExpect(status().isNotFound());
		mockMvc.perform(bearer(patch("/api/notifications/%d/read".formatted(notificationId)), host))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.unreadCount").value(2));
		mockMvc.perform(bearer(get("/api/notifications").param("unreadOnly", "true"), host))
			.andExpect(jsonPath("$.items.length()").value(2));
		mockMvc.perform(bearer(patch("/api/notifications/read-all"), host))
			.andExpect(jsonPath("$.updatedCount").value(2))
			.andExpect(jsonPath("$.unreadCount").value(0));

		// 나간 Workspace의 알림은 목록과 개수에서 빠진다.
		notifications(guest).andExpect(jsonPath("$.items.length()").value(2));
		mockMvc.perform(bearer(delete("/api/workspaces/%d/members/me".formatted(workspaceId)), guest));
		notifications(guest)
			.andExpect(jsonPath("$.items.length()").value(0))
			.andExpect(jsonPath("$.unreadCount").value(0));
	}

	@Test
	@DisplayName("NOTI-01 알림 소켓에 접속해 있으면 바로 받고, 다른 탭에서 읽으면 NOTIFICATION_READ로 맞춘다")
	void socketDelivery() throws Exception {
		String host = signupLocal("host@zipfit.com", "password1", "호스트").accessToken();
		Long workspaceId = createWorkspace(host, "소켓알림방");
		TestSocket socket = TestSocket.connect("ws://localhost:%d/ws/notifications?token=%s".formatted(port, host));
		assertThat(TestSocket.connect("ws://localhost:%d/ws/notifications".formatted(port)).closeCode()).isEqualTo(4401);
		awaitConnected(userIdOf("host@zipfit.com"));

		joinMember(host, workspaceId, "guest@zipfit.com", "손님");
		String created = socket.nextOfType("NOTIFICATION_CREATED");
		assertThat(JsonPath.<String>read(created, "$.data.notification.type")).isEqualTo("MEMBER_JOINED");
		assertThat(JsonPath.<Integer>read(created, "$.data.unreadCount")).isEqualTo(1);

		Integer id = JsonPath.read(created, "$.data.notification.notificationId");
		mockMvc.perform(bearer(patch("/api/notifications/%d/read".formatted(id)), host));
		String read = socket.nextOfType("NOTIFICATION_READ");
		assertThat(JsonPath.<List<Integer>>read(read, "$.data.notificationIds")).containsExactly(id);
		assertThat(JsonPath.<Integer>read(read, "$.data.unreadCount")).isZero();
		socket.close();
	}

	@Test
	@DisplayName("NOTI-04·05 구독은 endpoint 기준으로 갱신·이전되고, 접속 중이 아닌 회원에게는 푸시로 보낸다")
	void pushSubscriptions() throws Exception {
		String host = signupLocal("host@zipfit.com", "password1", "호스트").accessToken();
		String other = signupLocal("other@zipfit.com", "password1", "다른회원").accessToken();
		mockMvc.perform(bearer(get("/api/push-subscriptions/vapid-public-key"), host))
			.andExpect(jsonPath("$.enabled").value(false));

		subscribe(other, "https://push.example/abc").andExpect(status().isCreated());
		subscribe(host, "https://push.example/abc").andExpect(status().isCreated());
		mockMvc.perform(bearer(delete("/api/push-subscriptions").param("endpoint", "https://push.example/abc"), other))
			.andExpect(status().isNotFound());

		Long workspaceId = createWorkspace(host, "푸시방");
		joinMember(host, workspaceId, "guest@zipfit.com", "손님");
		verify(webPushSender).send(any(), any());

		mockMvc.perform(bearer(delete("/api/push-subscriptions").param("endpoint", "https://push.example/abc"), host))
			.andExpect(status().isNoContent());
		subscribe(host, " ").andExpect(status().isBadRequest());
	}

	@Test
	@DisplayName("집보기 대화는 참여 중인 사람에게 알리지 않고, 웹 푸시는 집보기가 끝날 때 참여하지 않은 멤버에게 1번 보낸다")
	void tourChatPushOnceAtEnd() throws Exception {
		TourRoom room = tourRoom("집보기대화방");
		subscribe(room.third(), "https://push.example/third").andExpect(status().isCreated());
		subscribe(room.guest(), "https://push.example/guest").andExpect(status().isCreated());
		Instant start = Instant.now();

		chatService.send(room.workspaceId(), room.guestId(), "t-1", "창문 크다", room.tourId());
		chatService.send(room.workspaceId(), room.guestId(), "t-2", "월세 55래", room.tourId());

		// 지금 참여 중인 호스트는 알림이 없고, 참여하지 않은 셋째는 알림함에 바로 남는다.
		assertThat(unreadMessageCount(room.hostId(), room.workspaceId())).isZero();
		assertThat(unreadMessageCount(room.thirdId(), room.workspaceId())).isEqualTo(2);
		// 집보기 대화는 2분 조용해져도 묶음 푸시로 보내지 않는다.
		chatNotifications.check(start.plus(Duration.ofMinutes(3)));
		verify(webPushSender, never()).send(any(), any());

		// 나간 참여자는 그 뒤 메시지를 알림함으로 받지만, 한 번 참여했으므로 끝날 때 푸시는 받지 않는다.
		mockMvc.perform(bearer(delete("/api/tours/%d/participants/me".formatted(room.tourId())), room.guest()))
			.andExpect(status().isNoContent());
		chatService.send(room.workspaceId(), room.hostId(), "t-3", "다 봤다", room.tourId());
		assertThat(unreadMessageCount(room.guestId(), room.workspaceId())).isEqualTo(1);
		// 그룹 화면에서 보낸 메시지는 셋째에게 묶음 푸시 대기를 만든다. 끝날 때 요약 푸시를 보내면 이 대기는 지운다.
		chatService.send(room.workspaceId(), room.hostId(), "g-1", "곧 끝나");

		mockMvc.perform(bearer(delete("/api/tours/" + room.tourId()), room.host())).andExpect(status().isNoContent());
		verify(webPushSender, times(1)).send(any(), any());
		verify(webPushSender).send(argThat(s -> s.getEndpoint().equals("https://push.example/third")),
			argThat(n -> n.message().equals("호스트님의 집보기 대화가 3개 있습니다.") && n.type() == NotificationType.NEW_MESSAGE));

		// 요약 푸시를 받은 셋째에게는 같은 그룹 묶음 푸시를 다시 보내지 않는다(푸시 간격 5분이 지나도). 나간 손님은 묶음 푸시를 받는다.
		Instant ended = Instant.now();
		chatNotifications.check(ended.plus(Duration.ofMinutes(3)));
		chatNotifications.check(ended.plus(Duration.ofMinutes(6)));
		verify(webPushSender, times(1)).send(argThat(s -> s.getEndpoint().equals("https://push.example/third")), any());
		verify(webPushSender).send(argThat(s -> s.getEndpoint().equals("https://push.example/guest")),
			argThat(n -> n.message().equals("새 메시지가 2개 있습니다.")));
		verify(webPushSender, times(2)).send(any(), any());
	}

	@Test
	@DisplayName("집보기 대화가 없거나, 새 메시지 알림을 읽었거나, 그룹 화면을 보고 있으면 끝날 때 푸시를 보내지 않는다")
	void tourChatPushSkipped() throws Exception {
		TourRoom room = tourRoom("요약생략방");
		// 투어 시작 알림(TOUR_STARTED)은 바로 푸시하므로 새 메시지 알림 푸시만 본다.
		subscribe(room.third(), "https://push.example/third").andExpect(status().isCreated());
		mockMvc.perform(bearer(delete("/api/tours/" + room.tourId()), room.host())).andExpect(status().isNoContent());
		verify(webPushSender, never()).send(any(), argThat(n -> n.type() == NotificationType.NEW_MESSAGE));

		Long read = startTour(room.host(), room.workspaceId());
		chatService.send(room.workspaceId(), room.hostId(), "t-1", "안녕", read);
		mockMvc.perform(bearer(patch("/api/notifications/read-all"), room.third())).andExpect(status().isOk());
		mockMvc.perform(bearer(delete("/api/tours/" + read), room.host())).andExpect(status().isNoContent());
		verify(webPushSender, never()).send(any(), argThat(n -> n.type() == NotificationType.NEW_MESSAGE));

		Long watched = startTour(room.host(), room.workspaceId());
		chatService.send(room.workspaceId(), room.hostId(), "t-2", "보고 있어?", watched);
		doReturn(true).when(workspaceSessions).isConnected(eq(room.workspaceId()), eq(room.thirdId()));
		mockMvc.perform(bearer(delete("/api/tours/" + watched), room.host())).andExpect(status().isNoContent());
		verify(webPushSender, never()).send(any(), argThat(n -> n.type() == NotificationType.NEW_MESSAGE));
	}

	private ResultActions notifications(String token) throws Exception {
		return mockMvc.perform(bearer(get("/api/notifications"), token)).andExpect(status().isOk());
	}

	private ResultActions subscribe(String token, String endpoint) throws Exception {
		return mockMvc.perform(json(bearer(post("/api/push-subscriptions"), token),
			"{\"endpoint\":\"%s\",\"keys\":{\"p256dh\":\"key\",\"auth\":\"auth\"}}".formatted(endpoint)));
	}

	private void awaitConnected(Long userId) throws InterruptedException {
		for (int i = 0; i < 100 && !notificationSessions.isConnected(userId); i++) {
			Thread.sleep(20);
		}
	}

	private void awaitWorkspaceConnected(Long workspaceId, Long userId, boolean connected) throws InterruptedException {
		for (int i = 0; i < 100 && workspaceSessions.isConnected(workspaceId, userId) != connected; i++) {
			Thread.sleep(20);
		}
		assertThat(workspaceSessions.isConnected(workspaceId, userId)).isEqualTo(connected);
	}

	/** 호스트(웹 푸시 구독 있음)와 손님이 있는 그룹. 구독은 손님이 들어온 뒤라 입장 알림 푸시는 없다. */
	private ChatRoom chatRoom(String name) throws Exception {
		String host = signupLocal("host@zipfit.com", "password1", "호스트").accessToken();
		Long workspaceId = createWorkspace(host, name);
		joinMember(host, workspaceId, "guest@zipfit.com", "손님");
		subscribe(host, "https://push.example/host").andExpect(status().isCreated());
		return new ChatRoom(host, userIdOf("host@zipfit.com"), userIdOf("guest@zipfit.com"), workspaceId);
	}

	private record ChatRoom(String host, Long hostId, Long guestId, Long workspaceId) {
	}

	/** 호스트가 시작하고 손님이 참여한 집보기가 있는 그룹. 셋째는 참여하지 않는다. 구독은 테스트가 정한다. */
	private TourRoom tourRoom(String name) throws Exception {
		String host = signupLocal("host@zipfit.com", "password1", "호스트").accessToken();
		Long workspaceId = createWorkspace(host, name);
		String guest = joinMember(host, workspaceId, "guest@zipfit.com", "손님");
		String third = joinMember(host, workspaceId, "third@zipfit.com", "셋째");
		Long tourId = startTour(host, workspaceId);
		mockMvc.perform(bearer(post("/api/tours/%d/participants?recordingConsent=true".formatted(tourId)), guest))
			.andExpect(status().isCreated());
		return new TourRoom(host, guest, third, userIdOf("host@zipfit.com"), userIdOf("guest@zipfit.com"),
			userIdOf("third@zipfit.com"), workspaceId, tourId);
	}

	private Long startTour(String token, Long workspaceId) throws Exception {
		String body = mockMvc.perform(bearer(post("/api/workspaces/%d/tours".formatted(workspaceId)), token))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		return ((Number) JsonPath.read(body, "$.tour.tourId")).longValue();
	}

	private int unreadMessageCount(Long userId, Long workspaceId) {
		return notificationRepository.findFirstByUserIdAndWorkspaceIdAndTypeAndReadFalse(userId, workspaceId,
			NotificationType.NEW_MESSAGE).map(Notification::getCount).orElse(0);
	}

	private record TourRoom(String host, String guest, String third, Long hostId, Long guestId, Long thirdId,
		Long workspaceId, Long tourId) {
	}
}
