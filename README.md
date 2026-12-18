# Minimal Keyboard KR

미니멀폰 **MP01** 물리 키보드에서 한글을 제대로 입력하기 위한 입력기(IME)입니다.

[rickybrent/minimal-symlayer-keyboard](https://github.com/rickybrent/minimal-symlayer-keyboard)를 바탕으로 한글 입력 버그를 고치고 한국어 사용자에게 맞게 다듬었습니다. 원본 앱과 패키지 ID가 달라서 **두 앱을 함께 설치할 수 있습니다.**

## 원본과 다른 점

### 한글 입력 버그 수정
| 입력 | 원본 | 이 앱 |
|---|---|---|
| 문장 첫머리에서 `dkssud` (자동 대문자 켜짐) | 영문 `K`가 섞이거나 `r`이 `ㄲ`이 됨 | `안녕` |
| Shift + `k` | 영문 `K` | `ㅏ` |
| `rr`, `qq`, `ee` | `ㄲ`, `ㅃ`, `ㄸ` | `ㄱㄱ`, `ㅂㅂ`, `ㄷㄷ` (쌍자음은 Shift로 입력) |
| `rkE` (가 + ㄸ) | `갇` | `가ㄸ` |
| 조합 중 MP01 점 키 (`r` `k` 점 `s` `k`) | `.나` | `가.나` |
| 조합 중 Enter, 방향키, Sym, Ctrl 단축키, 이모지 피커 | 다음 글자가 기존 글자를 덮어쓰거나 엉뚱한 곳에 입력됨 | 조합 중인 글자를 먼저 확정 |
| 조합 중 커서 이동, 전송 버튼으로 입력창 비움 | 이전 글자가 다시 나타남 | 이전 조합을 버림 |

이 중 버그 수정은 원본 프로젝트에도 [PR #7](https://github.com/rickybrent/minimal-symlayer-keyboard/pull/7)로 보냈습니다.

### 한국어 사용자용 변경
- 한국어 입력이 기본으로 켜져 있습니다.
- 상태 표시줄에 현재 입력 모드가 항상 표시됩니다. 한글은 "가"(Shift를 누르면 "까"), 영어는 "A"입니다.
- 마지막으로 쓰던 한/영 모드를 기억해서, 키보드가 다시 시작돼도 이어집니다.
- 전자잉크 화면에 맞춰 화면을 새로 그렸습니다.
  - 흑백 고대비, 큰 글씨, 켜짐/꺼짐을 글자로 표시
  - 설정은 상태 카드가 있는 홈과 주제별 하위 화면으로 나눴고, 앱 안에 '키보드 사용법' 화면을 넣었습니다
  - 이모지 선택창은 [이모지] [클립보드] [Sym 키] 글자 탭으로 바꿨습니다
- MP01에는 굵은 한글 글꼴이 없어서, Noto Sans KR Bold·Medium의 일부 글자(KS X 1001 한글 2,350자와 영문)를 앱에 넣었습니다 (SIL Open Font License 1.1).
- 설정 화면, 이모지·클립보드 검색창 등 화면 문구를 한국어로 바꿨습니다.
- 이모지를 한국어로 검색할 수 있습니다. 한글 모드에서 검색창에 "웃음", "하트", "ㅎㅎ"처럼 치면 되고, "사랑"을 치는 도중("살")에도 결과가 이어집니다. 이름과 키워드는 유니코드 CLDR 한국어 데이터를 씁니다(Unicode License).
- 원본과 구분되는 "한" 아이콘을 씁니다.

## 사용법
- **한/영 전환**: 오른쪽 Shift를 0.5초 이상 눌렀다 떼거나, 오른쪽 Shift를 누른 채 Space
- **숫자·기호**: 한글 모드에서는 `Alt`+키로 입력합니다.
- **Sym 키 + W A S D**: 방향키, **Sym + X C V**: 잘라내기·복사·붙여넣기
- **이모지 키 + V**: 클립보드 기록
- **이모지 키 + K**: 모드를 잘못 알고 친 글 바꾸기. `dkssud` → `안녕`, `애ㅡ` → `dom`. 커서 앞에서 다른 문자(한글이나 영어)가 나올 때까지를 바꾸고, 글을 선택했으면 선택한 부분을 바꿉니다. 한 번 더 누르면 되돌아갑니다.
- **이모지 키 + O**: 최근 10분 안에 문자로 받은 인증번호 입력. 설정 첫 화면에서 '문자 인증번호 입력'을 켜야 하며, 켤 때 문자 읽기 권한을 요청합니다. 문자는 폰 밖으로 나가지 않습니다(앱에 인터넷 권한이 없습니다).
- **이모지 키 + H**: 두벌식 자판 보기. 키마다 어떤 자모가 나오는지 보여 주고, 띄운 채로 그대로 입력할 수 있습니다. 이모지 선택창의 '자판' 탭에서도 열 수 있습니다.
- **이모지 키 + N**: 빠른 메모. 쓰고 Enter를 누르면 저장되고, 저장한 메모를 누르면 지금 입력창에 들어갑니다. 메모는 폰 안에만 저장됩니다.
- **숫자 칸**: 전화번호·금액·PIN·날짜 칸에서는 Alt 없이 키 왼쪽 위의 숫자·기호가 나옵니다. 설정에서 끌 수 있습니다.
- **Alt + Backspace**: 단어 하나 지우기. "사과를"처럼 조사가 붙은 어절을 통째로 지웁니다.
- **Sym + Alt + ← →**: 단어 단위로 커서 이동 (Shift를 함께 누르면 선택)
- **앱 바로 실행**: 설정의 '앱 바로 실행'에서 이모지 키 + 글자에 원하는 앱을 지정합니다(예: D → 카카오톡). 기본 앱 단축키(E 이메일, S 문자 등)도 바꿀 수 있고, V·K·O·M·Q는 키보드 기능에 쓰여 지정할 수 없습니다.
- **자동 영어 전환**: 비밀번호, 이메일, 웹 주소 칸에 들어가면 영어로 바뀌고 나오면 원래 모드로 돌아옵니다. 설정에서 끌 수 있습니다.

키별 기능은 키보드 그림이 들어간 안내 페이지 [docs/guide/index.html](docs/guide/index.html)에 정리돼 있습니다. 내려받아 브라우저로 열면 됩니다.

## 설치
1. [Releases](https://github.com/ZZANZU/minimal-keyboard-kr/releases/latest)에서 `minimal-keyboard-kr-<버전>.apk`를 내려받습니다.
2. 폰에서 APK를 열어 설치합니다. 처음이면 파일을 연 앱(브라우저, 파일 앱 등)에 "출처를 알 수 없는 앱 설치"를 허용해야 합니다.
3. 설정 → 시스템 → 키보드 → 화상 키보드 관리에서 **Minimal Keyboard KR**을 켜고 기본 키보드로 선택합니다.
4. 앱을 열면 첫 화면에서 키보드 상태와 지금 입력 모드를 확인할 수 있습니다.

원본 Minimal SymLayer Keyboard와 패키지 ID가 달라서 함께 설치해도 됩니다.

### 직접 빌드하기
JDK 17과 Android SDK(platform 34)가 필요합니다.

```sh
./gradlew assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

`adb install`이 `INSTALL_FAILED_VERIFICATION_FAILURE`로 실패하면 폰의 개발자 옵션에서 "USB를 통해 설치된 앱 확인"을 끄고 다시 시도하세요.

직접 빌드한 APK는 내 컴퓨터의 서명 키로 서명되기 때문에, Releases의 APK로 설치한 앱 위에 덮어 설치할 수 없습니다. 이럴 때는 기존 앱을 지우고 설치하세요.

## 테스트
한글 조합 로직은 기기 없이 단위 테스트로 확인할 수 있습니다.

```sh
./gradlew testDebugUnitTest
```

## 후원

이 키보드가 도움이 됐다면 [카카오페이로 커피 한 잔](https://link.kakaopay.com/__/gSMdHAw) 보내 주세요. 앱의 설정 홈 맨 아래나 앱 정보 화면의 '개발자 후원하기'에서도 같은 링크를 열 수 있어요. 후원은 선택이에요. 앱의 모든 기능은 계속 무료예요.

## 원본 프로젝트와 라이선스
- 원본: [rickybrent/minimal-symlayer-keyboard](https://github.com/rickybrent/minimal-symlayer-keyboard) ← [oin/titanpocketkeyboard](https://github.com/oin/titanpocketkeyboard)
- 한국어 입력 기능은 [meldavy](https://github.com/meldavy/minimal-symlayer-keyboard)가 원본에 추가했습니다.
- 원본 README: [README.upstream.md](README.upstream.md)
- 라이선스: 원본과 같은 [GPL-3.0](LICENSE)
