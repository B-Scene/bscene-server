# #486 세션 지원 흐름 점검

점검 기준: dev `5c4221d4`, 2026-12-23. 아래 구현 완료 항목은 이 브랜치의 로컬 변경 기준이다.

## 수정 내용

- 중복 지원을 공고 + 지원서 ID가 아닌 **공고 + 사용자 ID** 기준으로 검사한다. 취소 이외 상태(PENDING, BAND_ACCEPTED, ACCEPTED, REJECTED)가 남아 있으면 다른 지원서로도 지원할 수 없다. 모든 기존 제출이 CANCELED인 경우에는 재지원할 수 있다.
- 지원 제출 시 공고 행에 PESSIMISTIC_WRITE 잠금을 먼저 획득해 같은 공고의 동시 지원 요청을 직렬화한다. 스키마 변경은 없다. 취소 이력을 유지해야 하므로 공고 + 지원서에 단순 유니크 제약을 추가하지 않았다.
- 최종 확정 시 기존 BandMember가 INVITED이면 새 비활성 프로필을 연결하고 ACCEPTED / SESSION으로 전환한다. 기존 초대 행을 재사용하여 bandId + userId 유니크 제약 충돌을 피한다.
- 기존 ACCEPTED 멤버는 역할·프로필을 유지하고 기존 프로필 ID를 반환한다. 프로필이 없으면 예외로 전체 확정을 롤백한다. 기존 역할을 정회원에서 세션으로 내리지 않는다.
- 기존 멤버 조회에는 쓰기 잠금을 사용한다. 멤버가 없는 경우의 동시 생성은 기존 bandId + userId 유니크 제약이 보호하며, 충돌한 확정 트랜잭션은 롤백된다. 초대 수락 등 다른 경로와의 동시성은 추가 통합 검증 대상이다.

## API 및 상태 흐름

| 단계 | API | 처리 위치 및 상태 | 이번 변경 |
| --- | --- | --- | --- |
| 공고 생성 | POST /sessions/recruitments | SessionRecruitmentCommandServiceImpl.createSessionRecruitment | 없음 |
| 지원 | POST /sessions/recruitments/{sessionRecruitmentId}/applications | SessionApplicationCommandServiceImpl.submitApplication, PENDING 생성 | 사용자 기준 중복 검사 및 공고 잠금 |
| 지원 취소 | DELETE /sessions/applications/submissions/{applicationSubmissionId} | cancelSubmission, 본인의 PENDING만 CANCELED로 전환 | 없음 |
| 밴드 수락/거절 | POST /users/me/{applySubmissionId}/acceptance | UserService.decideSessionApply → session.adapter.UserAdapter, PENDING → BAND_ACCEPTED 또는 REJECTED | 없음 |
| 지원자 최종 확정/거절 | POST /users/me/{applySubmissionId}/final | UserService.confirmSessionApply, BAND_ACCEPTED → ACCEPTED 또는 REJECTED | band.adapter.UserAdapter.registerSessionMember의 기존 멤버 처리 |
| 쪽지방 생성/조회 | POST /chat/rooms | ChatRoomService, RECRUITMENT 또는 SESSION_SEARCH 문맥 | 없음 |

밴드 수락과 최종 확정은 조건부 UPDATE(transitionStatus)로 중복 처리를 차단한다. 최종 확정의 상태 전환과 멤버 등록은 같은 트랜잭션이므로 멤버 등록이 실패하면 상태도 롤백된다.

지원 알림은 submitApplication의 커밋 후 밴드 멤버에게 전송한다. 밴드 결정 및 최종 결정 알림도 UserService의 커밋 후 콜백으로 전송한다. 쪽지방은 별도 API에서 생성/조회하며, 수락이나 최종 확정이 자동으로 쪽지방을 생성하는 흐름은 아니다.

모집 문맥의 쪽지 전송은 해당 공고·발신자의 최신 지원 상태가 REJECTED이면 차단한다(ChatMessageService.canSend). 지원 이력이 없거나 CANCELED인 경우에는 이 조건으로 차단하지 않는다. 메시지 알림 역시 메시지 저장 트랜잭션의 커밋 후 전송한다.

## 검색 및 이름/사진 API 확인

| 항목 | 현재 구현 |
| --- | --- |
| 세션 찾기 | GET /sessions/applications/search. 검색 조건이 없고 본인의 기본 지원서가 있으면 지역·장르 일치 개수 내림차순 → 지원서 ID 내림차순. 조건이 있거나 기본 지원서가 없으면 일반 검색 |
| 모집공고 목록 | GET /sessions/recruitments. LATEST(기본 최신순), IMMINENT(마감 임박순), 선호 우선 정렬 없음 |
| 세션 이름 수정 | PATCH /sessions/profile/name → SessionBasicProfileService.updateName |
| 세션 사진 수정 | PATCH /sessions/profile/image → SessionBasicProfileService.updateProfileImage |

## 회의에서 결정할 정책

| 항목 | 현재 상태 | 필요한 결정 |
| --- | --- | --- |
| 7일 보존 | 받은 지원 관리의 마감 공고는 마감 후 7일 미만만 조회하도록 반영 | DB 삭제 없이 조회에서 제외. 정확히 7일이 되면 제외 |
| BAND_ACCEPTED 미응답 | 다른 담당자가 구현하기로 확인 | 이번 작업 범위에서 제외 |
| 마감 이후 밴드 수락 | 기존 지원에 대해 마감 후에도 수락 허용하기로 확정. 현재 코드가 이미 허용 | 유지. 마감 후 신규 지원은 계속 차단 |
| 모집공고 선호 정렬 | 세션 찾기에만 구현 | 목록에도 필요한지 및 최신순/마감순과의 우선순위 |
| 거절 이후 재지원 | 기존 정책대로 CANCELED만 재지원 허용 | REJECTED도 재지원 허용할지 |

7일 보존은 받은 지원 관리 목록에서 마감 후 7일이 되면 제외하는 것으로 확정하여 반영했다. 나머지 정책 미확정 항목은 구현하지 않았다. 기존 중복 데이터 정리나 DB 수준 사용자별 활성 지원 유니크 제약은 포함하지 않는다. 다른 쓰기 경로를 추가하면 동일한 잠금 규칙을 따라야 한다. 실제 MySQL 동시 요청 검증이 필요하다.

## 검증

- 서비스 회귀 테스트: 다른 지원서로 같은 사용자 재지원 차단, 취소 후 재지원, 기존 마감·권한 검사.
- 밴드 어댑터 회귀 테스트: INVITED → ACCEPTED / SESSION 전환, 기존 ACCEPTED 프로필 재사용, 신규 등록.
- UserServiceSessionApplyTest: 수락·확정·알림 흐름에 대한 기존 테스트 실행 대상.
- 실행 결과: 위 3개 테스트 클래스의 중첩 테스트 포함 총 60개 성공, 실패/오류 0개. compileJava, compileTestJava 성공. git diff --check 통과.
- 환경상 기본 Gradle 캐시 쓰기 및 Mockito 동적 attach에 제약이 있어, 설치된 Gradle + 임시 사용자 홈 + 읽기 전용 의존성 캐시 + 임시 Mockito javaagent 설정으로 실행했다. 프로젝트 빌드 설정은 변경하지 않았다.
- 실제 MySQL 병렬 요청 및 외부 푸시/쪽지 E2E 검증은 수행하지 않았다.

## 2026-12-29 받은 지원 관리 7일 조회 정책 반영

- 대상 API: GET /users/me/recruitments/receives?status=CLOSE
- 조회 범위: 현재 시각 - 7일 < 공고 마감 시각 <= 현재 시각.
- 예: 12월 22일 12:00에 마감된 공고는 12월 29일 12:00부터 목록에서 제외된다.
- OPEN 목록, 공고·지원서 DB 기록 및 별도 상세 API는 이번 변경 대상이 아니다.
- 목록 쿼리 자체에서 기간을 제한하므로 페이지 크기와 커서도 표시 가능한 공고만 기준으로 동작한다.
- 추가 테스트: 동일 시각에서 7일 기준값 계산, 7일 직전·정확히 7일·7일 초과, DB 기록 유지, 커서 이동, 취소/삭제된 공고 제외 및 진행 중 공고 유지.
- 이번 추가 테스트는 미실행. 앞선 Gradle 실행이 외부 Visual Studio 텔레메트리 전송 가능성으로 자동 승인 검토에서 차단되어 우회 실행하지 않았다. git diff --check 및 호출부 대조만 수행했다.
## 추가 합의 및 앱 연동 확인

- 미응답 만료 처리는 다른 담당자가 진행한다.
- 마감 전에 접수된 지원은 마감 후에도 밴드가 수락할 수 있다. 현재 구현을 유지하고 이 동작에 대한 회귀 테스트를 추가했다(미실행).
- 앱 화면 전체 흐름은 아직 확인하지 못했다. 로컬 백엔드 8080은 응답하지만 인증이 필요하며, 테스트할 프론트 주소와 지원자/밴드 로그인 상태가 필요하다.