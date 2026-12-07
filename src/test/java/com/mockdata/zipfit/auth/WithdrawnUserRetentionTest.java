package com.mockdata.zipfit.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.mockdata.zipfit.auth.entity.WithdrawnUser;
import com.mockdata.zipfit.auth.repository.WithdrawnUserRepository;
import com.mockdata.zipfit.auth.service.WithdrawnUserService;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** AUTH-06 탈퇴한 회원의 최소 정보를 1년 보관하고 지난 기록은 지운다 (개인정보 처리방침 제3조). */
class WithdrawnUserRetentionTest extends AuthTestSupport {

	@Autowired
	WithdrawnUserRepository withdrawnUserRepository;
	@Autowired
	WithdrawnUserService withdrawnUserService;

	@Test
	@DisplayName("자체 가입 회원이 탈퇴하면 이메일·로그인 방식·가입일·탈퇴일만 1년 보관하고 회원은 지운다")
	void localUserWithdraw() throws Exception {
		Tokens tokens = signupLocal("leave@zipfit.com", "password1", "떠나는사람");
		Long userId = userRepository.findByEmailAndPasswordIsNotNull("leave@zipfit.com").orElseThrow().getId();
		Instant joinedAt = userRepository.findById(userId).orElseThrow().getCreatedAt();

		mockMvc.perform(bearer(delete("/api/users/me"), tokens.accessToken())).andExpect(status().isNoContent());

		assertThat(userRepository.findById(userId)).isEmpty();
		List<WithdrawnUser> records = withdrawnUserRepository.findAllByUserId(userId);
		assertThat(records).hasSize(1);
		WithdrawnUser record = records.getFirst();
		assertThat(record.getEmail()).isEqualTo("leave@zipfit.com");
		assertThat(record.getLoginMethods()).isEqualTo("LOCAL");
		assertThat(record.getJoinedAt()).isCloseTo(joinedAt, within(1, ChronoUnit.MILLIS));
		assertThat(record.getWithdrawnAt()).isCloseTo(Instant.now(), within(1, ChronoUnit.MINUTES));
		assertThat(Duration.between(record.getWithdrawnAt(), record.getExpiresAt())).isEqualTo(Duration.ofDays(365));
	}

	@Test
	@DisplayName("이메일 제공에 동의하지 않은 카카오 회원은 이메일 없이 로그인 방식만 남는다")
	void kakaoUserWithoutEmail() throws Exception {
		Tokens tokens = signupKakao("kakao-leave", "카카오회원");
		Long userId = userRepository.findAll().stream()
			.filter(u -> "카카오회원".equals(u.getNickname())).findFirst().orElseThrow().getId();

		mockMvc.perform(bearer(delete("/api/users/me"), tokens.accessToken())).andExpect(status().isNoContent());

		WithdrawnUser record = withdrawnUserRepository.findAllByUserId(userId).getFirst();
		assertThat(record.getEmail()).isNull();
		assertThat(record.getLoginMethods()).isEqualTo("KAKAO");
	}

	@Test
	@DisplayName("탈퇴가 막히면(다른 멤버가 있는 그룹의 호스트) 보관 기록도 남지 않는다")
	void blockedWithdrawLeavesNoRecord() throws Exception {
		String host = signupLocal("host@zipfit.com", "password1", "호스트").accessToken();
		String guest = signupLocal("guest@zipfit.com", "password1", "손님").accessToken();
		String body = mockMvc.perform(json(bearer(
				post("/api/workspaces"), host),
				"{\"name\":\"막힌방\"}"))
			.andReturn().getResponse().getContentAsString();
		Long workspaceId = ((Number) JsonPath.read(body, "$.id")).longValue();
		String invitation = mockMvc.perform(bearer(post("/api/workspaces/%d/invitations".formatted(workspaceId)), host))
			.andReturn().getResponse().getContentAsString();
		mockMvc.perform(bearer(post("/api/invitations/%s/accept".formatted(JsonPath.<String>read(invitation, "$.token"))), guest))
			.andExpect(status().isOk());

		mockMvc.perform(bearer(delete("/api/users/me"), host)).andExpect(status().isConflict());

		assertThat(withdrawnUserRepository.count()).isZero();
	}

	@Test
	@DisplayName("보관 기간이 끝난 기록(끝나는 시각 포함)만 지우고, 기간이 남은 기록은 둔다")
	void deleteExpired() {
		Instant now = Instant.parse("2027-12-07T00:00:00Z");
		withdrawnUserRepository.save(record(1L, now.minusSeconds(1)));
		withdrawnUserRepository.save(record(2L, now));
		withdrawnUserRepository.save(record(3L, now.plusSeconds(1)));

		assertThat(withdrawnUserService.deleteExpired(now)).isEqualTo(2);
		assertThat(withdrawnUserRepository.findAll()).extracting(WithdrawnUser::getUserId).containsExactly(3L);
		assertThat(withdrawnUserService.deleteExpired(now)).isZero();
	}

	@Test
	@DisplayName("탈퇴한 이메일로 다시 가입할 수 있다")
	void signupAgainAfterWithdraw() throws Exception {
		Tokens first = signupLocal("again@zipfit.com", "password1", "처음");
		mockMvc.perform(bearer(delete("/api/users/me"), first.accessToken())).andExpect(status().isNoContent());

		signupLocal("again@zipfit.com", "password2", "다시");
		assertThat(withdrawnUserRepository.count()).isEqualTo(1);
	}

	private static WithdrawnUser record(Long userId, Instant expiresAt) {
		Instant withdrawnAt = expiresAt.minus(Duration.ofDays(365));
		return new WithdrawnUser(userId, "u" + userId + "@zipfit.com", "LOCAL", withdrawnAt.minus(Duration.ofDays(30)),
			withdrawnAt, expiresAt);
	}
}
