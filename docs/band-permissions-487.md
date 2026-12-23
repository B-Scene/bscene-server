# #487 밴드 권한 점검

기준: dev `5c4221d4`, 2026-12-23. 변경 내역은 현재 작업 브랜치 기준이다.
이번 점검은 코드·Swagger 대조이며, 최종 Figma와의 일치 여부는 미확인이다.

## 수정

- `getMembers`: 기존 공개 여부 검증에 밴드 관리 권한 검사를 추가했다. 승인된 밴드에서도 비소속자가 초대 대기자를 포함한 내부 멤버 목록을 볼 수 없다.
- `searchInviteTargets`: 인증된 요청자 ID를 컨트롤러에서 서비스로 전달하고 검색 전에 밴드 관리 권한을 검사한다. 기존 검색어 유효성 검사는 유지한다.
- 두 API는 기존 `BandPermissionPolicy.canManage`를 사용한다. 오너 또는 해당 밴드의 ACCEPTED MEMBER만 허용하고 SESSION·INVITED·비소속자는 거부한다. 프로필 활성화 조건은 추가하지 않았다. 이는 기존 초대 관리 권한과 맞춘 구현이며 최종 Figma 대조는 별도다.
- 초대 권한 오류는 `MEMBER403_2`를 유지하고, 타인 프로필 활성화 오류를 `PROFILE403_1`로 분리했다. 기존 Swagger의 이름 기반 예제 참조는 유지한다. 클라이언트에서 프로필 오류 코드를 비교한다면 새 코드 반영이 필요하다.
- Swagger 전역 권한 표, 멤버 목록·초대 대상 검색의 403 응답, 지원 수락·거절 설명, 제출된 지원서 상세 설명을 갱신했다.

## API 권한 표

| 작업 | API | 조건 |
| --- | --- | --- |
| 내부 멤버 목록 | GET /bands/{bandId}/members | 오너 또는 ACCEPTED MEMBER. 활성 프로필 불필요. SESSION·INVITED·다른 밴드 사용자 차단 |
| 초대 대상 검색 | GET /bands/{bandId}/members/search | 오너 또는 ACCEPTED MEMBER. 활성 프로필 불필요. SESSION·INVITED·다른 밴드 사용자 차단 |
| 공개 멤버 프로필 | GET /bands/{bandId}/members/profiles | 기존 공개 조회 정책 유지. 내부 멤버 목록과 별개 |
| 지원 수락·거절 | POST /users/me/{applySubmissionId}/acceptance | 해당 공고 밴드의 ACCEPTED MEMBER + 해당 프로필 active=true. 오너도 활성 프로필 조건 필요 |
| 제출된 지원서 상세 | GET /sessions/recruitments/submissions/{applicationSubmissionId} | 오너 또는 공고 밴드의 ACCEPTED 멤버(SESSION 포함). 활성 프로필 불필요. 비소속자 접근은 404 |
| 지원서 확인 표시 | 위 상세 조회의 checkedAt 기록 | 최신 코드에서는 이미 오너 열람 때만 기록. 일반 MEMBER·SESSION 열람으로는 기록하지 않음 |
| 공고 관리 목록 | GET /sessions/recruitments/manage | 기존 정회원 관리 권한 유지. 상세 열람 권한과 다름 |
| 타인 프로필 활성화 | 기존 프로필 전환 API | 소유자만 가능. 실패 코드 PROFILE403_1 |

관리 목록과 지원서 상세의 열람 범위는 기존 정책을 유지했다. 지원서 상세 권한을 MEMBER만으로 제한하지 않았다.

## 테스트 현황

- BandServiceTest: 다른 밴드 사용자/비소속자 및 SESSION의 목록·검색 거부, 거부 시 실제 목록·사용자 검색 미실행, MEMBER의 비활성 프로필 상태에서도 접근 허용, 기존 오너 성공 경로.
- BandMemberControllerTest: 두 API가 인증된 요청자 ID를 서비스에 전달하는지 확인.
- BandPermissionsDocumentationTest: 밴드 에러 코드 중복 방지, Swagger 예제 코드 분리, 활성 MEMBER 및 오너 확인 표시 문서 확인.
- 기존 band.adapter.UserAdapterTest 및 BandMemberProfileServiceTest: 타인 프로필 접근 차단 및 프로필 권한 회귀 검사.
- 기존 SessionApplicationQueryServiceImplTest: 지원서 열람·타인 접근 거부 및 오너만 확인 표시하는 흐름 회귀 검사.
- 기존 UserServiceSessionApplyTest: 지원 수락·확정·알림 흐름 회귀 검사.
- 위 7개 테스트 클래스의 중첩·매개변수 테스트 포함 총 138개 통과(실패·오류 0). 컴파일 및 git diff --check 통과.
- 환경 제약을 피하기 위해 설치된 Gradle, 임시 사용자 홈, 읽기 전용 의존성 캐시, Mockito javaagent를 사용했다. 프로젝트 빌드 설정은 변경하지 않았다.
- DB 기반 권한 쿼리 통합 검증 및 HTTP 인증 전체 흐름 E2E 검증은 별도 수행 대상이다.

## 협의 및 남은 확인

- 예약 라이브 편집·취소: `StreamServiceImpl.validateReservationEditable`은 팬 모드 차단 후 같은 밴드의 활성 정회원인지 검사한다. 송출자 본인 여부는 검사하지 않는다. 준석 담당자와 송출자 전용 여부를 확정하기 전에는 변경하지 않는다.
- 최종 Figma의 SESSION·MEMBER별 화면 접근 범위와 위 표가 일치하는지 확인해야 한다.
- 개발 현황 DB에는 이 문서를 옮기거나 연결해야 한다. 외부 DB 제출은 수행하지 않았다.
