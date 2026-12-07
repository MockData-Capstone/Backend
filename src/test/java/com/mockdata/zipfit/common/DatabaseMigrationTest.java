package com.mockdata.zipfit.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.mockdata.zipfit.auth.AuthTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * DB 구조는 Flyway 마이그레이션(src/main/resources/db/migration)이 만든다.
 * 빈 테스트 DB에 마이그레이션이 적용되고, 앱이 시작할 때 엔티티와 구조가 맞는지(ddl-auto=validate) 확인된다.
 * 이 테스트는 그 결과 중 예전에 앱이 시작할 때 직접 고치던 칸(TourSchemaUpdater)이 마이그레이션에 들어 있는지 본다.
 */
class DatabaseMigrationTest extends AuthTestSupport {

	@Autowired
	JdbcTemplate jdbcTemplate;

	@Test
	@DisplayName("Flyway가 V1 기준 구조를 적용했다")
	void baselineApplied() {
		assertThat(jdbcTemplate.queryForObject(
			"select count(*) from flyway_schema_history where version = '1' and success", Integer.class)).isEqualTo(1);
	}

	@Test
	@DisplayName("TOUR-10 미니게임 없이 시작한 투어는 game_id가 비어 있어도 된다")
	void tourGameIdIsNullable() {
		assertThat(nullable("tour_session", "game_id")).isEqualTo("YES");
	}

	@Test
	@DisplayName("TOUR-07 녹화는 형식(mime_type)이 오기 전에도 만들 수 있다")
	void recordingMimeTypeIsNullable() {
		assertThat(nullable("tour_recording", "mime_type")).isEqualTo("YES");
	}

	@Test
	@DisplayName("TOUR-07 녹화 조각 내용은 bytea 칸에 저장한다 (대용량 객체 oid가 아니라서 행을 지우면 내용도 지워진다)")
	void recordingChunkIsBytea() {
		assertThat(jdbcTemplate.queryForObject(
			"select data_type from information_schema.columns"
				+ " where table_schema = current_schema() and table_name = 'recording_chunk' and column_name = 'data'",
			String.class)).isEqualTo("bytea");
	}

	private String nullable(String table, String column) {
		return jdbcTemplate.queryForObject(
			"select is_nullable from information_schema.columns"
				+ " where table_schema = current_schema() and table_name = ? and column_name = ?",
			String.class, table, column);
	}
}
