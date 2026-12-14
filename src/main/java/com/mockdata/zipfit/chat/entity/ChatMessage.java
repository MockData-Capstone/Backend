package com.mockdata.zipfit.chat.entity;

import com.mockdata.zipfit.auth.entity.User;
import com.mockdata.zipfit.workspace.entity.Workspace;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

/**
 * 채팅 메시지 (CHAT-01). AI 분석의 입력이라 사용자가 수정·삭제할 수 없다.
 * 작성자가 탈퇴하면 작성자와 내용을 지우고 deleted로 남긴다 (AUTH-06, NFR-016).
 * 집보기 화면에서 보낸 메시지(집보기 대화)도 그룹 대화에 함께 저장하고 투어 ID로 구분한다.
 */
@Entity
@Table(
	name = "chat_message",
	uniqueConstraints = @UniqueConstraint(columnNames = {"workspace_id", "sender_id", "client_message_id"}),
	indexes = {@Index(columnList = "workspace_id, id"), @Index(columnList = "sender_id"), @Index(columnList = "tour_id, id")}
)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChatMessage {

	// 메시지 최대 길이 (제안, 기능명세서 7장 #25)
	public static final int CONTENT_MAX_LENGTH = 1000;
	public static final int CLIENT_MESSAGE_ID_MAX_LENGTH = 64;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "workspace_id", nullable = false)
	private Workspace workspace;

	/** 탈퇴하면 null */
	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "sender_id")
	private User sender;

	/** 클라이언트가 만든 ID. 같은 ID로 다시 보내면 새로 저장하지 않는다. */
	@Column(name = "client_message_id", length = CLIENT_MESSAGE_ID_MAX_LENGTH)
	private String clientMessageId;

	/** 작성자가 탈퇴하면 null */
	@Column(length = CONTENT_MAX_LENGTH)
	private String content;

	@Column(nullable = false)
	private boolean deleted;

	/**
	 * 집보기 화면에서 보냈으면 그 투어 ID, 그룹 화면에서 보냈으면 null.
	 * 투어 이력과 따로 지워지므로(Workspace 삭제) 녹화처럼 외래 키 없이 ID만 둔다.
	 */
	@Column(name = "tour_id")
	private Long tourId;

	/** 대화에 공유한 집 주소 카드. 일반 메시지면 null */
	@Embedded
	private SharedPlace place;

	@CreationTimestamp
	@Column(nullable = false, updatable = false)
	private Instant createdAt;

	public ChatMessage(Workspace workspace, User sender, String clientMessageId, String content, Long tourId) {
		this.workspace = workspace;
		this.sender = sender;
		this.clientMessageId = clientMessageId;
		this.content = content;
		this.tourId = tourId;
	}

	public ChatMessage(Workspace workspace, User sender, String clientMessageId, String content, Long tourId,
		SharedPlace place) {
		this(workspace, sender, clientMessageId, content, tourId);
		this.place = place;
	}
}
