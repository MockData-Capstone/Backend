package com.mockdata.zipfit.tour.entity;

import com.mockdata.zipfit.tour.entity.RecordingEnums.ConsentDecision;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 녹화 동의 기록 (TOUR-07). 누가, 어떤 안내(목적·보관 기간)를 보고, 언제 동의·거절했는지 남긴다.
 * 회원이 탈퇴해도 기록이 남도록 ID와 닉네임으로 둔다. 녹화와 함께 보관 기간이 지나면 지운다.
 */
@Entity
@Table(name = "recording_consent", uniqueConstraints = @UniqueConstraint(columnNames = {"recording_id", "user_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RecordingConsent {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "recording_id", nullable = false)
	private Long recordingId;

	// 회원이 탈퇴하면 비워진다(DB ON DELETE SET NULL). 그때의 닉네임은 그대로 남는다.
	@Column(name = "user_id")
	private Long userId;

	@Column(nullable = false, length = 20)
	private String nickname;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 10)
	private ConsentDecision decision;

	/** 동의 팝업 문구 버전. 문구가 바뀌면 올린다. */
	@Column(nullable = false, length = 20)
	private String noticeVersion;

	@Column(nullable = false)
	private Instant requestedAt;

	private Instant respondedAt;

	public RecordingConsent(Long recordingId, Long userId, String nickname, String noticeVersion, Instant now) {
		this.recordingId = recordingId;
		this.userId = userId;
		this.nickname = nickname;
		this.decision = ConsentDecision.PENDING;
		this.noticeVersion = noticeVersion;
		this.requestedAt = now;
	}

	public boolean isAgreed() {
		return decision == ConsentDecision.AGREED;
	}

	public void respond(boolean agreed, Instant now) {
		this.decision = agreed ? ConsentDecision.AGREED : ConsentDecision.REFUSED;
		this.respondedAt = now;
	}
}
