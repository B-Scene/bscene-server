package com.umc.bscene.global.exception;

import com.umc.bscene.global.response.ErrorResponse;
import com.umc.bscene.global.response.code.BaseResponseCode;
import com.umc.bscene.global.response.code.GeneralErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;

@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    private final UniqueConstraintResolver uniqueConstraintResolver;

    /**
     * standalone MockMvc·단위 테스트용. 도메인 매핑 없이 제약 위반은 모두 409 COMMON_409_1로 응답한다.
     */
    public GlobalExceptionHandler() {
        this(List.of());
    }

    /**
     * 도메인 config들이 등록한 UniqueConstraintMapping 빈을 모은다.
     * 매핑 빈이 하나도 없는 슬라이스 테스트(@WebMvcTest 등)에서는 빈 리스트가 주입된다.
     */
    @Autowired
    public GlobalExceptionHandler(List<UniqueConstraintMapping> uniqueConstraintMappings) {
        this.uniqueConstraintResolver = new UniqueConstraintResolver(uniqueConstraintMappings);
    }

    /**
     * RequestBody 객체에 Validation 할 때, 필드에 선언된 검증 조건 위반 시 발생
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse<?>> handleMethodArgumentNotValidException(
            MethodArgumentNotValidException e
    ) {
        log.error("MethodArgumentNotValidException : {}", e.getMessage(), e);
        ErrorResponse<?> errorResponse = ErrorResponse.of(
                GeneralErrorCode.INVALID_HTTP_MESSAGE_BODY,
                e.getFieldError().getDefaultMessage()
        );
        return ResponseEntity.status(errorResponse.getStatus()).body(errorResponse);
    }

    /**
     * QueryParam, ModelAttribute 객체에 Validation 할 때, 필드에 선언된 검증 조건 위반 시 발생
     */
    @ExceptionHandler(BindException.class)
    public ResponseEntity<ErrorResponse<?>> handleBindException(BindException e) {
        log.error("BindException : {}", e.getMessage(), e);
        ErrorResponse<?> errorResponse = ErrorResponse.of(
                GeneralErrorCode.INVALID_HTTP_MESSAGE_BODY,
                e.getFieldError().getDefaultMessage()
        );
        return ResponseEntity.status(errorResponse.getStatus()).body(errorResponse);
    }

    /**
     * RequestBody 객체의 JSON 파싱 실패 (JSON 문법 오류, 타입 불일치, 필수 바디 누락 등)
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse<?>> handleHttpMessageNotReadableException(
            HttpMessageNotReadableException e
    ) {
        log.error("HttpMessageNotReadableException : {}", e.getMessage(), e);
        ErrorResponse<?> errorResponse = ErrorResponse.from(GeneralErrorCode.INVALID_HTTP_MESSAGE_BODY);
        return ResponseEntity.status(errorResponse.getStatus()).body(errorResponse);
    }

    /**
     * 요청 파라미터가 타입 변환에 실패했을 때 (enum type 불일치, 쿼리/경로 파라미터의 타입 변환이 실패)
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse<?>> handleMethodArgumentTypeMismatchException(
            MethodArgumentTypeMismatchException e
    ) {
        log.error("MethodArgumentTypeMismatchException : {}", e.getMessage(), e);
        ErrorResponse<?> errorResponse = ErrorResponse.from(GeneralErrorCode.INVALID_HTTP_MESSAGE_PARAMETER);
        return ResponseEntity.status(errorResponse.getStatus()).body(errorResponse);
    }

    /**
     * 필수 쿼리 파라미터 누락 시 발생
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ErrorResponse<?>> handleMissingServletRequestParameterException(
            MissingServletRequestParameterException e
    ) {
        log.error("MissingServletRequestParameterException : {}", e.getMessage(), e);
        ErrorResponse<?> errorResponse = ErrorResponse.of(
                GeneralErrorCode.INVALID_HTTP_MESSAGE_PARAMETER,
                e.getParameterName() + " 파라미터가 필요합니다."
        );
        return ResponseEntity.status(errorResponse.getStatus()).body(errorResponse);
    }

    /**
     * Request Part 누락 시 발생
     */
    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ErrorResponse<?>> handleMissingServletRequestPartException(
            MissingServletRequestPartException e
    ) {
        log.error("MissingServletRequestPartException : {}", e.getMessage(), e);
        ErrorResponse<?> errorResponse = ErrorResponse.from(GeneralErrorCode.INVALID_HTTP_MESSAGE_PARAMETER);
        return ResponseEntity.status(errorResponse.getStatus()).body(errorResponse);
    }

    /**
     * 지원하지 않는 HTTP 메소드를 호출할 경우
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse<?>> handleHttpRequestMethodNotSupportedException(
            HttpRequestMethodNotSupportedException e
    ) {
        log.error("HttpRequestMethodNotSupportedException : {}", e.getMessage(), e);
        ErrorResponse<?> errorResponse = ErrorResponse.from(GeneralErrorCode.UNSUPPORTED_HTTP_METHOD);
        return ResponseEntity.status(errorResponse.getStatus()).body(errorResponse);
    }

    /**
     * 존재하지 않는 엔드포인트 호출 시 발생
     */
    @ExceptionHandler(NoHandlerFoundException.class)
    public ResponseEntity<ErrorResponse<?>> handleNoHandlerFoundException(
            NoHandlerFoundException e
    ) {
        log.error("NoHandlerFoundException : {}", e.getMessage(), e);
        ErrorResponse<?> errorResponse = ErrorResponse.from(GeneralErrorCode.NOT_FOUND_ENDPOINT);
        return ResponseEntity.status(errorResponse.getStatus()).body(errorResponse);
    }

    /**
     * 정적 리소스도 찾지 못했을 때 발생
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorResponse<?>> handleNoResourceFoundException(
            NoResourceFoundException e
    ) {
        log.error("NoResourceFoundException : {}", e.getMessage(), e);
        ErrorResponse<?> errorResponse = ErrorResponse.from(GeneralErrorCode.NOT_FOUND_ENDPOINT);
        return ResponseEntity.status(errorResponse.getStatus()).body(errorResponse);
    }

    /**
     * SSE 등 비동기 응답 도중 클라이언트가 연결을 끊었을 때(Broken pipe) 발생.
     * 정상적인 이탈 이벤트이므로 에러 응답을 시도하지 않는다.
     * (이미 커밋된 text/event-stream 응답에는 JSON 바디를 쓸 수 없어 No converter 경고만 유발)
     */
    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public void handleAsyncRequestNotUsableException(AsyncRequestNotUsableException e) {
        log.debug("AsyncRequestNotUsableException : 클라이언트 연결 종료 - {}", e.getMessage());
    }

    /**
     * 비즈니스 로직 에러
     */
    @ExceptionHandler(BaseException.class)
    public ResponseEntity<ErrorResponse<?>> handleBaseException(
            BaseException e,
            HttpServletRequest request
    ) {
        log.error("BaseException : {}", e.getBaseResponseCode().getMessage(), e);
        ErrorResponse<?> errorResponse = ErrorResponse.from(e.getBaseResponseCode());

        // SSE(text/event-stream) 요청에는 JSON 바디를 쓸 수 없으므로(HttpMediaTypeNotAcceptableException)
        // 상태 코드만 반환한다.
        String accept = request.getHeader("Accept");
        if (accept != null && accept.contains(MediaType.TEXT_EVENT_STREAM_VALUE))
            return ResponseEntity.status(errorResponse.getStatus()).build();

        return ResponseEntity.status(errorResponse.getStatus()).body(errorResponse);
    }

    /**
     * DB 제약 조건 위반. 서비스에서 따로 catch하지 않은 위반을 처리한다.
     * <p>
     * save·saveAndFlush 시점 위반은 리포지토리 프록시가, 커밋 시점(dirty checking flush) 위반은
     * JpaTransactionManager가 DataIntegrityViolationException으로 바꿔 @Transactional 메소드 밖,
     * 즉 컨트롤러 밖으로 던진다. 그래서 컨트롤러마다 try-catch를 두르는 AOP 없이 이 핸들러 하나로 두 시점을 모두 잡는다.
     * <p>
     * unique 위반만 409로 응답한다. 제약 이름이 도메인 매핑(UniqueConstraintMapping)에 있으면 그 에러 코드로, 없으면 COMMON_409_1로.
     * FK·NOT NULL·CHECK 위반, 길이 초과 등은 서버 버그나 입력 오류일 수 있어 409로 가리지 않고 기존처럼 500으로 처리한다.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse<?>> handleDataIntegrityViolationException(
            DataIntegrityViolationException e
    ) {
        ConstraintViolationException uniqueViolation = UniqueConstraintResolver.findUniqueViolation(e);
        if (uniqueViolation == null)
            return handleException(e);

        String constraintName = uniqueViolation.getConstraintName();
        BaseResponseCode code = uniqueConstraintResolver.resolve(constraintName);

        // 매핑된 위반은 예상된 동시 요청 경합이라 제약 이름·코드만 남긴다 (예외 메시지에 중복 값이 들어 있어 제외).
        // 매핑이 없는 unique 위반은 원인 파악이 필요하므로 스택까지 남긴다
        if (code == GeneralErrorCode.CONFLICT_ERROR)
            log.error("DataIntegrityViolationException : 매핑 없는 unique 위반 constraint={}, {}",
                    constraintName, e.getMessage(), e);
        else
            log.warn("DataIntegrityViolationException : constraint={}, code={}", constraintName, code.getCode());

        ErrorResponse<?> errorResponse = ErrorResponse.from(code);
        return ResponseEntity.status(errorResponse.getStatus()).body(errorResponse);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse<?>> handleException(
            Exception e
    ) {
        log.error("Exception : {}", e.getMessage(), e);
        ErrorResponse<Object> errorResponse = ErrorResponse.from(GeneralErrorCode.SERVER_ERROR);
        return ResponseEntity.status(errorResponse.getStatus()).body(errorResponse);
    }
}

