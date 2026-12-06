package com.mockdata.zipfit.tour.entity;

/** 투어 녹화에서 쓰는 값들 (TOUR-07~09) */
public final class RecordingEnums {

	private RecordingEnums() {
	}

	/**
	 * PENDING_CONSENT: 참여자 동의를 받는 중 / RECORDING: 녹화 중 /
	 * COMPLETED: 녹화가 끝나 다시 볼 수 있다 / CANCELLED: 거절·시간 초과로 녹화하지 않았다.
	 * 2026-12-06부터 녹화는 투어 시작 때 RECORDING으로 만든다. PENDING_CONSENT·CANCELLED는 그 전에 만든 행에만 있다.
	 * DB check 제약 때문에 값을 지우거나 더하지 않는다.
	 */
	public enum RecordingStatus {
		PENDING_CONSENT, RECORDING, COMPLETED, CANCELLED;

		public boolean isActive() {
			return this == PENDING_CONSENT || this == RECORDING;
		}
	}

	/**
	 * STOPPED: 참여자가 녹화를 멈춤 / CONSENT_WITHDRAWN: 녹화 중에 참여자가 동의를 철회 / REFUSED: 동의를 거절 /
	 * CONSENT_TIMEOUT: 제한 시간 안에 모두 동의하지 않음 / TOUR_ENDED: 투어가 끝남 /
	 * VISITOR_RECONNECTED: 방문자가 화면을 새로 열어 녹화가 이어지지 않음 / SIZE_LIMIT: 최대 크기를 넘음.
	 * 2026-12-06부터 녹화가 끝나는 경우는 TOUR_ENDED·SIZE_LIMIT뿐이다. 나머지는 그 전에 만든 행에만 있다.
	 */
	public enum RecordingEndReason {
		STOPPED, CONSENT_WITHDRAWN, REFUSED, CONSENT_TIMEOUT, TOUR_ENDED, VISITOR_RECONNECTED, SIZE_LIMIT
	}

	public enum ConsentDecision {
		PENDING, AGREED, REFUSED
	}
}
