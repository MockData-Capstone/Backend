-- AUTH-06·WS-04 탈퇴한 회원의 녹화와 지운 Workspace의 녹화는 응답 뒤에 지운다.
-- 영상 조각(recording_chunk, bytea)을 지우는 데 수십 초가 걸려서, 탈퇴·Workspace 삭제 트랜잭션에서는 녹화를 DELETING으로만 바꾸고
-- 커밋 뒤 백그라운드(남으면 RecordingScheduler)가 지운다. 그동안 회원·투어·Workspace 행이 먼저 지워지므로
-- 녹화가 그 행을 가리키는 칸은 다른 회원 참조 칸(tour_participant 등)처럼 지워지면 비운다.

ALTER TABLE tour_recording ALTER COLUMN workspace_id DROP NOT NULL;
ALTER TABLE tour_recording DROP CONSTRAINT fk_tour_recording_workspace;
ALTER TABLE tour_recording ADD CONSTRAINT fk_tour_recording_workspace
    FOREIGN KEY (workspace_id) REFERENCES workspace (id) ON DELETE SET NULL;

ALTER TABLE tour_recording ALTER COLUMN tour_id DROP NOT NULL;
ALTER TABLE tour_recording DROP CONSTRAINT fk_tour_recording_tour;
ALTER TABLE tour_recording ADD CONSTRAINT fk_tour_recording_tour
    FOREIGN KEY (tour_id) REFERENCES tour_session (id) ON DELETE SET NULL;

ALTER TABLE tour_recording ALTER COLUMN recorder_user_id DROP NOT NULL;
ALTER TABLE tour_recording DROP CONSTRAINT fk_tour_recording_recorder_user;
ALTER TABLE tour_recording ADD CONSTRAINT fk_tour_recording_recorder_user
    FOREIGN KEY (recorder_user_id) REFERENCES users (id) ON DELETE SET NULL;

ALTER TABLE recording_segment ALTER COLUMN recorder_user_id DROP NOT NULL;
ALTER TABLE recording_segment DROP CONSTRAINT fk_recording_segment_recorder_user;
ALTER TABLE recording_segment ADD CONSTRAINT fk_recording_segment_recorder_user
    FOREIGN KEY (recorder_user_id) REFERENCES users (id) ON DELETE SET NULL;

ALTER TABLE tour_recording DROP CONSTRAINT tour_recording_status_check;
ALTER TABLE tour_recording ADD CONSTRAINT tour_recording_status_check
    CHECK (status IN ('PENDING_CONSENT', 'RECORDING', 'COMPLETED', 'CANCELLED', 'DELETING'));
