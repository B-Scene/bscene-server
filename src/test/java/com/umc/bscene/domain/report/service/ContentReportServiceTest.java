package com.umc.bscene.domain.report.service;

import com.umc.bscene.domain.report.dto.CommentReportTarget;
import com.umc.bscene.domain.report.dto.PostReportTarget;
import com.umc.bscene.domain.report.dto.request.CommentReportRequest;
import com.umc.bscene.domain.report.dto.request.PostReportRequest;
import com.umc.bscene.domain.report.dto.response.ContentReportResponse;
import com.umc.bscene.domain.report.entity.ContentReport;
import com.umc.bscene.domain.report.enums.ReportTargetType;
import com.umc.bscene.domain.report.exception.ReportException;
import com.umc.bscene.domain.report.port.PostPort;
import com.umc.bscene.domain.report.repository.ContentReportRepository;
import com.umc.bscene.domain.report.response.code.ReportErrorCode;
import com.umc.bscene.domain.stream.enums.ReportType;
import com.umc.bscene.support.TxSyncSupport;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("ContentReportService")
class ContentReportServiceTest {

    private static final Long REPORTER_ID = 1L;
    private static final Long WRITER_ID = 2L;
    private static final Long POST_ID = 10L;
    private static final Long COMMENT_ID = 100L;
    private static final Long SAVED_ID = 900L;

    @Mock private ContentReportRepository contentReportRepository;
    @Mock private PostPort postPort;
    @Mock private ContentReportDiscordSender contentReportDiscordSender;

    @InjectMocks private ContentReportService contentReportService;

    @BeforeEach
    void setUp() {
        TxSyncSupport.begin();
    }

    @AfterEach
    void tearDown() {
        TxSyncSupport.end();
    }

    private static void assertReportError(ThrowingCallable callable, ReportErrorCode expected) {
        assertThatThrownBy(callable)
                .isInstanceOf(ReportException.class)
                .extracting(thrown -> ((ReportException) thrown).getBaseResponseCode())
                .isEqualTo(expected);
    }

    // save가 받은 엔티티에 id만 붙여 돌려준다 (IDENTITY 저장 흉내)
    private void stubSaveWithId() {
        when(contentReportRepository.save(any(ContentReport.class))).thenAnswer(invocation -> {
            ContentReport report = invocation.getArgument(0);
            ContentReport saved = ContentReport.builder()
                    .targetType(report.getTargetType())
                    .targetId(report.getTargetId())
                    .reporterId(report.getReporterId())
                    .commentWriterId(report.getCommentWriterId())
                    .commentContent(report.getCommentContent())
                    .reportType(report.getReportType())
                    .detail(report.getDetail())
                    .build();
            ReflectionTestUtils.setField(saved, "id", SAVED_ID);
            return saved;
        });
    }

    @Nested
    @DisplayName("reportPost - 게시물 신고")
    class ReportPost {

        private final PostReportRequest request = new PostReportRequest(ReportType.COPYRIGHT, "무단 업로드");

        @Test
        @DisplayName("게시물이 없으면 POST_NOT_FOUND")
        void throwsWhenPostMissing() {
            when(postPort.findPost(POST_ID, REPORTER_ID)).thenReturn(Optional.empty());

            assertReportError(() -> contentReportService.reportPost(REPORTER_ID, POST_ID, request),
                    ReportErrorCode.POST_NOT_FOUND);

            verifyNoInteractions(contentReportRepository);
        }

        @Test
        @DisplayName("게시물 밴드의 멤버가 신고하면 SELF_POST_REPORT_NOT_ALLOWED")
        void throwsWhenReporterIsBandMember() {
            when(postPort.findPost(POST_ID, REPORTER_ID)).thenReturn(Optional.of(new PostReportTarget(POST_ID, true)));

            assertReportError(() -> contentReportService.reportPost(REPORTER_ID, POST_ID, request),
                    ReportErrorCode.SELF_POST_REPORT_NOT_ALLOWED);

            verifyNoInteractions(contentReportRepository);
        }

        @Test
        @DisplayName("이미 신고한 게시물이면 POST_ALREADY_REPORTED")
        void throwsWhenAlreadyReported() {
            when(postPort.findPost(POST_ID, REPORTER_ID)).thenReturn(Optional.of(new PostReportTarget(POST_ID, false)));
            when(contentReportRepository.existsByReporterIdAndTargetTypeAndTargetId(
                    REPORTER_ID, ReportTargetType.POST, POST_ID)).thenReturn(true);

            assertReportError(() -> contentReportService.reportPost(REPORTER_ID, POST_ID, request),
                    ReportErrorCode.POST_ALREADY_REPORTED);

            verify(contentReportRepository, never()).save(any());
        }

        @Test
        @DisplayName("동시 요청으로 unique 제약에 걸리면 POST_ALREADY_REPORTED로 바꾸고 알림을 걸지 않는다")
        void convertsUniqueViolationToConflict() {
            when(postPort.findPost(POST_ID, REPORTER_ID)).thenReturn(Optional.of(new PostReportTarget(POST_ID, false)));
            when(contentReportRepository.save(any(ContentReport.class)))
                    .thenThrow(new DataIntegrityViolationException("uk_content_report_reporter_target"));

            assertReportError(() -> contentReportService.reportPost(REPORTER_ID, POST_ID, request),
                    ReportErrorCode.POST_ALREADY_REPORTED);

            assertThat(TxSyncSupport.registeredCount()).isZero();
        }

        @Test
        @DisplayName("신고를 저장하고, 디스코드 알림은 커밋 이후에만 저장된 id로 발송한다")
        void savesReportAndNotifiesAfterCommit() {
            when(postPort.findPost(POST_ID, REPORTER_ID)).thenReturn(Optional.of(new PostReportTarget(POST_ID, false)));
            stubSaveWithId();

            ContentReportResponse response = contentReportService.reportPost(REPORTER_ID, POST_ID, request);

            ArgumentCaptor<ContentReport> captor = ArgumentCaptor.forClass(ContentReport.class);
            verify(contentReportRepository).save(captor.capture());
            ContentReport report = captor.getValue();
            assertThat(report.getTargetType()).isEqualTo(ReportTargetType.POST);
            assertThat(report.getTargetId()).isEqualTo(POST_ID);
            assertThat(report.getReporterId()).isEqualTo(REPORTER_ID);
            assertThat(report.getReportType()).isEqualTo(ReportType.COPYRIGHT);
            assertThat(report.getDetail()).isEqualTo("무단 업로드");
            assertThat(report.getCommentWriterId()).isNull();
            assertThat(report.getCommentContent()).isNull();
            assertThat(report.getDiscordNotifiedAt()).isNull();
            assertThat(response).isEqualTo(new ContentReportResponse(ReportTargetType.POST, POST_ID));

            assertThat(TxSyncSupport.registeredCount()).isEqualTo(1);
            verify(contentReportDiscordSender, never()).sendReportNotificationAsync(anyLong());

            TxSyncSupport.triggerAfterCommit();

            verify(contentReportDiscordSender).sendReportNotificationAsync(SAVED_ID);
        }
    }

    @Nested
    @DisplayName("reportComment - 댓글 신고")
    class ReportComment {

        private final CommentReportRequest request = new CommentReportRequest(ReportType.PRIVACY);

        @Test
        @DisplayName("댓글이 없거나 다른 게시물의 댓글이면 COMMENT_NOT_FOUND")
        void throwsWhenCommentMissing() {
            when(postPort.findComment(POST_ID, COMMENT_ID)).thenReturn(Optional.empty());

            assertReportError(() -> contentReportService.reportComment(REPORTER_ID, POST_ID, COMMENT_ID, request),
                    ReportErrorCode.COMMENT_NOT_FOUND);

            verifyNoInteractions(contentReportRepository);
        }

        @Test
        @DisplayName("본인 댓글을 신고하면 SELF_COMMENT_REPORT_NOT_ALLOWED")
        void throwsWhenSelfComment() {
            when(postPort.findComment(POST_ID, COMMENT_ID))
                    .thenReturn(Optional.of(new CommentReportTarget(COMMENT_ID, REPORTER_ID, "내 댓글")));

            assertReportError(() -> contentReportService.reportComment(REPORTER_ID, POST_ID, COMMENT_ID, request),
                    ReportErrorCode.SELF_COMMENT_REPORT_NOT_ALLOWED);

            verifyNoInteractions(contentReportRepository);
        }

        @Test
        @DisplayName("이미 신고한 댓글이면 COMMENT_ALREADY_REPORTED")
        void throwsWhenAlreadyReported() {
            when(postPort.findComment(POST_ID, COMMENT_ID))
                    .thenReturn(Optional.of(new CommentReportTarget(COMMENT_ID, WRITER_ID, "문제 댓글")));
            when(contentReportRepository.existsByReporterIdAndTargetTypeAndTargetId(
                    REPORTER_ID, ReportTargetType.COMMENT, COMMENT_ID)).thenReturn(true);

            assertReportError(() -> contentReportService.reportComment(REPORTER_ID, POST_ID, COMMENT_ID, request),
                    ReportErrorCode.COMMENT_ALREADY_REPORTED);

            verify(contentReportRepository, never()).save(any());
        }

        @Test
        @DisplayName("동시 요청으로 unique 제약에 걸리면 COMMENT_ALREADY_REPORTED")
        void convertsUniqueViolationToConflict() {
            when(postPort.findComment(POST_ID, COMMENT_ID))
                    .thenReturn(Optional.of(new CommentReportTarget(COMMENT_ID, WRITER_ID, "문제 댓글")));
            when(contentReportRepository.save(any(ContentReport.class)))
                    .thenThrow(new DataIntegrityViolationException("uk_content_report_reporter_target"));

            assertReportError(() -> contentReportService.reportComment(REPORTER_ID, POST_ID, COMMENT_ID, request),
                    ReportErrorCode.COMMENT_ALREADY_REPORTED);
        }

        @Test
        @DisplayName("댓글 작성자와 내용을 스냅샷으로 저장하고 커밋 후 알림을 발송한다")
        void savesSnapshotAndNotifiesAfterCommit() {
            when(postPort.findComment(POST_ID, COMMENT_ID))
                    .thenReturn(Optional.of(new CommentReportTarget(COMMENT_ID, WRITER_ID, "문제 댓글")));
            stubSaveWithId();

            ContentReportResponse response = contentReportService.reportComment(REPORTER_ID, POST_ID, COMMENT_ID, request);

            ArgumentCaptor<ContentReport> captor = ArgumentCaptor.forClass(ContentReport.class);
            verify(contentReportRepository).save(captor.capture());
            ContentReport report = captor.getValue();
            assertThat(report.getTargetType()).isEqualTo(ReportTargetType.COMMENT);
            assertThat(report.getTargetId()).isEqualTo(COMMENT_ID);
            assertThat(report.getReporterId()).isEqualTo(REPORTER_ID);
            assertThat(report.getCommentWriterId()).isEqualTo(WRITER_ID);
            assertThat(report.getCommentContent()).isEqualTo("문제 댓글");
            assertThat(report.getReportType()).isEqualTo(ReportType.PRIVACY);
            assertThat(report.getDetail()).isNull();
            assertThat(response).isEqualTo(new ContentReportResponse(ReportTargetType.COMMENT, COMMENT_ID));

            TxSyncSupport.triggerAfterCommit();

            verify(contentReportDiscordSender).sendReportNotificationAsync(SAVED_ID);
        }
    }
}
