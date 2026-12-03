package com.exam.service;

import com.exam.entity.SysOperLog;
import com.exam.mapper.SysOperLogMapper;
import com.exam.security.LoginUser;
import com.exam.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
/** 写入操作日志，例如发布考试、完成阅卷。 */
public class OperLogService {
    private final SysOperLogMapper logMapper;
    private final com.exam.security.ClientIpResolver clientIp;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    public void log(String operation, String detail) {
        LoginUser user = SecurityUtils.current();
        logAs(user==null?null:user.getUserId(),user==null?null:user.getUsername(),operation,detail);
    }

    public void logAs(Long userId,String username,String operation,String detail){
        SysOperLog row = new SysOperLog();
        row.setUserId(userId);
        row.setUsername(username);
        row.setClientIp(clientIp.current());
        row.setOperation(operation);
        row.setDetail(detail);
        row.setCreatedAt(LocalDateTime.now());
        logMapper.insert(row);
    }

    /** Input rows are user ID, username, operation, detail; keep the existing bounded batch insert. */
    public void logBatch(java.util.List<Object[]> rows){
        String ip=clientIp.current();java.util.List<Object[]> values=new java.util.ArrayList<>();
        for(Object[] row:rows){if(row.length!=4)throw new IllegalArgumentException("Invalid audit row");values.add(new Object[]{row[0],row[1],row[2],row[3],ip});}
        if(!values.isEmpty())jdbc.batchUpdate("INSERT INTO sys_oper_log(user_id,username,operation,detail,client_ip) VALUES (?,?,?,?,?)",values);
    }
}
