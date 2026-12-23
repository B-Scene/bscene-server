package com.umc.bscene.global.exception;

import com.umc.bscene.global.response.code.BaseResponseCode;
import com.umc.bscene.global.response.code.GeneralErrorCode;
import org.hibernate.exception.ConstraintViolationException;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 위반된 제약 이름 → 에러 코드 변환.
 * <p>
 * 도메인들이 기여한 UniqueConstraintMapping을 하나로 합쳐 두고,
 * 예외 원인 체인의 unique 위반(Hibernate ConstraintViolationException)에서 꺼낸 제약 이름으로 코드를 찾는다.
 * 매핑이 없으면 409 일반 코드(CONFLICT_ERROR)를 돌려준다.
 */
final class UniqueConstraintResolver {

    // 원인 체인이 비정상적으로 길거나 순환할 때를 대비한 탐색 상한
    private static final int MAX_CAUSE_DEPTH = 20;

    // SQL 표준 unique_violation
    private static final String UNIQUE_VIOLATION_SQL_STATE = "23505";

    private final Map<String, BaseResponseCode> codes;

    UniqueConstraintResolver(List<UniqueConstraintMapping> mappings) {
        Map<String, BaseResponseCode> merged = new HashMap<>();

        for (UniqueConstraintMapping mapping : mappings) {
            mapping.constraintCodes().forEach((name, code) -> {
                BaseResponseCode previous = merged.putIfAbsent(normalize(name), code);

                // 도메인끼리 같은 제약 이름을 다른 코드로 등록하면 어느 쪽이 맞는지 알 수 없으므로 기동 시점에 실패시킨다
                if (previous != null && !previous.equals(code))
                    throw new IllegalStateException("제약 이름 " + name + "이 서로 다른 에러 코드로 중복 등록되었습니다: "
                            + previous.getCode() + ", " + code.getCode());
            });
        }

        this.codes = Map.copyOf(merged);
    }

    BaseResponseCode resolve(String constraintName) {
        String normalized = normalize(constraintName);
        if (normalized == null)
            return GeneralErrorCode.CONFLICT_ERROR;

        return codes.getOrDefault(normalized, GeneralErrorCode.CONFLICT_ERROR);
    }

    /**
     * 원인 체인에서 unique 위반인 Hibernate ConstraintViolationException을 찾는다.
     * FK·NOT NULL·CHECK 위반이거나, 체인에 Hibernate 제약 예외가 없으면(길이 초과 DataException 등) null.
     * (Spring은 Hibernate 예외를 DataIntegrityViolationException의 cause로 감싸서 던진다)
     */
    static ConstraintViolationException findUniqueViolation(Throwable throwable) {
        Throwable current = throwable;

        for (int depth = 0; current != null && depth < MAX_CAUSE_DEPTH; depth++) {
            if (current instanceof ConstraintViolationException violation)
                return isUnique(violation) ? violation : null;

            current = current.getCause();
        }

        return null;
    }

    // MySQL은 무결성 위반을 모두 SQLSTATE 23000으로 주지만, Hibernate MySQLDialect가 에러 코드 1062를 UNIQUE로 분류한다.
    // 방언이 분류하지 못하는 DB(테스트 H2 + MySQLDialect → OTHER)는 SQL 표준 unique 위반 SQLSTATE 23505로 판단한다
    private static boolean isUnique(ConstraintViolationException violation) {
        return violation.getKind() == ConstraintViolationException.ConstraintKind.UNIQUE
                || UNIQUE_VIOLATION_SQL_STATE.equals(violation.getSQLState());
    }

    /**
     * MySQL 8은 제약 이름을 'table.uk_name' 형태로 줄 때가 있어 마지막 '.' 뒤만 쓰고, 대소문자는 무시한다.
     */
    static String normalize(String constraintName) {
        if (constraintName == null || constraintName.isBlank())
            return null;

        String trimmed = constraintName.trim();
        int lastDot = trimmed.lastIndexOf('.');
        String simpleName = lastDot >= 0 ? trimmed.substring(lastDot + 1) : trimmed;

        return simpleName.isBlank() ? null : simpleName.toLowerCase(Locale.ROOT);
    }
}
