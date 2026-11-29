# FT8CN KR — 한국어 · 간헐 CQ 단순 안정판 소스

안드로이드 FT8 앱 **FT8CN**(원본: [N0BOY/FT8CN](https://github.com/N0BOY/FT8CN), 개발 BG7YOZ, MIT 라이선스)의
**한국어 UI + 간헐 CQ(주기적 Auto CQ) + ICOM Wi-Fi 연결 안정화** 개조판 소스입니다.
1층 베란다나 포터블 자리처럼 무전기를 오래 켜 두고 쓰는 상황을 생각해, 원작 0.93 에 꼭 필요한 것만 담백하게 손봤습니다.
원본의 라이선스와 저작권 표시(`LICENSE`)를 그대로 유지합니다.

- 앱 패키지 이름: `com.bg7yoz.ft8cn.kr` (원본 FT8CN 과 **나란히 설치** 가능)
- 앱 이름: `FT8CN KR`
- 버전: `0.93-kr1.1` (versionCode 20)

---

## 1. 원작에서 손본 것

### (1) 한국어 UI
- `ft8cn/app/src/main/res/values-ko/strings.xml` — 원본 `values/strings.xml`(영어)의 번역 대상 문자열을
  한국어 아마추어무선 용어로 옮겼습니다. (CQ 호출, 송신/수신, 워터폴, SWR, 호출부호, 그리드, 자동 응답, QSO 로그 등)
- `ft8cn/app/src/main/assets/*_ko.txt` — 앱 안의 도움말과 안내문을 한국어로 새로 썼습니다.
  설정 화면의 ⓘ 버튼과 `정보` 창이 이 파일들을 엽니다.
  `readme_ko.txt`(정보 창)에는 원작(BG7YOZ / N0BOY)과 한국어 번역·간헐 CQ 수정(DS2YTO) 크레딧이 들어 있습니다.
- 언어는 휴대폰의 시스템 언어를 따릅니다. 한국어 휴대폰이면 앱도 한국어로 뜹니다.
  (안드로이드 13 이상에서는 설정 > 앱 > FT8CN KR > 언어에서 앱 언어만 따로 고를 수도 있습니다.)

### (2) 간헐 CQ (주기적 Auto CQ)
CQ를 계속 내지 않고 **일정 시간마다 2~3번만 CQ를 내고 나머지는 수신만** 하도록 만든 기능입니다.
무전기 발열과 배터리가 걱정되는 자리에서 오래 켜 두기 좋습니다.

- 설정 화면의 두 항목
  - **간헐 CQ** : `꺼짐(연속)` / `5분마다` / `10분마다` / `15분마다` / `20분마다` / `30분마다` / `60분마다`
  - **1회 CQ 송신** : 한 번에 내는 CQ 횟수 `1~5회` (기본 3회)
- 설정은 데이터베이스에 저장되어 앱을 다시 켜도 유지됩니다. (키: `intervalCQ`, `intervalCQCount`)

| 상태 | 송신 |
|---|---|
| 간헐 CQ 꺼짐 | 원작과 같이 CQ를 계속 냅니다. |
| CQ 묶음 차례 | 내 송신 차례마다 CQ를 정한 횟수만큼 냅니다. (FT8은 15초 슬롯의 내 차례에만 송신하므로 3회면 약 1분) |
| 대기 | 송신하지 않고 **수신·디코드만** 합니다. |
| 누군가 내 호출부호를 부르거나 응답 | **즉시** 평소 자동 응답(Auto Answer) 교신으로 넘어갑니다. |
| 교신 종료 | 다시 간헐 CQ로 돌아가 CQ 묶음을 한 번 내고 대기합니다. |

- 화면 위쪽 대상 표시줄에 `간헐 10분 4:32` 처럼 남은 시간이 표시됩니다.
- 간헐 CQ로 대기하는 동안에는 송신 감시(Tx watchdog) 시간을 세지 않으므로, 감시를 짧게 두어도 대기 중에 꺼지지 않습니다.

### (3) ICOM IC-705 Wi-Fi(네트워크) 연결 안정화
IC-705 에 Wi-Fi 로 붙을 때 여러 번 다시 걸어야 붙거나, CI-V 는 되는데 워터폴(오디오)이 까맣게 남던 문제를 고쳤습니다.
`ft8cn/app/src/main/java/com/bg7yoz/ft8cn/icom/` 아래를 손봤습니다.

- 연결할 때 이전 Wi-Fi 세션(제어·CI-V·오디오 소켓과 시계)을 모두 닫고 0.4초 쉬었다가 붙습니다.
  (라디오는 한 번에 한 세션만 받습니다)
- `0x50` 상태 패킷의 오류 코드·포트 0 을 '거절'로 보고 1.5초 간격으로 최대 6번 스트림을 다시 요청합니다.
- 로그인 2.5초 뒤에도 오디오가 없으면 오디오 스트림을 새 포트로 다시 요청하고(최대 3번),
  그래도 없으면 깔끔히 닫고 한 번 자동 재연결합니다. (상태 토스트로 알려 줌)
- `IcomUdpClient`: 보내기 값이 스레드끼리 섞이던 문제, 받기 스레드가 새 소켓을 null 로 지우던 문제를 고쳤습니다.
- 닫기 안전화(중복 호출·토큰 시계 정지·AudioTrack 반납).
- **송신 중 오디오 끊김**: FT8 송신은 12.6~15초 이어지고 그동안 IC-705 는 수신 오디오를 줄입니다.
  송신 중(`isPttOn`)과 송신 종료 뒤 15초(`AUDIO_PTT_GRACE_MS`)는 끊김으로 보지 않고 다시 살펴봅니다.
  잘 듣다가 끊긴 경우는 25초(`AUDIO_GAP_ALERT_MS`), 연결 초기는 10초(`AUDIO_GAP_INITIAL_MS`)로 구분합니다.
  (예전에는 송신 중에 "오디오 스트림이 끊어졌다"며 스스로 연결을 닫았습니다)
- 연결 단계별 진단은 앱 내부 저장소의 `files/ft8cn_diag.txt` 에 `WIFI` 로 한 줄씩 남습니다. (`DiagLogger`)

### (4) 하단 탭 화면 전환 안정화
디코드·호출·스펙트럼·그리드·설정 탭을 오갈 때 화면이 하얗게 비거나 이전 화면이 남던 문제를 고쳤습니다.

- `ui/KeepStateFragmentNavigator` — 탭 화면을 지우지 않고 `show`/`hide` 로 전환합니다.
  두 번째부터는 바로 바뀌고, 각 화면의 목록·스크롤 위치·검색 조건도 그대로 남습니다.
- `ui/KeepStateNavHostFragment` — 그래프를 만들 때 위 내비게이터를 쓰도록 `main_activity.xml` 의
  `FragmentContainerView android:name` 을 이 클래스로 바꿨습니다.
- 탭 이동을 `NavOptions(popUpTo=디코드, launchSingleTop)` 한 번으로 바꿔, 중간 목적지에서 3분할 패널이
  먼저 접혀 이전 탭 화면(스펙트럼)이 전체 화면으로 남던 문제를 없앴습니다. (`tabSwitchTargetId`)
- `prepareNavHostForDisplay()` 가 미뤄 둔 화면 만들기를 `executePendingTransactions()` 로 먼저 끝내고,
  `hideStaleNavHostFragments()` 로 지금 화면이 아닌 프래그먼트를 확실히 숨긴 뒤에 패널을 접습니다.
- 뒤로가기 기록도 탭마다 쌓이지 않습니다.

### (5) 태블릿 가로 3분할 보기
태블릿을 가로로 두면 화면을 세 칸으로 나눠 씁니다.
왼쪽 스펙트럼·워터폴, 오른쪽 위 디코드 목록, 오른쪽 아래 호출 화면이 함께 뜹니다.

- 칸 사이 경계선(가운데 알약 모양 손잡이)을 끌어 크기를 바꿀 수 있고, 바꾼 크기는 앱을 다시 켜도 유지됩니다.
  (스펙트럼 30~75%, 디코드 20~80%)
- 하단 [스펙트럼] 탭이 3분할을 열고, 한 번 더 누르면 스펙트럼 단독으로 접힙니다.
  [디코드] 탭은 디코드 목록만(태블릿 가로에서는 2열), [호출] 탭은 호출 창 + QSO 로그 2분할로 열립니다.
- 마지막에 보던 화면은 앱을 다시 켜도 그대로입니다.

---

## 2. 빌드 방법 (우분투 / 윈도우 WSL Ubuntu)

```bash
git clone https://github.com/jangsh1015/charge-Public-.git ft8cn-kr
cd ft8cn-kr
chmod +x build_apk.sh
./build_apk.sh
```

스크립트가 자동으로 하는 일:

1. `openjdk-17-jdk`, `unzip`, `wget`, `curl` 설치 (이미 있으면 건너뜀)
2. Android SDK Command-line Tools 내려받아 `~/Android/Sdk/cmdline-tools/latest` 에 설치
3. `platform-tools`, `platforms;android-33`, `build-tools;33.0.2` 설치 + 라이선스 동의
4. `./gradlew assembleDebug` 실행 → `ft8cn/app/build/outputs/apk/debug/app-debug.apk`
5. APK 를 소스 폴더(`FT8CN_KR.apk`)와 윈도우 다운로드 폴더로 복사

### 빌드 요구 사항

| 항목 | 값 |
|---|---|
| Gradle | 7.5 (wrapper 자동 다운로드) |
| Android Gradle Plugin | 7.4.1 |
| JDK | **17** |
| compileSdk / targetSdk | 33 |
| buildToolsVersion | 33.0.2 |
| minSdk | 23 |
| NDK / CMake | **필요 없음** (`app/libs/<abi>/libft8cn.so` 미리 빌드된 라이브러리 사용) |

### 설치

APK 를 휴대폰으로 옮겨 눌러 설치하거나, USB 디버깅을 켠 경우:

```bash
adb install -r ft8cn/app/build/outputs/apk/debug/app-debug.apk
```

---

## 3. 정적 검사

빌드 전에 아래 명령으로 소스를 점검할 수 있습니다 (파이썬 3 + `pip install javalang`).

```bash
python3 tools/check_source.py     # XML·Java 문법·리소스 참조·문자열
python3 tools/sim_interval_cq.py  # 간헐 CQ 상태 전이 모의 시험
```

검사 항목: 모든 XML well-formed, 모든 Java 파일 문법 파싱, `R.string`/`@string`/`R.id`/`@id`/`R.layout`
참조가 실제로 정의되어 있는지, `values-ko` 가 기본 `values` 와 이름·포맷 지정자(`%s`, `%d`, `%.1f`)가
정확히 맞는지.

---

## 4. 라이선스와 출처

- 원본: FT8CN — https://github.com/N0BOY/FT8CN (개발 BG7YOZ, MIT License)
- 이 소스는 원본 `release` 브랜치 커밋 `a98fbfa` (2025-01-05, 버전 0.93) 를 기준으로 개조했습니다.
- 이 개조판도 같은 MIT 라이선스를 따르며 `LICENSE` 파일을 그대로 두었습니다.
- FT8/FT4 프로토콜: Steve Franke (K9AN), Bill Somerville (G4WJS), Joe Taylor (K1JT).
- 아마추어무선 면허 없이 송신하는 것은 불법입니다. 각국 법규를 지켜 사용하세요.
