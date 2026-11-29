package com.simpleflashcard.exception;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Turns errors into RFC 9457 problem+json bodies with a {@code code} property. */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ProblemDetail> handleApi(ApiException e) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(e.getStatus(), e.getMessage());
        pd.setProperty("code", e.getCode());
        e.getExtra().forEach(pd::setProperty);
        return ResponseEntity.status(e.getStatus()).body(pd);
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ResponseEntity<ProblemDetail> handleVersionConflict(OptimisticLockingFailureException e) {
        return handleApi(new ApiException(HttpStatus.CONFLICT, "version-conflict",
                "This deck was changed somewhere else. Reload to get the latest version."));
    }

    @ExceptionHandler(DuplicateKeyException.class)
    ResponseEntity<ProblemDetail> handleDuplicate(DuplicateKeyException e) {
        return handleApi(new ApiException(HttpStatus.CONFLICT, "duplicate", "That already exists."));
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<Map<String, String>> errors = ex.getFieldErrors().stream()
                .map(f -> Map.of("field", f.getField(),
                        "message", Objects.requireNonNullElse(f.getDefaultMessage(), "is invalid")))
                .toList();
        ProblemDetail pd = ex.getBody();
        FieldError first = ex.getFieldError();
        pd.setDetail(first == null ? "The request is invalid."
                : first.getField() + " " + Objects.requireNonNullElse(first.getDefaultMessage(), "is invalid"));
        pd.setProperty("code", "invalid");
        pd.setProperty("errors", errors);
        return handleExceptionInternal(ex, pd, headers, status, request);
    }
}
