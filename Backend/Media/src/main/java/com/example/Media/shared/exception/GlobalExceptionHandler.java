package com.example.Media.shared.exception;

import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.lang.NonNull;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final String BASE_ERROR_URI = "https://api.sangrah.com/errors/";

    public record FieldViolation(String field, String message) {}

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            @NonNull MethodArgumentNotValidException ex,
            @NonNull HttpHeaders headers,
            @NonNull HttpStatusCode status,
            @NonNull WebRequest request) {

        log.warn("Validation failed with {} error(s)", ex.getBindingResult().getErrorCount());

        List<FieldViolation> violations = ex.getBindingResult().getAllErrors().stream()
                .map(error -> new FieldViolation(
                        error instanceof FieldError fieldError ? fieldError.getField() : error.getObjectName(),
                        error.getDefaultMessage()))
                .toList();

        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            errors.put(error.getField(), error.getDefaultMessage());
        }

        ProblemDetail problem = buildProblemDetail(
                HttpStatus.BAD_REQUEST,
                "Validation Failed",
                "One or more request fields failed validation.",
                "validation-failed",
                request);
        problem.setProperty("errors", errors);
        problem.setProperty("violations", violations);

        return ResponseEntity.badRequest().body(problem);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            @NonNull HttpMessageNotReadableException ex,
            @NonNull HttpHeaders headers,
            @NonNull HttpStatusCode status,
            @NonNull WebRequest request) {

        log.warn("Malformed or unreadable request body: {}", ex.getMessage());
        ProblemDetail problem = buildProblemDetail(
                HttpStatus.BAD_REQUEST,
                "Malformed Request Body",
                "The request payload is malformed or contains unsupported values.",
                "invalid-body",
                request);
        return ResponseEntity.badRequest().body(problem);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotWritable(
            @NonNull HttpMessageNotWritableException ex,
            @NonNull HttpHeaders headers,
            @NonNull HttpStatusCode status,
            @NonNull WebRequest request) {
        log.error("❌ HttpMessageNotWritableException caught: {}", ex.getMessage(), ex);
        ProblemDetail problem = buildProblemDetail(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "Message Not Writable",
                ex.getMessage(),
                "message-not-writable",
                request);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(problem);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ProblemDetail> handleConstraintViolation(
            ConstraintViolationException ex,
            WebRequest request) {

        log.warn("Constraint violation: {}", ex.getMessage());
        Map<String, String> errors = new LinkedHashMap<>();
        ex.getConstraintViolations().forEach(v ->
                errors.put(v.getPropertyPath().toString(), v.getMessage()));

        ProblemDetail problem = buildProblemDetail(
                HttpStatus.BAD_REQUEST,
                "Constraint Violation",
                "One or more request parameters failed validation.",
                "constraint-violation",
                request);
        problem.setProperty("errors", errors);
        return ResponseEntity.badRequest().body(problem);
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ProblemDetail> handleMissingRequestHeader(
            MissingRequestHeaderException ex,
            WebRequest request) {

        boolean isAuthHeader = "X-User-Id".equalsIgnoreCase(ex.getHeaderName());
        HttpStatus status = isAuthHeader ? HttpStatus.UNAUTHORIZED : HttpStatus.BAD_REQUEST;
        String title = isAuthHeader ? "Authentication Required" : "Missing Request Header";
        String detail = isAuthHeader
                ? "Required authentication context is missing."
                : "Required request header '" + ex.getHeaderName() + "' is missing.";

        return ResponseEntity.status(status)
                .body(buildProblemDetail(status, title, detail, "missing-header", request));
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleResourceNotFound(
            ResourceNotFoundException ex,
            WebRequest request) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(buildProblemDetail(
                HttpStatus.NOT_FOUND, "Resource Not Found", ex.getMessage(), "not-found", request));
    }

    @ExceptionHandler(DomainValidationException.class)
    public ResponseEntity<ProblemDetail> handleDomainValidation(
            DomainValidationException ex,
            WebRequest request) {
        return ResponseEntity.badRequest().body(buildProblemDetail(
                HttpStatus.BAD_REQUEST, "Domain Validation Error", ex.getMessage(), "domain-validation", request));
    }

    @ExceptionHandler(MediaProcessingException.class)
    public ResponseEntity<ProblemDetail> handleMediaProcessing(
            MediaProcessingException ex,
            WebRequest request) {
        log.error("Media processing error in Media service: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(buildProblemDetail(
                HttpStatus.INTERNAL_SERVER_ERROR, "Media Processing Error", ex.getMessage(), "media-processing", request));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ProblemDetail> handleMethodArgumentTypeMismatch(
            MethodArgumentTypeMismatchException ex,
            WebRequest request) {
        String detail = "Parameter '" + ex.getName() + "' is invalid: " + ex.getValue();
        return ResponseEntity.badRequest().body(buildProblemDetail(
                HttpStatus.BAD_REQUEST, "Invalid Parameter", detail, "type-mismatch", request));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> handleIllegalArgument(
            IllegalArgumentException ex,
            WebRequest request) {
        return ResponseEntity.badRequest().body(buildProblemDetail(
                HttpStatus.BAD_REQUEST, "Invalid Argument", ex.getMessage(), "bad-request", request));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ProblemDetail> handleIllegalState(
            IllegalStateException ex,
            WebRequest request) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(buildProblemDetail(
                HttpStatus.CONFLICT, "Operation Conflict", ex.getMessage(), "conflict", request));
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ProblemDetail> handleOptimisticLockingFailure(
            OptimisticLockingFailureException ex,
            WebRequest request) {
        log.warn("Optimistic locking conflict: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(buildProblemDetail(
                HttpStatus.CONFLICT,
                "Concurrent Modification Conflict",
                "The resource was modified by another transaction. Please reload and try again.",
                "conflict",
                request));
    }

    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<ProblemDetail> handleSecurityException(
            SecurityException ex,
            WebRequest request) {
        log.warn("Forbidden access in Media service: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(buildProblemDetail(
                HttpStatus.FORBIDDEN, "Forbidden", ex.getMessage(), "forbidden", request));
    }

    @ExceptionHandler(PurgeWindowActiveException.class)
    public ResponseEntity<ProblemDetail> handlePurgeWindowActive(
            PurgeWindowActiveException ex,
            WebRequest request) {
        ProblemDetail problem = buildProblemDetail(
                HttpStatus.CONFLICT,
                "Nightly Purge Window Active",
                ex.getMessage(),
                "nightly-purge-window",
                request);
        problem.setProperty("code", ex.getCode());
        problem.setProperty("resumesAt", ex.getResumesAt());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }

    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<ProblemDetail> handleDuplicateKey(
            DuplicateKeyException ex,
            WebRequest request) {
        log.warn("Duplicate key conflict in Media service: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(buildProblemDetail(
                HttpStatus.CONFLICT, "Duplicate Resource Conflict", "A conflicting resource already exists.", "conflict", request));
    }

    @Override
    protected ResponseEntity<Object> handleMissingServletRequestParameter(
            @NonNull MissingServletRequestParameterException ex,
            @NonNull HttpHeaders headers,
            @NonNull HttpStatusCode status,
            @NonNull WebRequest request) {
        return ResponseEntity.badRequest().body(buildProblemDetail(
                HttpStatus.BAD_REQUEST,
                "Missing Request Parameter",
                "Required request parameter '" + ex.getParameterName() + "' is missing.",
                "missing-parameter",
                request));
    }

    @Override
    protected ResponseEntity<Object> handleNoResourceFoundException(
            @NonNull NoResourceFoundException ex,
            @NonNull HttpHeaders headers,
            @NonNull HttpStatusCode status,
            @NonNull WebRequest request) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(buildProblemDetail(
                HttpStatus.NOT_FOUND, "Endpoint Not Found", ex.getMessage(), "not-found", request));
    }

    @Override
    protected ResponseEntity<Object> handleHttpRequestMethodNotSupported(
            @NonNull HttpRequestMethodNotSupportedException ex,
            @NonNull HttpHeaders headers,
            @NonNull HttpStatusCode status,
            @NonNull WebRequest request) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).body(buildProblemDetail(
                HttpStatus.METHOD_NOT_ALLOWED, "Method Not Allowed", ex.getMessage(), "method-not-allowed", request));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleGlobalException(
            Exception ex,
            WebRequest request) {
        log.error("Unhandled internal exception in Media service", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(buildProblemDetail(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "Internal Server Error",
                "An unexpected internal server error occurred.",
                "internal-server-error",
                request));
    }

    private ProblemDetail buildProblemDetail(
            HttpStatus status,
            String title,
            String detail,
            String slug,
            WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setType(URI.create(BASE_ERROR_URI + slug));
        problem.setInstance(URI.create(request.getDescription(false).replace("uri=", "")));
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }
}
