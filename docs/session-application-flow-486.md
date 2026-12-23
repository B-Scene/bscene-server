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
| 7일 보존 | 이번 점검 범위에서 해당 자동 만료·삭제 처리 없음 | 기준 시각(공고 마감/결정/확정), 대상 데이터, 조회 제외인지 실제 삭제인지, 쪽지·알림 포함 여부 |
| BAND_ACCEPTED 미응답 | 자동 만료 처리 없음 | 응답 기한, 만료 상태, 알림 여부 |
| 마감 이후 밴드 수락 | 제출 때 마감 검증 있음. 밴드 결정에는 마감 검증 없음 | 마감 후 심사를 허용하는지, 수락·거절에 각각 적용할지 |
| 모집공고 선호 정렬 | 세션 찾기에만 구현 | 목록에도 필요한지 및 최신순/마감순과의 우선순위 |
| 거절 이후 재지원 | 기존 정책대로 CANCELED만 재지원 허용 | REJECTED도 재지원 허용할지 |

정책 미확정 항목은 이번 수정에서 구현하지 않았다. 기존 중복 데이터 정리나 DB 수준 사용자별 활성 지원 유니크 제약은 포함하지 않는다. 다른 쓰기 경로를 추가하면 동일한 잠금 규칙을 따라야 한다. 실제 MySQL 동시 요청 검증이 필요하다.

## 검증

- 서비스 회귀 테스트: 다른 지원서로 같은 사용자 재지원 차단, 취소 후 재지원, 기존 마감·권한 검사.
- 밴드 어댑터 회귀 테스트: INVITED → ACCEPTED / SESSION 전환, 기존 ACCEPTED 프로필 재사용, 신규 등록.
- UserServiceSessionApplyTest: 수락·확정·알림 흐름에 대한 기존 테스트 실행 대상.
- 실행 결과: 위 3개 테스트 클래스의 중첩 테스트 포함 총 60개 성공, 실패/오류 0개. compileJava, compileTestJava 성공. git diff --check 통과.
- 환경상 기본 Gradle 캐시 쓰기 및 Mockito 동적 attach에 제약이 있어, 설치된 Gradle + 임시 사용자 홈 + 읽기 전용 의존성 캐시 + 임시 Mockito javaagent 설정으로 실행했다. 프로젝트 빌드 설정은 변경하지 않았다.
- 실제 MySQL 병렬 요청 및 외부 푸시/쪽지 E2E 검증은 수행하지 않았다.
