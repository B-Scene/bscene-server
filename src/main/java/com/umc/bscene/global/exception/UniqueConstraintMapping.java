package com.umc.bscene.global.exception;

import com.umc.bscene.global.response.code.BaseResponseCode;

import java.util.Map;

/**
 * 도메인이 이름 붙인 DB 제약 → 에러 코드 매핑.
 * <p>
 * 각 도메인 config가 이 타입의 빈을 등록하면 GlobalExceptionHandler가 모아서
 * DataIntegrityViolationException을 해당 도메인 에러 코드로 응답한다.
 * global이 도메인 에러 코드를 직접 알지 않도록 매핑은 도메인에서 기여한다.
 */
@FunctionalInterface
public interface UniqueConstraintMapping {

    /**
     * key: 제약 이름 (예: uk_audio_stream_path). 대소문자·테이블 접두사는 무시하고 비교한다.
     * value: 위반 시 응답할 에러 코드
     */
    Map<String, BaseResponseCode> constraintCodes();
}
