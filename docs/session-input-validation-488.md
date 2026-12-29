# #488 세션 입력 검증 점검

기준: dev `5c4221d4`, 2026-12-23. 코드와 API 계약을 대조한 결과이며, 최종 디자인과의 대조는 미완료다.

## 이번 변경

| 항목 | 기존 | 변경 |
| --- | --- | --- |
| 공고 수정 practiceSchedule | NotNull, 최대 50자 | 생성과 동일하게 NotBlank, 최대 50자 |
| 공고 수정 practicePlace | NotNull, 최대 50자 | 생성과 동일하게 NotBlank, 최대 50자 |
| 공고 수정 qualification | NotNull, 최대 500자 | 생성과 동일하게 NotBlank, 최대 500자 |
| GET /sessions/recruitments의 size | 기본 10, 범위 제한 없음 | 기본 10, 최소 1·최대 50으로 보정 |

NotBlank는 null·빈 문자열·공백만 있는 입력을 모두 거부한다. 기존 최대 길이는 유지한다.
size는 세션 찾기의 기존 처리와 같이 0·음수이면 1, 50 초과이면 50으로 보정한다. 입력 오류로 거부하는 방식은 아니다. 보정 후 다음 페이지 확인용 1개를 더 조회하므로 최대 DB 조회 수는 51개다. 응답 size와 커서는 보정된 크기를 기준으로 계산한다. Swagger 파라미터 설명에도 이 동작을 명시했다.

## 선택지와 API 형태

| 필드 | 현재 선택지(enum 식별자) | 형태 |
| --- | --- | --- |
| part | VOCAL, GUITAR, BASS, KEYBOARD, DRUM, ETC | 단일 값 |
| skillLevel | BEGINNER, INTERMEDIATE, ADVANCED | 단일 값 |
| genre | METAL, BLUES, PSYCHEDELIC_ROCK, ALTERNATIVE_ROCK, INDIE, ELECTRONIC_ROCK, JAZZ, POP, POP_ROCK, PUNK_ROCK, FOLK_ROCK, HARD_ROCK, ETC | 단일 값 |
| region | SEOUL, GYEONGGI, INCHEON, BUSAN, DAEGU, GWANGJU, DAEJEON, ULSAN, SEJONG, CHUNGBUK, CHUNGNAM, JEONBUK, JEONNAM, GYEONGBUK, GYEONGNAM, GANGWON, JEJU | 단일 값 |
| availableActivities | REGULAR_REHEARSAL, LIVE_PERFORMANCE, RECORDING, COMPETITION, MEMBER_TRANSITION | 지원서에서 1개 이상 선택하는 리스트 |

- 지원서와 공고 생성·수정은 part·skillLevel·genre·region이 필수이며, 이 필드들을 배열로 받는 계약은 없다.
- 지원서의 availableActivities는 NotEmpty이며 요소에는 NotNull이 적용된다. 개수 상한·중복 선택 제한은 없다.
- 세션 찾기와 모집공고 목록의 검색 필터는 선택 항목이다. 미지정은 해당 조건을 적용하지 않는 의미다. genre·region 파서는 빈 문자열/공백을 null로 정규화한다.
- JSON genre·region은 전용 변환기로 enum 식별자 또는 표시 이름을 받으며 앞뒤 공백을 제거한다. 정의되지 않은 값은 거부한다. 세션 API는 UNKNOWN 및 해당 표시 이름을 입력받지 않는다. 공용 Region.UNKNOWN은 다른 도메인의 호환성을 위해 유지한다.
- JSON part·skillLevel·availableActivities는 enum 식별자 또는 표시 이름을 받는다. 쿼리 파라미터의 허용 형식과 JSON 본문의 허용 형식은 별도 계약이므로 혼동하지 않는다.

## 입력 제한

| 대상 | 필드 | 필수/길이 |
| --- | --- | --- |
| 공고 생성·수정 | recruitmentTitle, summary | 공백 불가, 최대 50자 |
| 공고 생성·수정 | content | 공백 불가, 최대 500자 |
| 공고 생성·수정 | practiceSchedule, practicePlace | 공백 불가, 최대 50자 |
| 공고 생성·수정 | qualification | 공백 불가, 최대 500자 |
| 공고 생성·수정 | deadlineAt | null 불가, 서비스에서 현재보다 미래인지 검증 |
| 공고 생성 | bandMemberId | null 불가 |
| 지원서 생성·수정 | title, purpose, oneLineIntro | 공백 불가, 최대 50자 |
| 지원서 생성·수정 | intro | 공백 불가, 최대 500자 |
| 지원서 경력 | name, period | 각 요소에서 공백 불가, 최대 50자 |
| 지원서 경력 | description | 선택 입력, 최대 50자 |
| 지원서 포트폴리오 | url | 각 요소에서 공백 불가, URL 형식 검증. DTO 길이 제한 없음 |
| 지원서 경력·포트폴리오 | careers, portfolioLinks | 선택 리스트, 요소 내부 Valid 검증, 경력·링크 각각 최대 3개 |
| 공고 지원 제출 | sessionApplicationId | null 불가, 서비스에서 본인 소유 지원서인지 검증 |

지원서 리스트 careers·portfolioLinks는 요소 자체에 NotNull이 없으므로 null 요소 차단이 DTO에 선언되어 있지 않다. 이번 변경은 이슈에 명시된 두 수정 범위로 제한했으며, 이 추가 검증 차이는 별도 확인 대상이다.

## 기본값과 생성 규칙

- 모집공고 목록: size=10, sort=LATEST. 정렬 선택지는 LATEST·IMMINENT다.
- 세션 찾기: size=10, 1~50 보정. 검색 조건이 없고 본인 기본 지원서가 있으면 지역·장르 일치 우선 정렬을 사용한다.
- 지원서: 최초 지원서는 purpose가 '기본'이어야 하며, 삭제되지 않은 기본 지원서는 사용자당 1개만 허용한다. 이는 전체 지원서 개수 상한과 다른 규칙이다.
- 생성 시 기본 지원서는 공개, 그 외 지원서는 비공개로 설정한다. 공개 여부 변경은 기본 지원서만 가능하다.
- enum 필수 필드에는 서버 자동 기본 선택값이 없다. 생성·수정 요청이 값을 전달해야 한다.

## 정책 확인 후 진행할 항목

| 항목 | 현재 구현 | 필요한 결정 |
| --- | --- | --- |
| 공고당 다중 파트 | 단일 Part 필드 | 파트는 하나만 선택하기로 확정, 유지 |
| 모집 인원 | 생성·수정 DTO에 인원 필드 없음 | 전체 인원인지 파트별 인원인지, 최소/최대값 |
| 리스트 최대 개수 | 경력·포트폴리오 링크 각각 최대 3개 | 생성·수정 DTO에 Size(max=3) 반영. 활동 리스트는 기존 정책 유지 |
| 사용자당 지원서 개수 | 기본 지원서 포함 최대 5개, 삭제된 지원서 제외 | 생성 시 사용자 행 잠금 후 개수 확인. 6번째 생성은 SESSION409_7 |
| Region.UNKNOWN | 세션 입력·검색에서 선택 불가 | 세션 전용 파서에서 거부. 공용 enum과 기존 데이터는 유지 |

경력·영상 링크 각 3개, 기본 지원서 포함 5개, 지역 미상 선택 제거는 확정된 정책으로 반영했다. 모집 인원 등 별도 미확정 항목은 추가하지 않았다. 공고 목록의 페이지당 최대 50개와 입력 리스트의 최대 개수는 서로 다른 제한이다.

## 검증 및 제출 상태

- 생성·수정의 세 필드에 null·빈 문자열·공백·최대 길이·최대 길이 초과를 검증하는 테스트 추가.
- 목록 size의 정수 최솟값·음수·0·1·50·51·정수 최댓값을 최신순과 마감순에서 검증. 조회 크기, 응답 개수, hasNext 및 커서 검증 포함.
- 기존 기본값·입력 길이·enum 변환·공고 서비스 테스트도 실행 대상에 포함.
- 위 회귀 테스트 총 58개 통과, 실패 0개. Java 및 테스트 컴파일 성공, git diff --check 통과. 환경 제약 때문에 설치된 Gradle·임시 사용자 홈·읽기 전용 의존성 캐시와 임시 Mockito javaagent 설정을 사용했으며 프로젝트 빌드 설정은 변경하지 않았다.
- 최종 디자인 대조, HTTP/DB 전체 연동 검증, 개발 현황 DB 제출은 미수행. 저장소 문서를 옮기거나 연결해 제출해야 한다.

## 2026-12-29 확정 정책 추가 반영

- 경력(careers)·포트폴리오 링크(portfolioLinks)는 각각 최대 3개. 생성과 수정에 모두 적용한다.
- 기본 지원서 포함 사용자당 저장 가능한 지원서는 최대 5개. 삭제된 지원서는 세지 않으며, 기본 지원서 1개 규칙은 유지한다. 기존에 5개를 초과한 데이터는 자동 삭제하지 않으며, 수정은 허용하되 새 생성은 차단한다.
- 동시 생성이 한도를 초과하지 않도록 UserRepository.findByIdForUpdate로 사용자 행을 잠근 뒤 개수를 검사한다.
- 6번째 지원서 생성은 HTTP 409 / SESSION409_7로 거부한다.
- 세션 API는 지역 미상(UNKNOWN)을 신규 생성·수정·검색 입력에서 거부한다. 공용 enum은 삭제하지 않는다. 기존 UNKNOWN 데이터는 자동 변경하지 않아 응답에 남을 수 있으며, 수정 시 유효한 지역을 선택해야 한다.
- 프론트: 경력·영상 링크 추가 버튼을 각 3개까지, 지원서 생성을 기본 포함 5개까지 제한하고 세션 지역 선택지에서 UNKNOWN을 제거해야 한다.
- 추가 테스트: 3개/4개 리스트 경계, 5번째 허용·6번째 차단 및 사용자 잠금 순서, 세션 DTO·검색 파서의 UNKNOWN 거부와 공용 enum 유지.
- 이번 추가 테스트는 미실행이다. 앞선 실행이 외부 Visual Studio 텔레메트리 전송 가능성으로 자동 승인 검토에서 차단되어 우회 실행하지 않았다. 기존 58개 통과 기록은 최초 수정 시점 기준이며 이번 정책 변경의 통과 결과가 아니다.