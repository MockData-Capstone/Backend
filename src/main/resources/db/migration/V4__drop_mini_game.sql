-- 미니게임을 없앤다. 투어는 미니게임 없이 시작한다(TOUR-10).
-- 투어 이력은 그대로 두고 미니게임과 잇던 칸(외래 키·UNIQUE 포함)만 지운다.
ALTER TABLE tour_session DROP COLUMN game_id;
DROP TABLE mini_game_choice;
DROP TABLE mini_game_participant;
DROP TABLE mini_game;
