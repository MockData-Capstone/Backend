package com.mockdata.zipfit.tour.entity;

import com.mockdata.zipfit.candidate.entity.Candidate;
import com.mockdata.zipfit.tour.entity.TourEnums.EndReason;
import com.mockdata.zipfit.tour.entity.TourEnums.TourStatus;
import com.mockdata.zipfit.workspace.entity.Workspace;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

/**
 * 실시간 투어 세션 (TOUR-01). 시작·종료 시각만 남긴다. 영상은 참여자 모두가 동의해 녹화한 경우에만
 * {@link TourRecording}으로 따로 저장한다 (NFR-008, TOUR-07).
 * 회원이 탈퇴해도 이력이 남도록 방문자(시작한 멤버)와 지금 호스트는 ID와 닉네임으로 기록한다.
 * 지금 호스트는 시작한 멤버이고, 넘기면 넘겨받은 참여자로 바뀐다 (TOUR-11).
 */
@Entity
@Table(name = "tour_session", indexes = @Index(columnList = "workspace_id, id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TourSession {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "workspace_id", nullable = false)
	private Workspace workspace;

	/** 방문자를 정한 미니게임. 미니게임 없이 시작한 투어(TOUR-10)는 비어 있다. */
	@Column(unique = true)
	private Long gameId;

	/** 볼 후보지 (TOUR-10). 후보지가 지워져도 이력이 남도록 외래 키 없이 ID와 시작 시점 이름을 둔다. 후보지 없이 시작하면 비어 있다. */
	private Long candidateId;

	@Column(length = Candidate.NAME_MAX_LENGTH)
	private String candidateName;

	// 회원이 탈퇴하면 비워진다(DB ON DELETE SET NULL). 그때의 닉네임은 그대로 남는다.
	private Long visitorUserId;

	@Column(nullable = false, length = 20)
	private String visitorNickname;

	/**
	 * 지금 카메라를 들고 송출·녹화하는 참여자 (TOUR-11). 시작할 때는 방문자와 같다.
	 * 칸을 더하기 전에 시작한 투어는 비어 있고, 이때는 방문자가 호스트다.
	 */
	private Long hostUserId;

	@Column(length = 20)
	private String hostNickname;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private TourStatus status;

	/** 진행 중일 때만 workspace ID. 유일 제약으로 진행 중인 투어를 Workspace당 1개로 막는다 (제안). */
	@Column(unique = true)
	private Long inProgressWorkspaceId;

	@Enumerated(EnumType.STRING)
	@Column(length = 30)
	private EndReason endReason;

	/** 지금 호스트의 연결이 끊긴 시각. 제한 시간 안에 돌아오지 않으면 투어를 끝낸다 (TOUR-05). 칸 이름은 넘기기 전의 이름이다. */
	private Instant visitorDisconnectedAt;

	@CreationTimestamp
	@Column(nullable = false, updatable = false)
	private Instant startedAt;

	private Instant endedAt;

	public TourSession(Workspace workspace, Long visitorUserId, String visitorNickname, Long candidateId,
		String candidateName) {
		this.workspace = workspace;
		this.visitorUserId = visitorUserId;
		this.visitorNickname = visitorNickname;
		this.hostUserId = visitorUserId;
		this.hostNickname = visitorNickname;
		this.candidateId = candidateId;
		this.candidateName = candidateName;
		this.status = TourStatus.IN_PROGRESS;
		this.inProgressWorkspaceId = workspace.getId();
	}

	public boolean isInProgress() {
		return status == TourStatus.IN_PROGRESS;
	}

	public Long currentHostUserId() {
		return hostUserId == null ? visitorUserId : hostUserId;
	}

	public String currentHostNickname() {
		return hostUserId == null ? visitorNickname : hostNickname;
	}

	/** 진행자가 탈퇴해 비워진 지난 투어도 있으므로(V2 ON DELETE SET NULL) 비교는 null에 안전하게 한다. */
	public boolean isHost(Long userId) {
		return userId != null && userId.equals(currentHostUserId());
	}

	public void hostDisconnected(Instant now) {
		if (visitorDisconnectedAt == null) {
			this.visitorDisconnectedAt = now;
		}
	}

	public void hostReturned() {
		this.visitorDisconnectedAt = null;
	}

	/** TOUR-11 넘겨받은 참여자가 호스트가 된다. 넘겨받는 사람은 연결된 상태이므로 끊김 기록을 지운다. */
	public void changeHost(Long userId, String nickname) {
		this.hostUserId = userId;
		this.hostNickname = nickname;
		this.visitorDisconnectedAt = null;
	}

	public void end(EndReason reason, Instant now) {
		this.status = TourStatus.ENDED;
		this.endReason = reason;
		this.inProgressWorkspaceId = null;
		this.endedAt = now;
	}
}
