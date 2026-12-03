package com.exam.service;

import com.exam.common.BizException;
import com.exam.dto.LoginRequest;
import com.exam.dto.LoginVO;
import com.exam.security.JwtUtil;
import com.exam.security.LoginUser;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
/** 登录认证：校验密码后签发 JWT。 */
public class AuthService {
    private final AuthenticationManager authenticationManager;
    private final JwtUtil jwtUtil;
    private final AvatarService avatarService;
    private final SchoolClassService schoolClassService;
    private final com.exam.mapper.SysUserMapper userMapper;
    private final com.exam.mapper.StudentMapper studentMapper;
    private final org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;
    private final com.exam.security.TokenRevocationService revocationService;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    @lombok.Getter @lombok.RequiredArgsConstructor
    public static class LoginIdentity {
        private final String username;
        private final boolean ambiguous;
    }

    public static class AmbiguousName extends org.springframework.security.authentication.BadCredentialsException {
        public AmbiguousName(){super("姓名不能唯一识别账号，请使用学号或用户名登录");}
    }

    /** 姓名仅作本次登录别名；JWT与后续鉴权始终使用原用户名。 */
    public LoginIdentity resolveLogin(String input) {
        String identifier=input==null?"":input.trim();
        com.exam.entity.SysUser exact=userMapper.selectOne(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.exam.entity.SysUser>().eq(com.exam.entity.SysUser::getUsername,identifier));
        if(exact!=null)return new LoginIdentity(exact.getUsername(),false);
        java.util.List<String> numbers=jdbc.queryForList("SELECT u.username FROM student s JOIN sys_user u ON u.id=s.user_id WHERE s.student_no=? AND u.role='STUDENT' LIMIT 1",String.class,identifier);
        if(!numbers.isEmpty())return new LoginIdentity(numbers.get(0),false);
        java.util.List<String> names=jdbc.queryForList("SELECT u.username FROM sys_user u LEFT JOIN student s ON s.user_id=u.id WHERE u.status=1 AND NOT EXISTS (SELECT 1 FROM account_retirement r WHERE r.user_id=u.id) AND ((u.role='STUDENT' AND s.status=1 AND s.name=?) OR (u.role='TEACHER' AND u.real_name=?)) ORDER BY u.id LIMIT 2",String.class,identifier,identifier);
        return new LoginIdentity(names.size()==1?names.get(0):identifier,names.size()>1);
    }

    @org.springframework.transaction.annotation.Transactional
    public LoginVO register(com.exam.dto.RegisterRequest req) {
        com.exam.entity.SchoolClass schoolClass=schoolClassService.requireActive(req.getClassId());
        SchoolClassService.validatePhone(req.getPhone());
        String username=req.getUsername().trim();
        String studentNo=req.getStudentNo().trim();
        if(studentNo.isEmpty() || req.getRealName().trim().isEmpty()) throw new BizException("学号和姓名不能为空");
        if(userMapper.selectCount(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.exam.entity.SysUser>().eq(com.exam.entity.SysUser::getUsername,username))>0)
            throw new BizException("用户名已存在");
        if(studentMapper.selectCount(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.exam.entity.Student>().eq(com.exam.entity.Student::getStudentNo,studentNo))>0)
            throw new BizException("学号已存在");
        java.time.LocalDateTime now=java.time.LocalDateTime.now();
        com.exam.entity.SysUser user=new com.exam.entity.SysUser();
        user.setUsername(username); user.setPassword(passwordEncoder.encode(req.getPassword()));
        user.setRealName(req.getRealName().trim()); user.setRole("STUDENT"); user.setStatus(1); user.setCreatedAt(now); user.setUpdatedAt(now);
        userMapper.insert(user);
        com.exam.entity.Student student=new com.exam.entity.Student();
        student.setUserId(user.getId()); student.setStudentNo(studentNo); student.setName(user.getRealName());
        student.setDepartment(req.getDepartment()); student.setClassId(schoolClass.getId()); student.setClassName(schoolClass.getClassName()); student.setPhone(req.getPhone()); student.setEmail(req.getEmail());
        student.setStatus(1); student.setCreatedAt(now); student.setUpdatedAt(now); studentMapper.insert(student);
        LoginRequest login=new LoginRequest(); login.setUsername(username); login.setPassword(req.getPassword());
        return login(login);
    }

    public void logout(String header) {
        if(header!=null && header.startsWith("Bearer ")) {
            String token=header.substring(7); revocationService.revoke(token,jwtUtil.parse(token).getExpiration());
        }
    }

    public LoginVO login(LoginRequest req) {
        return login(req,resolveLogin(req.getUsername()));
    }

    public LoginVO login(LoginRequest req,LoginIdentity identity) {
        if(identity.isAmbiguous())throw new AmbiguousName();
        Authentication auth = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(identity.getUsername(), req.getPassword()));
        LoginUser user = (LoginUser) auth.getPrincipal();
        if (!user.isEnabled()) {
            throw new BizException("账号已停用");
        }
        LoginVO vo = new LoginVO();
        vo.setToken(jwtUtil.createToken(user.getUserId(), user.getUsername(), user.getRole(), user.getPassword()));
        vo.setUserId(user.getUserId());
        vo.setUsername(user.getUsername());
        vo.setRealName(user.getRealName());
        vo.setRole(user.getRole());
        vo.setStudentId(user.getStudentId());
        if(user.getStudentId()!=null) {
            com.exam.entity.Student student=studentMapper.selectById(user.getStudentId());
            if(student!=null) { vo.setClassId(student.getClassId()); vo.setClassName(student.getClassName()); vo.setStudentNo(student.getStudentNo()); vo.setPhone(student.getPhone()); }
        }
        vo.setHasAvatar(avatarService.hasAvatar(user.getUserId()));
        return vo;
    }

    public LoginVO profile(LoginUser user) {
        LoginVO vo = new LoginVO();
        vo.setUserId(user.getUserId());
        vo.setUsername(user.getUsername());
        vo.setRealName(user.getRealName());
        vo.setRole(user.getRole());
        vo.setStudentId(user.getStudentId());
        if(user.getStudentId()!=null) {
            com.exam.entity.Student student=studentMapper.selectById(user.getStudentId());
            if(student!=null) { vo.setClassId(student.getClassId()); vo.setClassName(student.getClassName()); vo.setStudentNo(student.getStudentNo()); vo.setPhone(student.getPhone()); }
        }
        vo.setHasAvatar(avatarService.hasAvatar(user.getUserId()));
        return vo;
    }
}
