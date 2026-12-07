package com.mockdata.zipfit.auth.service;

import com.mockdata.zipfit.auth.entity.SocialAccount;
import com.mockdata.zipfit.auth.entity.User;
import com.mockdata.zipfit.auth.entity.WithdrawnUser;
import com.mockdata.zipfit.auth.repository.WithdrawnUserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * AUTH-06 탈퇴한 회원의 최소 정보를 보관 기간(기본 1년) 동안 남기고, 지나면 지운다 (개인정보 처리방침 제3조).
 * 이메일·로그인 방식·가입일·탈퇴일만 남기고 닉네임·프로필 사진·비밀번호·소셜 연동은 남기지 않는다.
 */
@Service
public class WithdrawnUserService {

	static final String LOCAL_LOGIN = "LOCAL";

	private final WithdrawnUserRepository withdrawnUserRepository;
	private final Duration retention;

	public WithdrawnUserService(WithdrawnUserRepository withdrawnUserRepository,
		@Value("${user.withdrawn-retention:365d}") Duration retention) {
		this.withdrawnUserRepository = withdrawnUserRepository;
		this.retention = retention;
	}

	/** 회원을 지우기 직전에 탈퇴 트랜잭션 안에서 부른다. 탈퇴가 실패하면 이 기록도 남지 않는다. */
	@Transactional
	public void record(User user, List<SocialAccount> accounts, Instant now) {
		List<String> methods = new ArrayList<>();
		if (user.getPassword() != null) {
			methods.add(LOCAL_LOGIN);
		}
		accounts.stream().map(account -> account.getProvider().name()).sorted().forEach(methods::add);
		withdrawnUserRepository.save(new WithdrawnUser(user.getId(), user.getEmail(), String.join(",", methods),
			user.getCreatedAt(), now, now.plus(retention)));
	}

	/** 보관 기간이 지난 기록을 지우고 지운 개수를 돌려준다. */
	@Transactional
	public int deleteExpired(Instant now) {
		return withdrawnUserRepository.deleteExpired(now);
	}
}
