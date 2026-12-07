package com.mockdata.zipfit.auth.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 탈퇴한 회원의 최소 정보. 개인정보 처리방침 제3조에 따라 탈퇴일부터 1년 보관하고 지운다.
 * 문의·분쟁 대응에 필요한 이메일·로그인 방식·가입일·탈퇴일만 남긴다.
 * 회원 ID는 남기지 않으므로 다른 기록과 이어지지 않는다.
 */
@Entity
@Table(name = "withdrawn_user")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WithdrawnUser {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** 소셜 회원은 이메일 제공에 동의하지 않았으면 없다. */
	private String email;

	/** 연동돼 있던 로그인 방식. 예: "LOCAL,KAKAO" */
	@Column(nullable = false, length = 50)
	private String loginMethods;

	@Column(nullable = false)
	private Instant joinedAt;

	@Column(nullable = false)
	private Instant withdrawnAt;

	@Column(nullable = false)
	private Instant expiresAt;

	public WithdrawnUser(String email, String loginMethods, Instant joinedAt, Instant withdrawnAt,
		Instant expiresAt) {
		this.email = email;
		this.loginMethods = loginMethods;
		this.joinedAt = joinedAt;
		this.withdrawnAt = withdrawnAt;
		this.expiresAt = expiresAt;
	}
}
