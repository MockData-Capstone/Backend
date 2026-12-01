<?php

/** zipfit 팀 DB 관리 화면 설정 (docker-compose.yml이 adminer 컨테이너의 plugins-enabled에 넣는다)
*
* - caddy에서 팀 공용 비밀번호를 통과하면 Adminer 로그인 폼 없이 팀 DB 계정(zipfit_team)으로 바로 들어간다.
*   계정 정보는 서버 ~/.zipfit-db-admin의 TEAM_DB_USER·TEAM_DB_PASSWORD (docker-compose.yml env_file).
*   값이 없으면 아무것도 바꾸지 않고 원래 로그인 폼이 나온다.
* - 데이터베이스 목록에는 zipfit만 보여 준다 (RDS 기본 DB인 postgres·rdsadmin 등은 숨김, 보안 기능은 아님).
*/
class ZipfitTeam extends Adminer\Plugin {
	private $ready;

	function __construct() {
		$server = getenv('ADMINER_DEFAULT_SERVER');
		$user = getenv('TEAM_DB_USER');
		$password = getenv('TEAM_DB_PASSWORD');
		$this->ready = ($server != '' && $user != '' && $password != '');
		// 이 세션에 아직 로그인 정보가 없을 때만(첫 접속, 로그아웃·세션 만료 뒤) 로그인 폼을 대신 채워 보낸다.
		// 세션은 이미 시작됐고 Adminer가 로그인 처리를 하기 전에 플러그인이 만들어지므로 여기서 넣으면 된다.
		$loggedIn = isset($_SESSION['pwds']['pgsql'][$server][$user]);
		if ($this->ready && !$loggedIn && !$_POST) {
			$_POST['auth'] = array(
				'driver' => 'pgsql',
				'server' => $server,
				'username' => $user,
				'password' => $password,
				'db' => 'zipfit',
			);
		}
	}

	/** 위에서 채운 로그인은 폼을 거치지 않아 CSRF 토큰이 없다. 앞단 caddy 비밀번호가 그 역할을 한다. */
	function verifyLoginToken() {
		return ($this->ready ? false : null);
	}

	function databases($flush = true) {
		return array('zipfit');
	}

	function name() {
		return "<a href='?' id='h1'>zipfit DB</a>";
	}
}

return new ZipfitTeam();
