-- 엔티티가 상대 테이블을 연관관계 대신 ID 숫자로만 들고 있던 컬럼에 외래 키를 건다.
-- 2026-12-07 운영 DB에서 24개 관계 모두 짝이 없는 행이 0개인 것을 확인했다.
--
-- 지우는 순서는 지금처럼 앱(이벤트 리스너)이 정한다. 외래 키는 그 순서가 틀렸을 때 데이터가 어긋나지 않게 막는다.
-- ON DELETE는 다음 기준으로 정했다.
--   SET NULL : "누가 했는지" 기록. 회원이 탈퇴해도 기록과 그때의 닉네임은 남기고 회원 연결만 끊는다.
--   CASCADE  : 부모가 없으면 의미가 없는 자식(녹화 조각·구간·동의).
--   기본값   : 앱이 부모보다 먼저 지우는 데이터(알림·푸시 구독·녹화 등). 순서가 틀리면 DB가 막는다.

-- 1. 탈퇴 뒤에도 남기는 "누가 했는지" 컬럼은 비울 수 있게 한다
ALTER TABLE tour_session ALTER COLUMN visitor_user_id DROP NOT NULL;
ALTER TABLE mini_game ALTER COLUMN started_by_user_id DROP NOT NULL;
ALTER TABLE mini_game_participant ALTER COLUMN user_id DROP NOT NULL;
ALTER TABLE mini_game_choice ALTER COLUMN user_id DROP NOT NULL;
ALTER TABLE tour_participant ALTER COLUMN user_id DROP NOT NULL;
ALTER TABLE recording_consent ALTER COLUMN user_id DROP NOT NULL;
ALTER TABLE house_condition ALTER COLUMN last_modified_by_user_id DROP NOT NULL;

-- 2. 회원 (탈퇴하면 연결만 끊는다)
ALTER TABLE tour_session ADD CONSTRAINT fk_tour_session_visitor_user FOREIGN KEY (visitor_user_id) REFERENCES users (id) ON DELETE SET NULL;
ALTER TABLE tour_session ADD CONSTRAINT fk_tour_session_host_user FOREIGN KEY (host_user_id) REFERENCES users (id) ON DELETE SET NULL;
ALTER TABLE mini_game ADD CONSTRAINT fk_mini_game_started_by_user FOREIGN KEY (started_by_user_id) REFERENCES users (id) ON DELETE SET NULL;
ALTER TABLE mini_game ADD CONSTRAINT fk_mini_game_visitor_user FOREIGN KEY (visitor_user_id) REFERENCES users (id) ON DELETE SET NULL;
ALTER TABLE mini_game_participant ADD CONSTRAINT fk_mini_game_participant_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE SET NULL;
ALTER TABLE mini_game_choice ADD CONSTRAINT fk_mini_game_choice_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE SET NULL;
ALTER TABLE tour_participant ADD CONSTRAINT fk_tour_participant_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE SET NULL;
ALTER TABLE recording_consent ADD CONSTRAINT fk_recording_consent_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE SET NULL;
ALTER TABLE house_condition ADD CONSTRAINT fk_house_condition_last_modified_by_user FOREIGN KEY (last_modified_by_user_id) REFERENCES users (id) ON DELETE SET NULL;

-- 3. 회원 (탈퇴할 때 앱이 먼저 지운다)
ALTER TABLE notification ADD CONSTRAINT fk_notification_user FOREIGN KEY (user_id) REFERENCES users (id);
ALTER TABLE push_subscription ADD CONSTRAINT fk_push_subscription_user FOREIGN KEY (user_id) REFERENCES users (id);
ALTER TABLE tour_recording ADD CONSTRAINT fk_tour_recording_recorder_user FOREIGN KEY (recorder_user_id) REFERENCES users (id);
ALTER TABLE recording_segment ADD CONSTRAINT fk_recording_segment_recorder_user FOREIGN KEY (recorder_user_id) REFERENCES users (id);

-- 4. 그룹·집보기·녹화
ALTER TABLE notification ADD CONSTRAINT fk_notification_workspace FOREIGN KEY (workspace_id) REFERENCES workspace (id);
ALTER TABLE tour_recording ADD CONSTRAINT fk_tour_recording_workspace FOREIGN KEY (workspace_id) REFERENCES workspace (id);
ALTER TABLE chat_message ADD CONSTRAINT fk_chat_message_tour FOREIGN KEY (tour_id) REFERENCES tour_session (id);
ALTER TABLE tour_recording ADD CONSTRAINT fk_tour_recording_tour FOREIGN KEY (tour_id) REFERENCES tour_session (id);
ALTER TABLE recording_chunk ADD CONSTRAINT fk_recording_chunk_recording FOREIGN KEY (recording_id) REFERENCES tour_recording (id) ON DELETE CASCADE;
ALTER TABLE recording_segment ADD CONSTRAINT fk_recording_segment_recording FOREIGN KEY (recording_id) REFERENCES tour_recording (id) ON DELETE CASCADE;
ALTER TABLE recording_consent ADD CONSTRAINT fk_recording_consent_recording FOREIGN KEY (recording_id) REFERENCES tour_recording (id) ON DELETE CASCADE;

-- 5. 분석·추천·후보지·미니게임
ALTER TABLE accepted_suggestion ADD CONSTRAINT fk_accepted_suggestion_analysis FOREIGN KEY (analysis_id) REFERENCES analysis (id);
ALTER TABLE candidate ADD CONSTRAINT fk_candidate_recommendation FOREIGN KEY (recommendation_id) REFERENCES recommendation (id) ON DELETE SET NULL;
ALTER TABLE tour_session ADD CONSTRAINT fk_tour_session_game FOREIGN KEY (game_id) REFERENCES mini_game (id) ON DELETE SET NULL;
-- tour_session.candidate_id에는 걸지 않는다: 투어 시작 때의 후보지 ID·이름(candidate_name)을 기록으로 남기는 칸이라,
-- 후보지가 지워져도 투어·녹화 이력에 그 ID와 이름을 그대로 보여 준다 (TourCandidateIntegrationTest).
