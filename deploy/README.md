# 배포

EC2 한 대에서 Docker 컨테이너 4개로 <https://zipfitland.com>을 서비스한다. DB는 같은 리전의 RDS다.

| 컨테이너 | 역할 |
|---|---|
| `app` | 백엔드 |
| `caddy` | HTTPS 인증서. `/api`·`/ws`·`/uploads`는 백엔드로, 나머지는 프론트로 보낸다 |
| `coturn` | TURN 서버. P2P가 막힌 환경에서 투어 영상을 중계한다 |
| `adminer` | DB 관리 화면 |

## 배포하는 방법

`develop`에서 `main`으로 PR을 올려 merge한다. CI가 통과하면 서버가 2분마다 확인해 자동으로 교체한다. Backend와 Frontend가 같다.

## 문서

| 번호 | 문서 | 볼 때 |
|---|---|---|
| 0 | [배포용 DB](docs/0_배포용_DB.md) | DB 접속, 백업, 되살리기 |
| 1 | [EC2](docs/1_EC2.md) | 서버 사양, 새 서버 만들기, 비용 |
| 2 | [도메인](docs/2_도메인.md) | DNS, 인증서 |
| 3 | [서버 접속](docs/3_서버_접속.md) | 서버에 들어갈 때 |
| 4 | [설정·비밀값](docs/4_설정과_비밀값.md) | 환경 변수를 바꿀 때 |
| 5 | [백엔드 배포](docs/5_백엔드_배포.md) | 배포 기록 확인, 되돌리기 |
| 6 | [프론트 배포](docs/6_프론트_배포.md) | 배포 기록 확인, 카카오 등록 |
| 7 | [AI 서버 연결](docs/7_AI서버_연결.md) | GPU PC 연결, 추천이 안 될 때 |
| 8 | [DB 관리 화면](docs/8_DB_관리화면.md) | 브라우저에서 운영 데이터를 볼 때 |

## 자주 쓰는 명령

서버에서 실행한다.

```bash
cd ~/Backend/deploy
docker compose ps                 # 상태
docker compose logs -f app        # 백엔드 로그 (나가기: Ctrl+C)
docker compose logs -f caddy      # HTTPS·프록시 로그
docker compose restart app        # 백엔드만 다시 시작
```
