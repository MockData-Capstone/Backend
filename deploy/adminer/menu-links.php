<?php
// 왼쪽 테이블 목록에서 이름을 누르면 구조 대신 데이터(행 목록)를 바로 연다.
require_once('plugins/menu-links.php');

return new AdminerMenuLinks('select');
