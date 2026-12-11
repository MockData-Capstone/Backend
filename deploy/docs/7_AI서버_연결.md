# 7. AI 서버 연결

AI 서버는 AI 담당 팀원의 GPU PC에서 돈다. PC가 공유기 뒤에 있어 인터넷에서 바로 들어올 수 없으므로 EC2와 PC를 Tailscale(WireGuard 기반 사설망)로 묶는다.

```
브라우저 ──HTTPS──> EC2 (caddy → app) ──Tailscale──> GPU PC (AI 서버 :8700 → LLM, VLM)
```

| 기기 | Tailscale 이름 | 주소 |
|---|---|---|
| EC2 | `zipfit-ec2` | 100.81.67.99 |
| GPU PC | `zipfit-ai-pc` | 100.121.45.98 |

- 백엔드는 `AI_BASE_URL`로 AI 서버를 찾는다. 다른 설정처럼 Parameter Store의 `/zipfit/prod/AI_BASE_URL`에 `http://100.121.45.98:8700`을 둔다 ([설정·비밀값](4_설정과_비밀값.md), 끝에 `/`를 붙이지 않는다).
- AI 서버는 PC의 Tailscale 주소에만 열려 있고, Windows 방화벽도 Tailscale 대역(100.64.0.0/10)만 받는다. EC2 보안 그룹은 바꿀 필요가 없다 (Tailscale은 나가는 연결만 쓴다).
- 서버 DNS 설정은 그대로 두려고 `tailscale up --hostname zipfit-ec2 --accept-dns=false`로 넣었다.

GPU PC에서 AI 서버를 켜는 방법은 AI 저장소 [팀 PC에서 켜기](https://github.com/MockData-Capstone/AI/blob/develop/docs/실행/1_팀PC에서_켜기.md)에 있다.

## 새 서버에 연결하기

```bash
curl -fsSL https://tailscale.com/install.sh | sh
sudo tailscale up --hostname zipfit-ec2 --accept-dns=false
# 출력된 https://login.tailscale.com/a/... 를 GPU PC를 등록한 계정 주인에게 보내 그 계정으로 승인받는다 (다른 계정이면 다른 사설망이 된다)
tailscale status                                   # zipfit-ai-pc 가 보여야 한다
curl -s http://100.121.45.98:8700/health           # {"llm": {..., "ok": true}, "kakao": true, ...}
```

백엔드 컨테이너 안에서도 닿는지 본다 (`~/Backend/deploy`에서): `docker run --rm --network container:$(docker compose ps -q app) curlimages/curl -s http://100.121.45.98:8700/health`

## 확인

`~/Backend/deploy`에서 실행한다. 아무것도 안 나오면 실제 AI 서버를 쓰는 중이다.

```bash
docker compose logs app | grep -i FakeAiClient
```

## 별첨. 문제가 있을 때

- **PC가 꺼져 있거나 절전이면**: 추천 요청은 연결 대기 3초 뒤 실패하고 분석이 실패(`AI_ERROR`)로 끝난다. 후보지의 경사도·진입성은 그 항목만 비어서 나온다. 사이트는 멈추지 않는다. 시연 기간에는 PC 절전을 끈다.
- **가짜 응답으로 되돌리기**: Parameter Store의 값을 지운다. 2분 안에 서버가 `.env`를 다시 만들고 백엔드를 다시 띄운다.
  ```bash
  aws ssm delete-parameter --region ap-northeast-2 --name /zipfit/prod/AI_BASE_URL
  ```
- **기기 키 만료**: Tailscale 기기 키는 기본 180일 뒤 만료된다. https://login.tailscale.com/admin/machines 에서 두 기기 모두 **Disable key expiry**를 켜 둔다.
