package com.exam.service;

import com.exam.dto.*;
import com.exam.security.*;
import com.fasterxml.jackson.databind.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.core.AuthenticationException;
import org.springframework.test.web.servlet.MockMvc;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:name_login;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","exam.jwt-secret=name-login-test-secret-at-least-32-bytes-long","exam.bootstrap-admin-password=integration-admin-password","exam.demo-data=false","exam.timeout-scan-ms=600000","exam.away-scan-ms=600000","spring.profiles.active=h2"})
@AutoConfigureMockMvc
class NameLoginIntegrationTest {
    @Autowired JdbcTemplate db; @Autowired AuthService auth; @Autowired PasswordEncoder encoder;
    @Autowired MockMvc http; @Autowired ObjectMapper json; @Autowired JwtUtil jwt;
    String tag,name,teacherName,no,password="000NamePass1",hash;long uid,sid,tid,cid;
    long row(String table,String columns,Object...values){org.springframework.jdbc.support.GeneratedKeyHolder k=new org.springframework.jdbc.support.GeneratedKeyHolder();db.update(c->{java.sql.PreparedStatement p=c.prepareStatement("INSERT INTO "+table+" ("+columns+") VALUES ("+String.join(",",Collections.nCopies(values.length,"?"))+")",new String[]{"id"});for(int i=0;i<values.length;i++)p.setObject(i+1,values[i]);return p;},k);return k.getKey().longValue();}
    @BeforeEach void seed(){tag="alias"+UUID.randomUUID().toString().substring(0,8);name=tag+"学生";teacherName=tag+"教师";no="00"+tag;hash=encoder.encode(password);cid=row("school_class","class_name",tag);uid=row("sys_user","username,password,real_name,role,status",tag+"s",hash,name,"STUDENT",1);sid=row("student","user_id,student_no,name,class_id,phone,status",uid,no,name,cid,"13800000001",1);tid=row("sys_user","username,password,real_name,role,status",tag+"t",hash,teacherName,"TEACHER",1);}
    @AfterEach void clear(){SecurityContextHolder.clearContext();}
    LoginVO login(String id,String pw){LoginRequest r=new LoginRequest();r.setUsername(id);r.setPassword(pw);return auth.login(r);}
    JsonNode postLogin(String id,String pw,int status)throws Exception{return json.readTree(http.perform(post("/api/auth/login").contentType("application/json").content(json.writeValueAsBytes(Map.of("username",id,"password",pw)))).andExpect(status().is(status)).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));}
    void same(LoginVO user,long id,String role){assertEquals(id,user.getUserId());assertEquals(role,user.getRole());assertEquals(user.getUsername(),jwt.parse(user.getToken()).getSubject());}

    @Test void studentNameNumberAndOriginalUsernameKeepCanonicalIdentityAndWorkingJwt()throws Exception{
        for(String input:Arrays.asList(name,no,tag+"s")){LoginVO v=login(input,password);same(v,uid,"STUDENT");assertEquals(sid,v.getStudentId());assertEquals(no,v.getStudentNo());assertEquals(tag+"s",v.getUsername());http.perform(get("/api/auth/me").header("Authorization","Bearer "+v.getToken())).andExpect(status().isOk());}
    }
    @Test void teacherNameAndUsernameBothAuthenticateOriginalTeacher(){
        for(String input:Arrays.asList(teacherName,tag+"t")){LoginVO v=login(input,password);same(v,tid,"TEACHER");assertNull(v.getStudentId());assertEquals(tag+"t",v.getUsername());}
    }
    @Test void duplicateStudentsInDifferentClassesRequireNumberEvenWithDifferentPasswords()throws Exception{
        long c2=row("school_class","class_name",tag+"other"),u2=row("sys_user","username,password,real_name,role,status",tag+"s2",encoder.encode("OtherPassword"),name,"STUDENT",1);row("student","user_id,student_no,name,class_id,phone,status",u2,no+"2",name,c2,"13800000002",1);
        for(String pw:Arrays.asList(password,"OtherPassword")){JsonNode result=postLogin(name,pw,401);assertTrue(result.path("message").asText().contains("多个可登录账号"));assertTrue(result.path("data").isNull()||result.path("data").isMissingNode());}
        same(login(no,password),uid,"STUDENT");same(login(no+"2","OtherPassword"),u2,"STUDENT");
    }
    @Test void duplicateTeachersAndCrossRoleNamesNeverSelectAnArbitraryAccount()throws Exception{
        long other=row("sys_user","username,password,real_name,role,status",tag+"t2",hash,teacherName,"TEACHER",1);assertTrue(postLogin(teacherName,password,401).path("message").asText().contains("学号或用户名"));same(login(tag+"t2",password),other,"TEACHER");db.update("UPDATE sys_user SET status=0 WHERE id=?",other);same(login(teacherName,password),tid,"TEACHER");db.update("UPDATE student SET name=? WHERE id=?",teacherName,sid);postLogin(teacherName,password,401);same(login(tag+"t",password),tid,"TEACHER");same(login(no,password),uid,"STUDENT");
    }
    @Test void userAndStudentDisabledStatusIsEnforcedForEveryAlias(){
        db.update("UPDATE student SET status=0 WHERE id=?",sid);for(String input:Arrays.asList(name,no,tag+"s"))assertThrows(AuthenticationException.class,()->login(input,password));db.update("UPDATE student SET status=1 WHERE id=?",sid);db.update("UPDATE sys_user SET status=0 WHERE id IN (?,?)",uid,tid);for(String input:Arrays.asList(name,no,teacherName,tag+"t"))assertThrows(AuthenticationException.class,()->login(input,password));
    }
    @Test void deletedAndRetiredMarkersCannotBeBypassedByNameEvenIfStatusReenabled(){
        db.update("INSERT INTO account_retirement(user_id,original_username,removal_type,retired_by) VALUES (?,?,'DELETED',1),(?,?,'RETIRED',1)",uid,tag+"s",tid,tag+"t");for(String input:Arrays.asList(name,no,tag+"s",teacherName,tag+"t"))assertThrows(AuthenticationException.class,()->login(input,password));
    }
    @Test void renamedProfilesUseCurrentNameAndNeverCreateAnotherAccount(){
        long before=db.queryForObject("SELECT COUNT(*) FROM sys_user",Long.class);db.update("UPDATE student SET name=? WHERE id=?",name+"新",sid);same(login(name+"新",password),uid,"STUDENT");assertThrows(AuthenticationException.class,()->login(name,password));db.update("UPDATE sys_user SET real_name=? WHERE id=?",teacherName+"新",tid);same(login(teacherName+"新",password),tid,"TEACHER");assertThrows(AuthenticationException.class,()->login(teacherName,password));assertEquals(before,db.queryForObject("SELECT COUNT(*) FROM sys_user",Long.class));
    }
    @Test void administratorStillUsesUsernameAndCannotBeReachedThroughDisplayName(){
        same(login("admin","integration-admin-password"),1,"ADMIN");String adminName=db.queryForObject("SELECT real_name FROM sys_user WHERE id=1",String.class);assertThrows(AuthenticationException.class,()->login(adminName,"integration-admin-password"));
    }
    @Test void exactLoginIdentifierTakesPriorityAndWrongPasswordNeverFallsBackToName(){
        String identifier=tag+"collision";db.update("UPDATE student SET name=? WHERE id=?",identifier,sid);long other=row("sys_user","username,password,real_name,role,status",identifier,encoder.encode("DistinctPass"),"Teacher","TEACHER",1);assertThrows(AuthenticationException.class,()->login(identifier,password));same(login(identifier,"DistinctPass"),other,"TEACHER");same(login(no,password),uid,"STUDENT");
    }
    @Test void nameNumberAndUsernameShareOneAccountRateLimit()throws Exception{
        for(int i=0;i<10;i++)postLogin(Arrays.asList(name,no,tag+"s").get(i%3),"wrong-password",401);postLogin(name,password,429);postLogin(no,password,429);postLogin(tag+"s",password,429);
    }
    @Test void successfulNameLoginResetsCanonicalBucketAndAuditsOriginalIdentity()throws Exception{
        postLogin(no,"wrong-password",401);JsonNode result=postLogin(name,password,200);assertEquals(tag+"s",result.path("data").path("username").asText());String bucket="account:"+TokenRevocationService.hash((tag+"s").toLowerCase(Locale.ROOT));assertEquals(0,db.queryForObject("SELECT attempts FROM auth_rate_bucket WHERE bucket_key=?",Integer.class,bucket));assertEquals(tag+"s",db.queryForObject("SELECT username FROM sys_oper_log WHERE user_id=? AND operation='登录成功' ORDER BY id DESC LIMIT 1",String.class,uid));
    }
    @Test void trimIdentifierButKeepExactPasswordAndRejectUnknownOrInjectionInputs()throws Exception{
        String spaced=" 000Password ";db.update("UPDATE sys_user SET password=? WHERE id=?",encoder.encode(spaced),uid);same(login("  "+name+"  ",spaced),uid,"STUDENT");assertThrows(AuthenticationException.class,()->login(name,spaced.trim()));for(String input:Arrays.asList(tag+"missing","' OR 1=1 --")){JsonNode r=postLogin(input,password,401);assertFalse(r.toString().contains(password));assertFalse(r.toString().contains("token"));}
    }
    @Test void passwordResetInvalidatesNameIssuedTokenAndNewPasswordWorksByBothAliases()throws Exception{
        LoginVO v=login(name,password);db.update("UPDATE sys_user SET password=? WHERE id=?",encoder.encode("ChangedPass1"),uid);http.perform(get("/api/auth/me").header("Authorization","Bearer "+v.getToken())).andExpect(status().isUnauthorized());assertThrows(AuthenticationException.class,()->login(name,password));same(login(name,"ChangedPass1"),uid,"STUDENT");same(login(no,"ChangedPass1"),uid,"STUDENT");
    }
}
