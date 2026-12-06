package com.mockdata.zipfit.workspace.dto;

import com.mockdata.zipfit.workspace.entity.WorkspaceRole;
import java.time.Instant;
import java.util.List;

/**
 * MEM-07 채팅에서 연 멤버 프로필.
 * sharedWorkspaces는 조회한 사람도 멤버인 Workspace만 담는다 — 모르는 Workspace 이름은 보이지 않는다.
 */
public record MemberProfileDetailResponse(
	Long userId,
	String nickname,
	String profileImageUrl,
	Instant signedUpAt,
	WorkspaceRole role,
	Instant joinedAt,
	List<SharedWorkspace> sharedWorkspaces
) {

	public record SharedWorkspace(Long id, String name) {
	}
}
