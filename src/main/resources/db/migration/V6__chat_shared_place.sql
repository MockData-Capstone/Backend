-- 대화에 공유한 집 주소 카드 (CHAT-01, LOC-03). 일반 메시지는 모두 NULL이다.
ALTER TABLE chat_message
    ADD COLUMN place_name character varying(100),
    ADD COLUMN place_address character varying(200),
    ADD COLUMN place_latitude double precision,
    ADD COLUMN place_longitude double precision,
    ADD COLUMN place_vehicle_access character varying(10),
    ADD COLUMN place_width_meters double precision,
    ADD COLUMN place_slope_average_percent double precision,
    ADD COLUMN place_slope_grade character varying(10);
