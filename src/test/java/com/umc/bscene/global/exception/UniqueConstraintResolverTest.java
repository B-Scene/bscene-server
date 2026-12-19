package com.umc.bscene.global.exception;

import com.umc.bscene.domain.stream.enums.code.error.StreamErrorCode;
import com.umc.bscene.global.response.code.GeneralErrorCode;
import org.hibernate.JDBCException;
import org.hibernate.dialect.MySQLDialect;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.jpa.vendor.HibernateJpaDialect;

import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * unique 위반 판별·제약 이름 정규화·매핑 단위 테스트.
 * H2는 위반 메시지 형식이 MySQL과 달라, 운영(MySQL) 형식은 실제 MySQL 에러 코드·메시지를
 * Hibernate MySQLDialect의 예외 변환기에 넣어 만든 예외 체인으로 검증한다.
 */
@DisplayName("UniqueConstraintResolver")
class UniqueConstraintResolverTest {

    private static final UniqueConstraintMapping STREAM_MAPPING = () -> Map.of(
            "uk_audio_stream_path", StreamErrorCode.DB_CONSTRAINTS_FAILED,
            "uk_stream_member_user_stream", StreamErrorCode.CO_HOST_CONFLICT
    );

    /**
     * MySQL 에러 → Hibernate MySQLDialect 예외 변환(위반 종류·제약 이름 추출) → Spring 예외 변환까지,
     * 운영에서 리포지토리·JpaTransactionManager가 만드는 것과 같은 예외 체인을 만든다.
     */
    private static DataIntegrityViolationException mysqlViolation(int errorCode, String message) {
        SQLException sqlException = new SQLIntegrityConstraintViolationException(message, "23000", errorCode);
        JDBCException hibernateException = new MySQLDialect()
                .buildSQLExceptionConversionDelegate()
                .convert(sqlException, "could not execute statement", "insert into audio_stream ...");
        assertThat(hibernateException).isInstanceOf(ConstraintViolationException.class);

        DataAccessException translated = new HibernateJpaDialect().translateExceptionIfPossible(hibernateException);
        assertThat(translated).isInstanceOf(DataIntegrityViolationException.class);
        return (DataIntegrityViolationException) translated;
    }

    private static DataIntegrityViolationException mysqlDuplicateEntry(String keyInMessage) {
        return mysqlViolation(1062, "Duplicate entry 'live-abc' for key '" + keyInMessage + "'");
    }

    @Nested
    @DisplayName("normalize")
    class Normalize {

        @ParameterizedTest
        @CsvSource({
                "uk_audio_stream_path, uk_audio_stream_path",
                "audio_stream.uk_audio_stream_path, uk_audio_stream_path",
                "bscene.audio_stream.uk_audio_stream_path, uk_audio_stream_path",
                "UK_AUDIO_STREAM_PATH, uk_audio_stream_path",
                "'  audio_stream.uk_audio_stream_path  ', uk_audio_stream_path"
        })
        @DisplayName("테이블 접두사(table.)를 떼고 소문자로 맞춘다")
        void stripsTablePrefixAndLowercases(String raw, String expected) {
            assertThat(UniqueConstraintResolver.normalize(raw)).isEqualTo(expected);
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "audio_stream."})
        @DisplayName("이름이 비어 있으면 null")
        void returnsNullForBlank(String raw) {
            assertThat(UniqueConstraintResolver.normalize(raw)).isNull();
        }
    }

    @Nested
    @DisplayName("findUniqueViolation")
    class FindUniqueViolation {

        @Test
        @DisplayName("MySQL 1062는 unique 위반이고, 'table.uk_name' 이름도 정규화하면 제약 이름이 나온다")
        void findsMySqlDuplicateEntry() {
            ConstraintViolationException violation = UniqueConstraintResolver.findUniqueViolation(
                    mysqlDuplicateEntry("audio_stream.uk_audio_stream_path"));

            assertThat(violation).isNotNull();
            assertThat(UniqueConstraintResolver.normalize(violation.getConstraintName()))
                    .isEqualTo("uk_audio_stream_path");
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
                "1452 | Cannot add or update a child row: a foreign key constraint fails (`bscene`.`live_alarm`, CONSTRAINT `FKabc` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`))",
                "1451 | Cannot delete or update a parent row: a foreign key constraint fails (`bscene`.`live_alarm`, CONSTRAINT `FKabc` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`))",
                "1048 | Column 'path' cannot be null",
                "1364 | Field 'path' doesn't have a default value",
                "3819 | Check constraint 'ck_status' is violated."
        })
        @DisplayName("MySQL FK·NOT NULL·CHECK 위반은 unique 위반이 아니다")
        void ignoresNonUniqueMySqlViolations(int errorCode, String message) {
            assertThat(UniqueConstraintResolver.findUniqueViolation(mysqlViolation(errorCode, message))).isNull();
        }

        @Test
        @DisplayName("방언이 종류를 분류하지 못해도(OTHER) SQLSTATE 23505면 unique 위반이다 (테스트 H2)")
        void findsStandardUniqueSqlState() {
            ConstraintViolationException h2Style = new ConstraintViolationException(
                    "could not execute statement",
                    new SQLIntegrityConstraintViolationException("Unique index or primary key violation", "23505", 23505),
                    "sql");

            assertThat(UniqueConstraintResolver.findUniqueViolation(
                    new DataIntegrityViolationException("h2", h2Style)))
                    .isSameAs(h2Style);
        }

        @Test
        @DisplayName("Hibernate 예외가 여러 겹 안쪽에 있어도 찾는다")
        void findsNestedHibernateException() {
            ConstraintViolationException hibernateException = new ConstraintViolationException(
                    "could not execute statement", new SQLIntegrityConstraintViolationException(), "sql",
                    ConstraintViolationException.ConstraintKind.UNIQUE, "uk_stream_member_path");
            RuntimeException wrapped = new RuntimeException(new IllegalStateException(hibernateException));

            assertThat(UniqueConstraintResolver.findUniqueViolation(
                    new DataIntegrityViolationException("wrapped", wrapped)))
                    .isSameAs(hibernateException);
        }

        @Test
        @DisplayName("원인 체인에 Hibernate 제약 예외가 없으면(길이 초과 등) null")
        void returnsNullWithoutHibernateException() {
            assertThat(UniqueConstraintResolver.findUniqueViolation(
                    new DataIntegrityViolationException("Data too long for column 'title'")))
                    .isNull();
        }
    }

    @Nested
    @DisplayName("resolve")
    class Resolve {

        private final UniqueConstraintResolver resolver = new UniqueConstraintResolver(List.of(STREAM_MAPPING));

        private String constraintNameOf(DataIntegrityViolationException exception) {
            return UniqueConstraintResolver.findUniqueViolation(exception).getConstraintName();
        }

        @Test
        @DisplayName("매핑된 제약 이름은 도메인 에러 코드로 바뀐다 (MySQL 메시지 기준)")
        void resolvesMappedConstraint() {
            assertThat(resolver.resolve(constraintNameOf(
                    mysqlDuplicateEntry("audio_stream.uk_audio_stream_path"))))
                    .isEqualTo(StreamErrorCode.DB_CONSTRAINTS_FAILED);
            assertThat(resolver.resolve(constraintNameOf(
                    mysqlDuplicateEntry("stream_member.uk_stream_member_user_stream"))))
                    .isEqualTo(StreamErrorCode.CO_HOST_CONFLICT);
        }

        @Test
        @DisplayName("매핑에 없는 제약 이름(Hibernate 자동 이름 등)은 409 COMMON_409_1")
        void fallsBackToConflictForUnknownConstraint() {
            assertThat(resolver.resolve(constraintNameOf(mysqlDuplicateEntry("audio_stream.UK8x2kq0f1n3l"))))
                    .isEqualTo(GeneralErrorCode.CONFLICT_ERROR);
        }

        @Test
        @DisplayName("제약 이름을 알 수 없으면 409 COMMON_409_1")
        void fallsBackToConflictWithoutName() {
            assertThat(resolver.resolve(null)).isEqualTo(GeneralErrorCode.CONFLICT_ERROR);
        }

        @Test
        @DisplayName("매핑 키도 정규화해서 비교한다")
        void normalizesMappingKeys() {
            UniqueConstraintResolver upperCaseKeys = new UniqueConstraintResolver(List.of(
                    () -> Map.of("audio_stream.UK_AUDIO_STREAM_PATH", StreamErrorCode.DB_CONSTRAINTS_FAILED)));

            assertThat(upperCaseKeys.resolve("uk_audio_stream_path"))
                    .isEqualTo(StreamErrorCode.DB_CONSTRAINTS_FAILED);
        }
    }

    @Nested
    @DisplayName("여러 도메인 매핑 병합")
    class Merge {

        @Test
        @DisplayName("같은 제약 이름을 다른 코드로 등록하면 기동 시점에 실패한다")
        void rejectsConflictingDuplicate() {
            UniqueConstraintMapping other = () -> Map.of("uk_audio_stream_path", GeneralErrorCode.BAD_REQUEST_ERROR);

            assertThatThrownBy(() -> new UniqueConstraintResolver(List.of(STREAM_MAPPING, other)))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("uk_audio_stream_path");
        }

        @Test
        @DisplayName("같은 제약 이름을 같은 코드로 등록한 것은 허용한다")
        void allowsSameCodeDuplicate() {
            UniqueConstraintMapping same = () -> Map.of("uk_audio_stream_path", StreamErrorCode.DB_CONSTRAINTS_FAILED);

            UniqueConstraintResolver resolver = new UniqueConstraintResolver(List.of(STREAM_MAPPING, same));

            assertThat(resolver.resolve("uk_audio_stream_path")).isEqualTo(StreamErrorCode.DB_CONSTRAINTS_FAILED);
        }
    }
}
