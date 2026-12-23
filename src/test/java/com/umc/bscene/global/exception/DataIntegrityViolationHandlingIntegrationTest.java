package com.umc.bscene.global.exception;

import com.umc.bscene.domain.stream.config.StreamConfig;
import com.umc.bscene.domain.stream.entity.mapper.StreamMember;
import com.umc.bscene.domain.stream.enums.StreamMemberStatus;
import com.umc.bscene.domain.stream.repository.StreamMemberRepository;
import com.umc.bscene.global.config.JpaAuditingConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * DataIntegrityViolationException 전역 처리 통합 테스트 (H2).
 * <p>
 * save 시점 위반과 커밋 시점(dirty checking flush) 위반이 모두 DataIntegrityViolationException으로
 * 컨트롤러 밖까지 전달되어, AOP 없이 @RestControllerAdvice 하나로 409 응답이 되는지 확인한다.
 * 제약은 StreamMember.path(uk_stream_member_path)를 쓴다. assignPath가 dirty checking으로만 path를 바꾸는 실제 경로다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaAuditingConfig.class)
// 커밋 시점 위반을 재현하려면 테스트가 트랜잭션으로 감싸지 않아야 한다. 데이터는 @AfterEach에서 지운다
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@DisplayName("DataIntegrityViolationException 전역 처리 (H2)")
class DataIntegrityViolationHandlingIntegrationTest {

    @Autowired
    private StreamMemberRepository streamMemberRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transactionTemplate;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        transactionTemplate = new TransactionTemplate(transactionManager);
        GlobalExceptionHandler handler = new GlobalExceptionHandler(
                List.of(new StreamConfig().streamUniqueConstraintMapping()));

        mockMvc = MockMvcBuilders.standaloneSetup(new ConstraintTestController())
                .setControllerAdvice(handler)
                .build();
    }

    @AfterEach
    void tearDown() {
        streamMemberRepository.deleteAllInBatch();
    }

    private StreamMember saveMember(String path) {
        return streamMemberRepository.save(StreamMember.builder()
                .status(StreamMemberStatus.INVITED)
                .path(path)
                .build());
    }

    // 서비스 → 컨트롤러 흐름을 흉내 내는 테스트 전용 컨트롤러
    @RestController
    class ConstraintTestController {

        // IDENTITY 전략이라 save 호출 즉시 INSERT가 나가 save 시점에 위반한다
        @PostMapping("/test/save")
        void saveDuplicatePath(@RequestParam String path) {
            saveMember(path);
        }

        // NOT NULL 컬럼(status)을 비워 저장해 unique가 아닌 제약 위반을 낸다
        @PostMapping("/test/not-null")
        void saveWithoutStatus() {
            streamMemberRepository.save(StreamMember.builder().path("live-not-null").build());
        }

        // dirty checking으로만 path를 바꾸고 flush는 커밋에 맡긴다 (@Transactional 서비스 메소드와 같은 커밋 경로)
        @PostMapping("/test/commit")
        void assignDuplicatePath(@RequestParam Long memberId, @RequestParam String path) {
            transactionTemplate.executeWithoutResult(status ->
                    streamMemberRepository.findById(memberId).orElseThrow().assignPath(path));
        }
    }

    /**
     * 위반이 이름 붙인 제약(uk_stream_member_path)에서 났고, 핸들러가 unique 위반으로 판별하는지 확인한다.
     * <p>
     * 테스트 H2는 MySQLDialect로 돌기 때문에 Hibernate가 위반 종류를 분류하지 못하고(kind = OTHER),
     * H2 메시지에서 제약 이름도 꺼내지 못한다(getConstraintName() == null → 기본 409). unique 판별은 SQLSTATE 23505로 된다.
     * 그래서 제약 이름 → 에러 코드 매핑은 UniqueConstraintResolverTest가 실제 MySQL 에러로 검증하고,
     * 여기서는 시점별로 예외가 컨트롤러 밖까지 오는지와 409 응답만 본다.
     */
    private void assertNamedUniqueViolation(Throwable thrown) {
        assertThat(thrown).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(thrown.getMessage()).containsIgnoringCase("uk_stream_member_path");
        assertThat(UniqueConstraintResolver.findUniqueViolation(thrown)).isNotNull();
    }

    @Test
    @DisplayName("save 시점 위반: DataIntegrityViolationException이 핸들러까지 와서 409로 응답한다")
    void saveTimeViolation() throws Exception {
        saveMember("live-dup-save");

        Throwable thrown = catchThrowable(() -> saveMember("live-dup-save"));
        assertNamedUniqueViolation(thrown);

        mockMvc.perform(post("/test/save").param("path", "live-dup-save"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.isSuccess").value(false))
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    @DisplayName("커밋 시점 위반: 트랜잭션 커밋 중 flush 위반도 DataIntegrityViolationException으로 바뀌어 409로 응답한다")
    void commitTimeViolation() throws Exception {
        saveMember("live-dup-commit");
        StreamMember pathless = saveMember(null);

        Throwable thrown = catchThrowable(() -> transactionTemplate.executeWithoutResult(status ->
                streamMemberRepository.findById(pathless.getId()).orElseThrow().assignPath("live-dup-commit")));
        assertNamedUniqueViolation(thrown);

        mockMvc.perform(post("/test/commit")
                        .param("memberId", String.valueOf(pathless.getId()))
                        .param("path", "live-dup-commit"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.isSuccess").value(false))
                .andExpect(jsonPath("$.status").value(409));

        // 커밋이 실패했으므로 path는 바뀌지 않았다
        assertThat(streamMemberRepository.findById(pathless.getId()).orElseThrow().getPath()).isNull();
    }

    @Test
    @DisplayName("unique가 아닌 위반(NOT NULL)은 409로 가리지 않고 500으로 응답한다")
    void nonUniqueViolationIsServerError() throws Exception {
        Throwable thrown = catchThrowable(() ->
                streamMemberRepository.save(StreamMember.builder().path("live-not-null").build()));
        assertThat(thrown).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(UniqueConstraintResolver.findUniqueViolation(thrown)).isNull();

        mockMvc.perform(post("/test/not-null"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("COMMON_500_1"));
    }
}
