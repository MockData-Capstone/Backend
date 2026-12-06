package com.mockdata.zipfit.tour.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.DependsOn;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 이미 만들어진 표에서 칸의 NOT NULL을 앱이 시작할 때 푼다.
 * ddl-auto=update는 새 칸은 더하지만 기존 칸의 NOT NULL은 풀지 않는다.
 * <ul>
 *   <li>TOUR-10 tour_session.game_id: 미니게임 없이 시작한 투어는 비어 있다.</li>
 *   <li>TOUR-07 tour_recording.mime_type: 녹화는 투어 시작 때 만들고 형식은 화면이 첫 구간을 열 때 온다.</li>
 * </ul>
 * 이미 풀려 있으면 PostgreSQL이 아무 일도 하지 않으므로 시작할 때마다 실행해도 된다.
 * JPA가 표를 만들거나 고친 뒤에 실행되도록 entityManagerFactory 다음에 만든다.
 */
@Slf4j
@Component
@DependsOn("entityManagerFactory")
@RequiredArgsConstructor
public class TourSchemaUpdater implements InitializingBean {

	static final String DROP_GAME_ID_NOT_NULL = "alter table tour_session alter column game_id drop not null";
	static final String DROP_RECORDING_MIME_TYPE_NOT_NULL = "alter table tour_recording alter column mime_type drop not null";

	private final JdbcTemplate jdbcTemplate;

	@Override
	public void afterPropertiesSet() {
		dropGameIdNotNull();
		dropRecordingMimeTypeNotNull();
	}

	/** 실패하면 녹화 저장이 실패해 새 투어 시작도 실패하므로 로그로 알린다. */
	void dropRecordingMimeTypeNotNull() {
		try {
			jdbcTemplate.execute(DROP_RECORDING_MIME_TYPE_NOT_NULL);
		} catch (DataAccessException e) {
			log.error("tour_recording.mime_type NOT NULL 해제 실패: 새 투어 시작이 실패한다", e);
		}
	}

	/** 실패해도 다른 기능은 돌도록 앱 시작을 막지 않는다. 이때 새 투어 시작만 실패하므로 로그로 알린다. */
	void dropGameIdNotNull() {
		try {
			jdbcTemplate.execute(DROP_GAME_ID_NOT_NULL);
		} catch (DataAccessException e) {
			log.error("tour_session.game_id NOT NULL 해제 실패: 새 투어 시작이 실패한다", e);
		}
	}
}
