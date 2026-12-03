package com.exam.common;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import javax.servlet.http.HttpServletResponse;

/**
 * 全局异常处理：任何 Controller 抛出的异常都在这里变成统一 JSON，避免把堆栈直接返回给前端。
 */
@RestControllerAdvice
@lombok.extern.slf4j.Slf4j
public class GlobalExceptionHandler {

    @ExceptionHandler(org.springframework.web.HttpRequestMethodNotSupportedException.class)
    public Result<Void> handleMethod(org.springframework.web.HttpRequestMethodNotSupportedException e, HttpServletResponse response) {
        response.setStatus(405);
        if(e.getSupportedMethods()!=null) response.setHeader("Allow",String.join(", ",e.getSupportedMethods()));
        return Result.fail(405,"请求方法不支持");
    }

    @ExceptionHandler(org.springframework.web.servlet.NoHandlerFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Result<Void> handleMissing() { return Result.fail(404,"接口不存在"); }

    @ExceptionHandler(org.springframework.web.HttpMediaTypeNotSupportedException.class)
    @ResponseStatus(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
    public Result<Void> handleMedia() { return Result.fail(415,"请求内容类型不支持"); }

    @ExceptionHandler(BizException.class)
    public Result<Void> handleBiz(BizException e, HttpServletResponse response) {
        response.setStatus(e.getCode() >= 400 && e.getCode() <= 599 ? e.getCode() : 400);
        if(e instanceof com.exam.security.LoginRateLimiter.Limited) response.setHeader("Retry-After",String.valueOf(((com.exam.security.LoginRateLimiter.Limited)e).getSeconds()));
        return Result.fail(e.getCode(), e.getMessage());
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, BindException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Void> handleValid(Exception e) {
        String msg = "参数错误";
        if (e instanceof MethodArgumentNotValidException) {
            MethodArgumentNotValidException ex = (MethodArgumentNotValidException) e;
            if (ex.getBindingResult().getFieldError() != null) {
                msg = ex.getBindingResult().getFieldError().getDefaultMessage();
            }
        }
        return Result.fail(msg);
    }

    @ExceptionHandler({org.springframework.http.converter.HttpMessageNotReadableException.class, org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class, org.springframework.web.bind.MissingServletRequestParameterException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Void> handleMalformed(Exception e) { return Result.fail(400,"请求格式或参数类型不正确"); }

    @ExceptionHandler(BadCredentialsException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public Result<Void> handleBadCredentials() {
        return Result.fail(401, "用户名或密码错误");
    }

    @ExceptionHandler(org.springframework.dao.DuplicateKeyException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public Result<Void> handleDuplicate() { return Result.fail(409,"用户名、学号或业务记录已存在，请勿重复操作"); }

    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public Result<Void> handleReferenceConflict() { return Result.fail(409,"记录已被关联或数据状态已变化，本次操作已回滚，请刷新后重试"); }

    @ExceptionHandler(org.springframework.security.authentication.DisabledException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public Result<Void> handleDisabled() { return Result.fail(401,"账号已停用"); }

    @ExceptionHandler(AccessDeniedException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public Result<Void> handleDenied() {
        return Result.fail(403, "没有权限");
    }

    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Result<Void> handleOther(Exception e) {
        log.error("Unhandled request failure type={} location={}", e.getClass().getSimpleName(),e.getStackTrace().length==0?"unknown":e.getStackTrace()[0]);
        return Result.fail(500, "服务器错误，请联系管理员");
    }
}
