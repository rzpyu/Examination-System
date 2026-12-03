package com.exam.security;

import com.exam.common.BizException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import java.time.*;
import java.util.*;

/** Database-backed reservations share limits across replicas, without storing account/IP in bucket keys. */
@Service
public class LoginRateLimiter {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    @Value("${exam.login-account-limit:10}") private int accountLimit;
    @Value("${exam.login-ip-limit:600}") private int ipLimit;
    @Value("${exam.login-window-seconds:600}") private int windowSeconds;
    public LoginRateLimiter(JdbcTemplate jdbc,PlatformTransactionManager manager) {this.jdbc=jdbc;this.tx=new TransactionTemplate(manager);}
    public static class Limited extends BizException {
        private final int seconds;
        public Limited(int seconds){super(429,"登录尝试过于频繁，请在"+seconds+"秒后重试");this.seconds=seconds;}
        public int getSeconds(){return seconds;}
    }
    private String account(String username){return "account:"+TokenRevocationService.hash(username.trim().toLowerCase(Locale.ROOT));}
    public void acquire(String username,String ip) {
        List<String> keys=Arrays.asList(account(username),"ip:"+TokenRevocationService.hash(ip));
        // Insert race is harmless; each bucket is then locked in a consistent order.
        for(String key:keys) try {jdbc.update("INSERT INTO auth_rate_bucket(bucket_key,attempts,window_start) VALUES (?,0,CURRENT_TIMESTAMP)",key);} catch(org.springframework.dao.DuplicateKeyException ignored){}
        Integer wait=tx.execute(status->{
            LocalDateTime now=LocalDateTime.now();int retry=0;
            for(String key:keys) {
                // getTimestamp normalizes H2 and MySQL 8's different DATETIME getObject types.
                Object[] row=jdbc.queryForObject("SELECT attempts,window_start FROM auth_rate_bucket WHERE bucket_key=? FOR UPDATE",(rs,index)->new Object[]{rs.getInt("attempts"),rs.getTimestamp("window_start").toLocalDateTime()},key);
                LocalDateTime start=(LocalDateTime)row[1];
                int attempts=(Integer)row[0],limit=key.startsWith("account:")?accountLimit:ipLimit;
                if(!now.isBefore(start.plusSeconds(windowSeconds))) {attempts=0;start=now;jdbc.update("UPDATE auth_rate_bucket SET attempts=0,window_start=? WHERE bucket_key=?",start,key);}
                if(attempts>=limit) retry=Math.max(retry,(int)Math.max(1,Duration.between(now,start.plusSeconds(windowSeconds)).getSeconds()+1));
            }
            if(retry==0)for(String key:keys)jdbc.update("UPDATE auth_rate_bucket SET attempts=attempts+1 WHERE bucket_key=?",key);
            return retry;
        });
        if(wait!=null && wait>0)throw new Limited(wait);
    }
    public int remaining(String username){Integer n=jdbc.queryForObject("SELECT attempts FROM auth_rate_bucket WHERE bucket_key=?",Integer.class,account(username));return Math.max(0,accountLimit-(n==null?0:n));}
    public void success(String username){jdbc.update("UPDATE auth_rate_bucket SET attempts=0,window_start=CURRENT_TIMESTAMP WHERE bucket_key=?",account(username));}
    @org.springframework.scheduling.annotation.Scheduled(fixedDelay=3600000)
    public void purge(){jdbc.update("DELETE FROM auth_rate_bucket WHERE window_start<?",LocalDateTime.now().minusDays(1));}
}
