package com.mockdata.zipfit.tour;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import com.mockdata.zipfit.auth.AuthTestSupport;
import com.mockdata.zipfit.tour.service.TourSchemaUpdater;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 앱 시작 때 기존 표의 NOT NULL을 푼다.
 * TOUR-10 미니게임 없이 시작한 투어(tour_session.game_id), TOUR-07 형식이 오기 전의 녹화(tour_recording.mime_type).
 */
class TourSchemaUpdaterTest extends AuthTestSupport {

	@Autowired
	JdbcTemplate jdbcTemplate;
	@Autowired
	TourSchemaUpdater schemaUpdater;

	@Test
	@DisplayName("앱이 시작하면 game_id가 비어도 되고, NOT NULL이 남은 옛 표도 풀며, 여러 번 실행해도 된다")
	void dropGameIdNotNull() {
		assertThat(nullable("tour_session", "game_id")).isEqualTo("YES");

		// 운영·로컬 DB처럼 NOT NULL이 남아 있는 옛 표를 만든다. 테스트가 실패해도 마지막에 다시 푼다.
		jdbcTemplate.execute("alter table tour_session alter column game_id set not null");
		try {
			assertThat(nullable("tour_session", "game_id")).isEqualTo("NO");
			schemaUpdater.afterPropertiesSet();
			assertThat(nullable("tour_session", "game_id")).isEqualTo("YES");

			// 이미 풀려 있으면 PostgreSQL은 오류 없이 넘어간다.
			assertThatCode(() -> jdbcTemplate.execute("alter table tour_session alter column game_id drop not null"))
				.doesNotThrowAnyException();
		} finally {
			jdbcTemplate.execute("alter table tour_session alter column game_id drop not null");
		}
	}

	@Test
	@DisplayName("TOUR-07 앱이 시작하면 녹화 형식(mime_type)이 비어도 되고, NOT NULL이 남은 옛 표도 푼다")
	void dropRecordingMimeTypeNotNull() {
		assertThat(nullable("tour_recording", "mime_type")).isEqualTo("YES");

		jdbcTemplate.execute("alter table tour_recording alter column mime_type set not null");
		try {
			assertThat(nullable("tour_recording", "mime_type")).isEqualTo("NO");
			schemaUpdater.afterPropertiesSet();
			assertThat(nullable("tour_recording", "mime_type")).isEqualTo("YES");
		} finally {
			jdbcTemplate.execute("alter table tour_recording alter column mime_type drop not null");
		}
	}

	@Test
	@DisplayName("TOUR-07 녹화 조각 내용은 bytea 칸에 저장한다 (대용량 객체 oid가 아니라서 행을 지우면 내용도 지워진다)")
	void recordingChunkIsBytea() {
		assertThat(jdbcTemplate.queryForObject(
			"select data_type from information_schema.columns"
				+ " where table_schema = current_schema() and table_name = 'recording_chunk' and column_name = 'data'",
			String.class)).isEqualTo("bytea");
	}

	@Test
	@DisplayName("DB 오류로 풀지 못해도 앱 시작을 막지 않는다")
	void failureDoesNotStopStartup() {
		JdbcTemplate failing = mock(JdbcTemplate.class);
		doThrow(new DataAccessResourceFailureException("connection refused")).when(failing).execute(anyString());

		assertThatCode(() -> new TourSchemaUpdater(failing).afterPropertiesSet()).doesNotThrowAnyException();
	}

	private String nullable(String table, String column) {
		return jdbcTemplate.queryForObject(
			"select is_nullable from information_schema.columns"
				+ " where table_schema = current_schema() and table_name = ? and column_name = ?",
			String.class, table, column);
	}
}
