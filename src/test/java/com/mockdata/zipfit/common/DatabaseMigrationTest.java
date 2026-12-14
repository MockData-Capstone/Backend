package com.mockdata.zipfit.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.mockdata.zipfit.auth.AuthTestSupport;
import java.util.Map;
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
	@DisplayName("V2: ID로만 들고 있던 관계에 외래 키가 걸린다 (탈퇴해도 남기는 기록은 SET NULL, 녹화 조각은 CASCADE)")
	void foreignKeys() {
		assertThat(jdbcTemplate.queryForObject(
			"select count(*) from flyway_schema_history where version = '2' and success", Integer.class)).isEqualTo(1);

		Map<String, String> setNull = Map.of(
			"tour_session", "visitor_user_id", "tour_participant", "user_id", "recording_consent", "user_id",
			"house_condition", "last_modified_by_user_id");
		setNull.forEach((table, column) -> {
			assertThat(deleteRule(table, column)).as(table + "." + column).isEqualTo("SET NULL");
			assertThat(nullable(table, column)).as(table + "." + column).isEqualTo("YES");
		});
		assertThat(deleteRule("recording_chunk", "recording_id")).isEqualTo("CASCADE");
		assertThat(deleteRule("recording_segment", "recording_id")).isEqualTo("CASCADE");
		assertThat(deleteRule("notification", "user_id")).isEqualTo("NO ACTION");
	}

	@Test
	@DisplayName("V4: 미니게임 테이블과 투어의 game_id 칸이 없다")
	void miniGameDropped() {
		assertThat(jdbcTemplate.queryForObject(
			"select count(*) from information_schema.columns where table_schema = current_schema()"
				+ " and (table_name like 'mini_game%' or (table_name = 'tour_session' and column_name = 'game_id'))",
			Integer.class)).isZero();
	}

	@Test
	@DisplayName("V5: 녹화가 가리키는 회원·투어·Workspace가 먼저 지워지면 그 칸을 비우고(SET NULL), 녹화 상태에 DELETING을 쓸 수 있다")
	void deferredRecordingPurge() {
		assertThat(jdbcTemplate.queryForObject(
			"select count(*) from flyway_schema_history where version = '5' and success", Integer.class)).isEqualTo(1);
		Map<String, String> setNull = Map.of(
			"tour_recording.recorder_user_id", "tour_recording", "recording_segment.recorder_user_id", "recording_segment",
			"tour_recording.workspace_id", "tour_recording", "tour_recording.tour_id", "tour_recording");
		setNull.forEach((qualified, table) -> {
			String column = qualified.substring(qualified.indexOf('.') + 1);
			assertThat(deleteRule(table, column)).as(qualified).isEqualTo("SET NULL");
			assertThat(nullable(table, column)).as(qualified).isEqualTo("YES");
		});
		assertThat(jdbcTemplate.queryForObject(
			"select pg_get_constraintdef(oid) from pg_constraint where conname = 'tour_recording_status_check'",
			String.class)).contains("DELETING");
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

	/** 그 컬럼에 걸린 외래 키의 ON DELETE 규칙. 외래 키가 없으면 null */
	private String deleteRule(String table, String column) {
		return jdbcTemplate.query(
			"select rc.delete_rule from information_schema.referential_constraints rc"
				+ " join information_schema.key_column_usage k on k.constraint_name = rc.constraint_name and k.constraint_schema = rc.constraint_schema"
				+ " where k.table_schema = current_schema() and k.table_name = ? and k.column_name = ?",
			rs -> rs.next() ? rs.getString(1) : null, table, column);
	}

	private String nullable(String table, String column) {
		return jdbcTemplate.queryForObject(
			"select is_nullable from information_schema.columns"
				+ " where table_schema = current_schema() and table_name = ? and column_name = ?",
			String.class, table, column);
	}
}
