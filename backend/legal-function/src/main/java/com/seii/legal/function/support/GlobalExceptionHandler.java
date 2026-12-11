package com.seii.legal.function.support;

import com.seii.legal.common.exception.AuthException;
import com.seii.legal.common.exception.BusinessException;
import com.seii.legal.common.result.AppResult;
import com.seii.legal.data.repository.DataConflictException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 全局异常适配器：将鉴权/业务/数据冲突/参数异常统一封装为 AppResult.fail，兜底不泄露内部堆栈。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(AuthException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public AppResult<Void> handleAuth(AuthException ex) {
        return AppResult.fail(ex.getMessage());
    }

    @ExceptionHandler(BusinessException.class)
    public AppResult<Void> handleBusiness(BusinessException ex) {
        return AppResult.fail(ex.getMessage());
    }

    @ExceptionHandler(DataConflictException.class)
    public AppResult<Void> handleDataConflict(DataConflictException ex) {
        return AppResult.fail(ex.getMessage());
    }

    @ExceptionHandler(IllegalStateException.class)
    public AppResult<Void> handleIllegalState(IllegalStateException ex) {
        return AppResult.fail(ex.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public AppResult<Void> handleIllegalArgument(IllegalArgumentException ex) {
        return AppResult.fail(ex.getMessage());
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<AppResult<Void>> handleMissingHeader(MissingRequestHeaderException ex) {
        if ("Authorization".equalsIgnoreCase(ex.getHeaderName())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(AppResult.fail("登录已失效，请重新登录"));
        }
        return ResponseEntity.ok(AppResult.fail("缺少请求头：" + ex.getHeaderName()));
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public AppResult<Void> handleMissingParam(MissingServletRequestParameterException ex) {
        return AppResult.fail("缺少必填参数：" + ex.getParameterName());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public AppResult<Void> handleUnreadable(HttpMessageNotReadableException ex) {
        return AppResult.fail("请求体格式错误");
    }

    @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class})
    public ResponseEntity<AppResult<Void>> handleNotFound(Exception ex, HttpServletRequest request) {
        log.debug("未知接口 {} {}", request.getMethod(), request.getRequestURI());
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(AppResult.fail("接口不存在"));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<AppResult<Void>> handleMethodNotAllowed(
            HttpRequestMethodNotSupportedException ex, HttpServletRequest request) {
        log.debug("请求方法不允许 {} {}", request.getMethod(), request.getRequestURI());
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(AppResult.fail("请求方法不允许"));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public AppResult<Void> handleDataIntegrity(
            DataIntegrityViolationException ex, HttpServletRequest request) {
        log.error("数据约束失败 {} {}", request.getMethod(), request.getRequestURI(), ex);
        return AppResult.fail("数据保存失败：关联数据不存在或违反唯一约束，请刷新后重试");
    }

    @ExceptionHandler(Exception.class)
    public AppResult<Void> handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("未处理异常 {} {}", request.getMethod(), request.getRequestURI(), ex);
        return AppResult.fail("系统繁忙，请稍后重试");
    }
}
