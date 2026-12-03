package com.exam.controller;

import com.exam.common.Result;
import com.exam.dto.LoginRequest;
import com.exam.dto.LoginVO;
import com.exam.security.LoginUser;
import com.exam.security.SecurityUtils;
import com.exam.service.AuthService;
import com.exam.service.AvatarService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import javax.validation.Valid;

/** 登录、查当前用户、退出。JWT 无状态，logout 主要由前端删掉 token。 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {
    private final AuthService authService;
    private final AvatarService avatarService;
    private final com.exam.security.LoginRateLimiter limiter;
    private final com.exam.service.OperLogService operLogService;
    private final com.exam.security.ClientIpResolver clientIp;
    @org.springframework.beans.factory.annotation.Value("${exam.registration-enabled:false}") private boolean registrationEnabled;

    @GetMapping("/policy") public Result<java.util.Map<String,Object>> policy() {
        return Result.ok(java.util.Collections.singletonMap("registrationEnabled",registrationEnabled));
    }

    /** 校验用户名密码，返回 token 和角色，前端按角色跳教师端或学生端。 */
    @PostMapping("/login")
    public Result<LoginVO> login(@Valid @RequestBody LoginRequest req,javax.servlet.http.HttpServletRequest request) {
        String ip=clientIp.resolve(request);
        if(ip==null)ip="unknown";
        AuthService.LoginIdentity identity=authService.resolveLogin(req.getUsername());
        limiter.acquire(identity.getUsername(),ip);
        try {
            LoginVO vo=authService.login(req,identity);limiter.success(identity.getUsername());
            operLogService.logAs(vo.getUserId(),vo.getUsername(),"登录成功","ip="+ip);
            return Result.ok(vo);
        } catch(AuthService.AmbiguousName e) {
            operLogService.logAs(null,req.getUsername(),"登录失败","姓名不能唯一识别账号；ip="+ip);
            throw new com.exam.common.BizException(401,"该姓名对应多个可登录账号，请使用学号或用户名登录；本时间窗口还可尝试"+limiter.remaining(identity.getUsername())+"次");
        } catch(org.springframework.security.core.AuthenticationException | com.exam.common.BizException e) {
            operLogService.logAs(null,req.getUsername(),"登录失败","ip="+ip);
            throw new com.exam.common.BizException(401,"账号、密码或账号状态不正确；本时间窗口还可尝试"+limiter.remaining(identity.getUsername())+"次");
        }
    }

    @GetMapping("/me")
    public Result<LoginVO> me() {
        LoginUser user = SecurityUtils.requireUser();
        return Result.ok(authService.profile(user));
    }

    @PostMapping("/register")
    public Result<LoginVO> register(@Valid @RequestBody com.exam.dto.RegisterRequest req) {
        if(!registrationEnabled) throw new com.exam.common.BizException(403,"自助注册已关闭，请联系管理员按班级分配账号");
        return Result.ok(authService.register(req));
    }

    @PostMapping("/logout")
    public Result<Void> logout(@org.springframework.web.bind.annotation.RequestHeader(value="Authorization",required=false) String authorization) {
        authService.logout(authorization);
        return Result.ok();
    }

    @GetMapping("/avatar")
    public ResponseEntity<byte[]> avatar() {
        return avatarService.image(SecurityUtils.requireUser().getUserId());
    }

    @PostMapping("/avatar")
    public Result<Void> uploadAvatar(@RequestParam("file") MultipartFile file) {
        avatarService.save(SecurityUtils.requireUser().getUserId(), file);
        return Result.ok();
    }

    @DeleteMapping("/avatar")
    public Result<Void> deleteAvatar() {
        avatarService.delete(SecurityUtils.requireUser().getUserId());
        return Result.ok();
    }
}
