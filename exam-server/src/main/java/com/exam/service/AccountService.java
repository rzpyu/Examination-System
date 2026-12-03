package com.exam.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.exam.common.BizException;
import com.exam.common.PageResult;
import com.exam.dto.StudentImportRow;
import com.exam.dto.StudentSaveRequest;
import com.exam.dto.UserSaveRequest;
import com.exam.entity.Student;
import com.exam.entity.SysUser;
import com.exam.mapper.StudentMapper;
import com.exam.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import lombok.Data;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
/** 管理账号与学生档案。新建及导入账户均使用显式指定的密码。 */
public class AccountService {
    private final SysUserMapper userMapper;
    private final StudentMapper studentMapper;
    private final AvatarService avatarService;
    private final BatchDeleteService batchDeleteService;
    private final PasswordEncoder passwordEncoder;
    private final SchoolClassService schoolClassService;
    private final ClassOwnershipService ownership;
    private final AccountRetirementService retirement;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    public PageResult<SysUser> pageUsers(long page, long size, String keyword, String role, Long classId) {
        LambdaQueryWrapper<SysUser> w = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            w.and(q -> q.like(SysUser::getUsername, keyword).or().like(SysUser::getRealName, keyword));
        }
        if (StringUtils.hasText(role)) {
            w.eq(SysUser::getRole, role);
        }
        if(classId!=null) {
            List<Long> userIds=studentMapper.selectList(new LambdaQueryWrapper<Student>().eq(Student::getClassId,classId)).stream().map(Student::getUserId).collect(java.util.stream.Collectors.toList());
            if(userIds.isEmpty()) return PageResult.of(0L,new ArrayList<>());
            w.in(SysUser::getId,userIds);
        }
        w.orderByDesc(SysUser::getId);
        Page<SysUser> p = userMapper.selectPage(new Page<>(page, size), w);
        java.util.Set<Long> retiredIds=retiredIds(p.getRecords().stream().map(SysUser::getId).collect(java.util.stream.Collectors.toList()));
        java.util.Set<Long> deletedIds=deletedIds(p.getRecords().stream().map(SysUser::getId).collect(java.util.stream.Collectors.toList()));
        java.util.Map<Long,Student> profiles=p.getRecords().isEmpty()?java.util.Collections.emptyMap():studentMapper.selectList(new LambdaQueryWrapper<Student>().in(Student::getUserId,p.getRecords().stream().map(SysUser::getId).collect(java.util.stream.Collectors.toList()))).stream().collect(java.util.stream.Collectors.toMap(Student::getUserId,x->x,(a,b)->a));
        p.getRecords().forEach(u -> {
            u.setPassword(null);u.setRetired(retiredIds.contains(u.getId()));u.setDeleted(deletedIds.contains(u.getId()));
            if("STUDENT".equals(u.getRole())) {
                Student s=profiles.get(u.getId());
                if(s!=null) { u.setClassId(s.getClassId()); u.setClassName(s.getClassName()); u.setStudentNo(s.getStudentNo()); u.setPhone(s.getPhone()); }
            }
        });
        return PageResult.of(p.getTotal(), p.getRecords());
    }

    @Transactional
    public void saveUser(UserSaveRequest req) {
        retirement.requireNotRetired(req.getId());
        SysUser user = req.getId() == null ? new SysUser() : userMapper.selectById(req.getId());
        if (user == null) {
            throw new BizException("用户不存在");
        }
        if(!"ADMIN".equals(req.getRole()) && !"TEACHER".equals(req.getRole()) && !"STUDENT".equals(req.getRole())) throw new BizException("角色无效");
        if(req.getId()==null && "STUDENT".equals(req.getRole())) throw new BizException("请通过学生管理或注册创建考生账户");
        if(req.getId()!=null && ("STUDENT".equals(user.getRole()) != "STUDENT".equals(req.getRole()))) throw new BizException("学生角色不能与教师管理员角色互相转换");
        validateAccount(req.getUsername(),req.getRealName(),req.getPassword(),req.getId()==null);
        if(req.getStatus()!=null && req.getStatus()!=0 && req.getStatus()!=1) throw new BizException("账号状态无效");
        if(req.getId()!=null && req.getId().equals(com.exam.security.SecurityUtils.requireUser().getUserId()) && (!"ADMIN".equals(req.getRole()) || Integer.valueOf(0).equals(req.getStatus()))) throw new BizException("不能停用或降级当前管理员账户");
        if(userMapper.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername,req.getUsername()).ne(req.getId()!=null,SysUser::getId,req.getId()))>0) throw new BizException("用户名已存在");
        if (req.getId() == null) {
            if (userMapper.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, req.getUsername())) > 0) {
                throw new BizException("用户名已存在");
            }
            user.setCreatedAt(LocalDateTime.now());
        }
        user.setUsername(req.getUsername());
        user.setRealName(req.getRealName());
        user.setRole(req.getRole());
        user.setStatus(req.getStatus() == null ? 1 : req.getStatus());
        if (StringUtils.hasText(req.getPassword())) {
            user.setPassword(passwordEncoder.encode(req.getPassword()));
        }
        user.setUpdatedAt(LocalDateTime.now());
        if (req.getId() == null) {
            userMapper.insert(user);
        } else {
            userMapper.updateById(user);
            if("STUDENT".equals(user.getRole())) {
                Student student=studentMapper.selectOne(new LambdaQueryWrapper<Student>().eq(Student::getUserId,user.getId()));
                if(student!=null) { student.setStatus(user.getStatus()); student.setName(user.getRealName()); student.setUpdatedAt(LocalDateTime.now()); studentMapper.updateById(student); }
            }
        }
    }

    public PageResult<Student> pageStudents(long page, long size, String keyword, String className, Long classId) {
        LambdaQueryWrapper<Student> w = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) {
            w.and(q -> q.like(Student::getName, keyword).or().like(Student::getStudentNo, keyword));
        }
        if (StringUtils.hasText(className)) {
            w.eq(Student::getClassName, className);
        }
        if(classId!=null) w.eq(Student::getClassId,classId);
        w.orderByDesc(Student::getId);
        Page<Student> p = studentMapper.selectPage(new Page<>(page, size), w);
        java.util.Set<Long> retired=retiredIds(p.getRecords().stream().map(Student::getUserId).collect(java.util.stream.Collectors.toList()));
        java.util.Set<Long> deleted=deletedIds(p.getRecords().stream().map(Student::getUserId).collect(java.util.stream.Collectors.toList()));
        p.getRecords().forEach(s->{s.setRetired(retired.contains(s.getUserId()));s.setDeleted(deleted.contains(s.getUserId()));});
        return PageResult.of(p.getTotal(), p.getRecords());
    }

    private java.util.Set<Long> retiredIds(List<Long> ids) {
        if(ids.isEmpty())return java.util.Collections.emptySet();
        return new java.util.HashSet<>(jdbc.queryForList("SELECT user_id FROM account_retirement WHERE user_id IN ("+String.join(",",java.util.Collections.nCopies(ids.size(),"?"))+")",Long.class,ids.toArray()));
    }
    private java.util.Set<Long> deletedIds(List<Long> ids) {
        if(ids.isEmpty())return java.util.Collections.emptySet();
        return new java.util.HashSet<>(jdbc.queryForList("SELECT user_id FROM account_retirement WHERE removal_type='DELETED' AND user_id IN ("+String.join(",",java.util.Collections.nCopies(ids.size(),"?"))+")",Long.class,ids.toArray()));
    }
    public List<Student> listStudents() {
        return studentMapper.selectList(new LambdaQueryWrapper<Student>().eq(Student::getStatus, 1).orderByAsc(Student::getStudentNo));
    }

    @Transactional
    public void saveStudent(StudentSaveRequest req) {
        validateAccount(req.getStudentNo(),req.getName(),req.getPassword(),req.getId()==null);
        com.exam.entity.SchoolClass schoolClass=schoolClassService.requireActive(req.getClassId());
        ownership.requireClass(req.getClassId());
        if(req.getId()!=null)ownership.requireStudent(req.getId());
        SchoolClassService.validatePhone(req.getPhone());
        req.setClassName(schoolClass.getClassName());
        if(studentMapper.selectCount(new LambdaQueryWrapper<Student>().eq(Student::getStudentNo,req.getStudentNo()).ne(req.getId()!=null,Student::getId,req.getId()))>0) throw new BizException("学号已存在");
        LocalDateTime now = LocalDateTime.now();
        if (req.getId() == null) {
            if (studentMapper.selectCount(new LambdaQueryWrapper<Student>().eq(Student::getStudentNo, req.getStudentNo())) > 0) {
                throw new BizException("学号已存在");
            }
            if (userMapper.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, req.getStudentNo())) > 0) {
                throw new BizException("学号已被用作登录名");
            }
            SysUser user = new SysUser();
            user.setUsername(req.getStudentNo());
            user.setPassword(passwordEncoder.encode(req.getPassword()));
            user.setRealName(req.getName());
            user.setRole("STUDENT");
            user.setStatus(1);
            user.setCreatedAt(now);
            user.setUpdatedAt(now);
            userMapper.insert(user);
            Student student = new Student();
            fillStudent(student, req);
            student.setUserId(user.getId());
            student.setStatus(1);
            student.setCreatedAt(now);
            student.setUpdatedAt(now);
            studentMapper.insert(student);
        } else {
            Student student = studentMapper.selectById(req.getId());
            if (student == null) {
                throw new BizException("学生不存在");
            }
            retirement.requireNotRetired(student.getUserId());
            fillStudent(student, req);
            student.setUpdatedAt(now);
            studentMapper.updateById(student);
            SysUser user = userMapper.selectById(student.getUserId());
            if (user != null) {
                if(!req.getStudentNo().equals(user.getUsername()) && userMapper.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername,req.getStudentNo()).ne(SysUser::getId,user.getId()))>0) throw new BizException("学号已被用作登录名");
                user.setUsername(req.getStudentNo());
                user.setRealName(req.getName());
                if (StringUtils.hasText(req.getPassword())) {
                    user.setPassword(passwordEncoder.encode(req.getPassword()));
                }
                user.setUpdatedAt(now);
                userMapper.updateById(user);
            }
        }
    }

    @Transactional
    public ImportResult importStudents(List<StudentImportRow> rows) {
        ImportResult result = new ImportResult();
        Set<String> seen = new HashSet<>();
        for (StudentImportRow row : rows) {
            result.total++;
            int rowNo = row.getExcelRowNo() == null ? result.total + 1 : row.getExcelRowNo();
            String studentNo = row.getStudentNo() == null ? "" : row.getStudentNo().trim();
            String name = row.getName() == null ? "" : row.getName().trim();
            if (!StringUtils.hasText(studentNo) || !StringUtils.hasText(name)) {
                result.skip(rowNo, "学号和姓名不能为空");
                continue;
            }
            if (seen.contains(studentNo) || studentMapper.selectCount(new LambdaQueryWrapper<Student>().eq(Student::getStudentNo, studentNo)) > 0) {
                result.skip(rowNo, "学号已存在或在文件中重复：" + studentNo);
                continue;
            }
            StudentSaveRequest req = new StudentSaveRequest();
            req.setStudentNo(studentNo);
            req.setName(name);
            req.setDepartment(row.getDepartment());
            req.setClassName(row.getClassName());
            req.setPhone(row.getPhone());
            req.setEmail(row.getEmail());
            String password = row.getPassword();
            if (row.isPasswordFormula()) { result.skip(rowNo,"初始密码请直接填写文本，不支持公式"); continue; }
            if (!StringUtils.hasText(password)) { result.skip(rowNo,"初始密码不能为空，请填写后重新导入"); continue; }
            if (password.length()<8 || password.length()>72 || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72) {
                result.skip(rowNo,"初始密码须为8至72位，UTF-8编码不超过72字节"); continue;
            }
            req.setPassword(password);
            try {
                req.setClassId(schoolClassService.byName(row.getClassName()).getId());
                saveStudent(req);
                seen.add(studentNo);
                result.success++;
            } catch (BizException e) {
                result.skip(rowNo, e.getMessage());
            }
        }
        return result;
    }

    @Transactional
    public void deleteStudent(Long id) {
        com.exam.dto.BatchDeleteRequest req=new com.exam.dto.BatchDeleteRequest();
        req.setIds(java.util.Collections.singletonList(id));
        batchDeleteService.delete("students",req);
    }

    private void fillStudent(Student student, StudentSaveRequest req) {
        student.setStudentNo(req.getStudentNo());
        student.setName(req.getName());
        student.setDepartment(req.getDepartment());
        student.setClassName(req.getClassName());
        student.setClassId(req.getClassId());
        student.setPhone(req.getPhone());
        student.setEmail(req.getEmail());
    }

    private final com.exam.mapper.ExamRecordMapper recordMapper;
    private final com.exam.mapper.ExamStudentMapper examStudentMapper;

    private void validateAccount(String username,String name,String password,boolean creating) {
        if(username==null || !username.matches("[A-Za-z0-9_.-]{3,50}")) throw new BizException("登录名或学号须为3至50位字母数字或_.-");
        if(!StringUtils.hasText(name) || name.length()>50) throw new BizException("姓名须为1至50字");
        if((creating || StringUtils.hasText(password)) && (password==null || password.length()<8 || password.length()>72)) throw new BizException("密码长度须为8至72位");
    }

    @Data
    public static class ImportResult {
        private int total;
        private int success;
        private int skipped;
        private List<RowError> errors = new ArrayList<>();

        void skip(int rowNo, String message) {
            skipped++;
            RowError error = new RowError();
            error.setRowNo(rowNo);
            error.setMessage(message);
            errors.add(error);
        }
    }

    @Data
    public static class RowError {
        private int rowNo;
        private String message;
    }
}
