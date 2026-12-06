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

/** TOUR-10 미니게임 없이 시작한 투어를 저장할 수 있도록 tour_session.game_id의 NOT NULL을 앱 시작 때 푼다. */
class TourSchemaUpdaterTest extends AuthTestSupport {

	@Autowired
	JdbcTemplate jdbcTemplate;
	@Autowired
	TourSchemaUpdater schemaUpdater;

	@Test
	@DisplayName("앱이 시작하면 game_id가 비어도 되고, NOT NULL이 남은 옛 표도 풀며, 여러 번 실행해도 된다")
	void dropGameIdNotNull() {
		assertThat(gameIdNullable()).isEqualTo("YES");

		// 운영·로컬 DB처럼 NOT NULL이 남아 있는 옛 표를 만든다. 테스트가 실패해도 마지막에 다시 푼다.
		jdbcTemplate.execute("alter table tour_session alter column game_id set not null");
		try {
			assertThat(gameIdNullable()).isEqualTo("NO");
			schemaUpdater.afterPropertiesSet();
			assertThat(gameIdNullable()).isEqualTo("YES");

			// 이미 풀려 있으면 PostgreSQL은 오류 없이 넘어간다.
			assertThatCode(() -> jdbcTemplate.execute("alter table tour_session alter column game_id drop not null"))
				.doesNotThrowAnyException();
		} finally {
			jdbcTemplate.execute("alter table tour_session alter column game_id drop not null");
		}
	}

	@Test
	@DisplayName("DB 오류로 풀지 못해도 앱 시작을 막지 않는다")
	void failureDoesNotStopStartup() {
		JdbcTemplate failing = mock(JdbcTemplate.class);
		doThrow(new DataAccessResourceFailureException("connection refused")).when(failing).execute(anyString());

		assertThatCode(() -> new TourSchemaUpdater(failing).afterPropertiesSet()).doesNotThrowAnyException();
	}

	private String gameIdNullable() {
		return jdbcTemplate.queryForObject(
			"select is_nullable from information_schema.columns"
				+ " where table_schema = current_schema() and table_name = 'tour_session' and column_name = 'game_id'",
			String.class);
	}
}
