package com.exam.security;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.exam.entity.Student;
import com.exam.entity.SysUser;
import com.exam.mapper.StudentMapper;
import com.exam.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
/** 按用户名加载账号；学生角色再查出 student 表主键。 */
public class UserDetailsServiceImpl implements UserDetailsService {

    private final SysUserMapper sysUserMapper;
    private final StudentMapper studentMapper;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        SysUser user = sysUserMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, username));
        if (user == null) {
            throw new UsernameNotFoundException("用户不存在");
        }
        Long studentId = null;
        boolean studentEnabled=true;
        if ("STUDENT".equals(user.getRole())) {
            Student student = studentMapper.selectOne(new LambdaQueryWrapper<Student>()
                    .eq(Student::getUserId, user.getId()));
            if (student != null) {
                studentId = student.getId();
            }
            studentEnabled=student!=null && Integer.valueOf(1).equals(student.getStatus());
        }
        return new LoginUser(user.getId(), studentId, user.getUsername(), user.getPassword(),
                user.getRealName(), user.getRole(), Integer.valueOf(1).equals(user.getStatus()) && studentEnabled
                && jdbc.queryForObject("SELECT COUNT(*) FROM account_retirement WHERE user_id=?",Long.class,user.getId())==0L);
    }
}
