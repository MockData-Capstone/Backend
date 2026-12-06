package com.mockdata.zipfit.tour.entity;

/** 실시간 투어에서 쓰는 값들 */
public final class TourEnums {

	private TourEnums() {
	}

	public enum TourStatus {
		IN_PROGRESS, ENDED
	}

	/**
	 * 종료 사유: 호스트가 종료 / 호스트가 제한 시간 안에 돌아오지 않음 / 호스트가 Workspace를 나감 / Workspace 삭제.
	 * 호스트를 넘길 수 있게 되기 전(TOUR-11)에 정한 이름이라 VISITOR가 붙어 있다. 값은 DB CHECK 제약에 묶여 있어 바꾸지 않는다.
	 */
	public enum EndReason {
		VISITOR_ENDED, VISITOR_TIMEOUT, VISITOR_LEFT_WORKSPACE, WORKSPACE_DELETED
	}

	/** VISITOR는 지금 호스트(송출·녹화), VIEWER는 나머지 참여자다. 호스트를 넘기면 서로 바뀐다 (TOUR-11). */
	public enum TourRole {
		VISITOR, VIEWER
	}

	/** 참여자가 보고하는 WebRTC 연결 상태 (SIG-04) */
	public enum ConnectionState {
		CONNECTING, CONNECTED, DISCONNECTED
	}
}
