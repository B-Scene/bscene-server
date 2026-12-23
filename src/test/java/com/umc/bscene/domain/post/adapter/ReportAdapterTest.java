package com.umc.bscene.domain.post.adapter;

import com.umc.bscene.domain.auth.enums.onboarding.Genre;
import com.umc.bscene.domain.auth.enums.onboarding.Region;
import com.umc.bscene.domain.band.entity.Band;
import com.umc.bscene.domain.post.entity.Post;
import com.umc.bscene.domain.post.entity.PostComment;
import com.umc.bscene.domain.post.enums.PostType;
import com.umc.bscene.domain.post.port.BandPort;
import com.umc.bscene.domain.post.repository.PostCommentRepository;
import com.umc.bscene.domain.post.repository.PostRepository;
import com.umc.bscene.domain.report.dto.CommentReportTarget;
import com.umc.bscene.domain.report.dto.PostReportTarget;
import com.umc.bscene.domain.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("ReportAdapter (report 도메인 PostPort 구현)")
class ReportAdapterTest {

    private static final Long BAND_ID = 5L;
    private static final Long POST_ID = 10L;
    private static final Long OTHER_POST_ID = 11L;
    private static final Long COMMENT_ID = 100L;
    private static final Long REPORTER_ID = 1L;
    private static final Long WRITER_ID = 2L;

    @Mock private PostRepository postRepository;
    @Mock private PostCommentRepository postCommentRepository;
    @Mock private BandPort bandPort;

    private ReportAdapter adapter;

    @BeforeEach
    void setUp() {
        adapter = new ReportAdapter(postRepository, postCommentRepository, bandPort);
    }

    private Post post(Long id) {
        Band band = Band.builder().id(BAND_ID).name("밴드")
                .genres(Set.of(Genre.HARD_ROCK)).regions(Set.of(Region.SEOUL)).build();
        return Post.builder().id(id).band(band).type(PostType.TEXT).title("제목").build();
    }

    @Test
    @DisplayName("게시물이 있으면 신고자가 게시물 밴드의 승인 멤버인지 함께 돌려준다")
    void findsPostWithBandMembership() {
        when(postRepository.findById(POST_ID)).thenReturn(Optional.of(post(POST_ID)));
        when(bandPort.isAcceptedMember(BAND_ID, REPORTER_ID)).thenReturn(true);

        assertThat(adapter.findPost(POST_ID, REPORTER_ID)).contains(new PostReportTarget(POST_ID, true));
    }

    @Test
    @DisplayName("게시물이 없으면 empty이고 멤버십은 조회하지 않는다")
    void returnsEmptyWhenPostMissing() {
        when(postRepository.findById(POST_ID)).thenReturn(Optional.empty());

        assertThat(adapter.findPost(POST_ID, REPORTER_ID)).isEmpty();
        verify(bandPort, never()).isAcceptedMember(anyLong(), anyLong());
    }

    @Test
    @DisplayName("댓글 작성자와 내용을 돌려준다")
    void findsComment() {
        PostComment comment = PostComment.builder().id(COMMENT_ID).post(post(POST_ID))
                .user(User.builder().id(WRITER_ID).build()).content("문제 댓글").build();
        when(postCommentRepository.findById(COMMENT_ID)).thenReturn(Optional.of(comment));

        assertThat(adapter.findComment(POST_ID, COMMENT_ID))
                .contains(new CommentReportTarget(COMMENT_ID, WRITER_ID, "문제 댓글"));
    }

    @Test
    @DisplayName("다른 게시물의 댓글이면 empty")
    void returnsEmptyWhenCommentBelongsToOtherPost() {
        PostComment comment = PostComment.builder().id(COMMENT_ID).post(post(OTHER_POST_ID))
                .user(User.builder().id(WRITER_ID).build()).content("문제 댓글").build();
        when(postCommentRepository.findById(COMMENT_ID)).thenReturn(Optional.of(comment));

        assertThat(adapter.findComment(POST_ID, COMMENT_ID)).isEmpty();
    }
}
