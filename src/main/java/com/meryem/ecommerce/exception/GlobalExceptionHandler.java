
package com.meryem.ecommerce.exception;

import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import jakarta.servlet.http.HttpServletRequest;

import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Map;
import java.util.TreeMap;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log =
            LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ApiError> handleBadCredentials(HttpServletRequest request) {
        return buildErrorResponse(HttpStatus.UNAUTHORIZED, "Invalid email or password", request);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiError> handleAccessDenied(HttpServletRequest request) {
        return buildErrorResponse(HttpStatus.FORBIDDEN, "Access denied", request);
    }

    @ExceptionHandler(InvalidPasswordException.class)
    public ResponseEntity<ApiError> handleInvalidPassword(InvalidPasswordException failure,
                                                          HttpServletRequest request) {
        return buildErrorResponse(HttpStatus.BAD_REQUEST, failure.getMessage(), request);
    }

    @ExceptionHandler(InvalidRequestException.class)
    public ResponseEntity<ApiError> handleInvalidRequest(InvalidRequestException failure, HttpServletRequest request) {
        if (failure.getField() != null) {
            return validationError(request, Map.of(failure.getField(), failure.getMessage()));
        }
        return buildErrorResponse(HttpStatus.BAD_REQUEST, failure.getMessage(), request);
    }

    @ExceptionHandler({EmptyCartException.class, OrderLimitExceededException.class})
    public ResponseEntity<ApiError> handleOrderConflict(RuntimeException failure, HttpServletRequest request) {
        return buildErrorResponse(HttpStatus.CONFLICT, failure.getMessage(), request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleMalformedRequest(HttpMessageNotReadableException failure,
                                                          HttpServletRequest request) {
        if (failure.getCause() instanceof InvalidFormatException invalidFormat) {
            var path = invalidFormat.getPath();
            if (!path.isEmpty()) {
                String field = path.get(path.size() - 1).getFieldName();
                if (field != null) {
                    return validationError(request, Map.of(field, "Invalid value"));
                }
            }
        }
        return buildErrorResponse(HttpStatus.BAD_REQUEST, "Invalid request", request);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> handleTypeMismatch(MethodArgumentTypeMismatchException failure,
                                                       HttpServletRequest request) {
        return validationError(request, Map.of(failure.getName(), "Invalid value"));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> handleDataIntegrity(DataIntegrityViolationException failure,
                                                       HttpServletRequest request) {
        if (failure.getCause() instanceof ConstraintViolationException violation) {
            if ("23503".equals(violation.getSQLState())) {
                return buildErrorResponse(HttpStatus.CONFLICT, "Related records prevent this operation", request);
            }
            if ("23514".equals(violation.getSQLState())
                    && "orders_total_price_check".equals(violation.getConstraintName())) {
                return buildErrorResponse(HttpStatus.CONFLICT, "Order total is outside the supported range", request);
            }
        }
        return buildErrorResponse(HttpStatus.CONFLICT, "The operation conflicts with data constraints", request);
    }

    // 404 - Resource Not Found

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ApiError> handleResourceNotFoundException(
            ResourceNotFoundException exception,
            HttpServletRequest request) {

        return buildErrorResponse(
                HttpStatus.NOT_FOUND,
                exception.getMessage(),
                request
        );
    }

    // 400 - Validation Errors

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidationExceptions(MethodArgumentNotValidException exception,
                                                               HttpServletRequest request) {
        Map<String, String> errors = new TreeMap<>();
        exception.getBindingResult().getFieldErrors().forEach(error ->
                errors.putIfAbsent(error.getField(),
                        error.getDefaultMessage() == null ? "Invalid value" : error.getDefaultMessage()));
        return validationError(request, errors);
    }

    private ResponseEntity<ApiError> validationError(HttpServletRequest request, Map<String, String> errors) {
        return ResponseEntity.badRequest().body(
                ApiError.of(HttpStatus.BAD_REQUEST, "Validation failed", request.getRequestURI(), errors));
    }

    // 409 - Insufficient Stock

    @ExceptionHandler(InsufficientStockException.class)
    public ResponseEntity<ApiError> handleInsufficientStockException(
            InsufficientStockException exception,
            HttpServletRequest request) {

        return buildErrorResponse(
                HttpStatus.CONFLICT,
                exception.getMessage(),
                request
        );
    }

    // 409 - Invalid Order Status

    @ExceptionHandler(InvalidOrderStatusException.class)
    public ResponseEntity<ApiError> handleInvalidOrderStatusException(
            InvalidOrderStatusException exception,
            HttpServletRequest request) {

        return buildErrorResponse(
                HttpStatus.CONFLICT,
                exception.getMessage(),
                request
        );
    }

    // 409 - Optimistic Locking Conflict

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ApiError> handleOptimisticLocking(
            OptimisticLockingFailureException exception,
            HttpServletRequest request) {

        return buildErrorResponse(
                HttpStatus.CONFLICT,
                "Veri başka bir işlem tarafından güncellendi. Lütfen tekrar deneyin.",
                request
        );
    }

    // 409 - Email Already Exists

    @ExceptionHandler(EmailAlreadyExistsException.class)
    public ResponseEntity<ApiError> handleEmailAlreadyExists(
            EmailAlreadyExistsException exception,
            HttpServletRequest request) {

        return buildErrorResponse(
                HttpStatus.CONFLICT,
                exception.getMessage(),
                request
        );
    }

    // 500 - Unexpected Server Errors

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleGeneralException(
            Exception exception,
            HttpServletRequest request) {

        log.error("Unexpected request failure ({})", exception.getClass().getSimpleName());

        return buildErrorResponse(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "An unexpected error occurred",
                request
        );
    }

    // Common Error Response Builder

    private ResponseEntity<ApiError> buildErrorResponse(
            HttpStatus status,
            String message,
            HttpServletRequest request) {

        ApiError apiError = ApiError.of(status, message, request.getRequestURI());

        return ResponseEntity
                .status(status)
                .body(apiError);
    }
}
