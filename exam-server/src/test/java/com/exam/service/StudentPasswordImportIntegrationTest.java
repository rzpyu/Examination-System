package com.exam.service;

import com.exam.dto.*;
import com.exam.security.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.apache.poi.ss.usermodel.*;
import java.io.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:password_import;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","exam.jwt-secret=student-import-secret-at-least-32-bytes-long","exam.bootstrap-admin-password=integration-admin-password","exam.demo-data=false","exam.timeout-scan-ms=600000","spring.profiles.active=h2"})
@AutoConfigureMockMvc
class StudentPasswordImportIntegrationTest {
    @Autowired AccountService accounts;
    @Autowired StudentExcelService excel;
    @Autowired AuthService auth;
    @Autowired JdbcTemplate db;
    @Autowired PasswordEncoder encoder;
    @Autowired ObjectMapper json;
    @Autowired MockMvc http;
    @Autowired JwtUtil jwt;
    String tag,klass;
    @BeforeEach void setup(){tag="imp"+UUID.randomUUID().toString().substring(0,8);klass=tag+" class";SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(new LoginUser(1L,null,"admin","unused","Admin","ADMIN",true),null,Collections.emptyList()));db.update("INSERT INTO school_class(class_name,managed_by) VALUES (?,1)",klass);}
    @AfterEach void clear(){SecurityContextHolder.clearContext();}
    StudentImportRow row(String no,String password){StudentImportRow r=new StudentImportRow();r.setExcelRowNo(2);r.setStudentNo(no);r.setName("Student");r.setClassName(klass);r.setPhone("13800000000");r.setPassword(password);return r;}
    LoginVO login(String no,String password){LoginRequest req=new LoginRequest();req.setUsername(no);req.setPassword(password);return auth.login(req);}
    @Test void importedPasswordImmediatelyLogsInAndIsOnlyStoredAsHash(){
        String password="00012345";assertEquals(1,accounts.importStudents(Collections.singletonList(row(tag,password))).getSuccess());
        String hash=db.queryForObject("SELECT password FROM sys_user WHERE username=?",String.class,tag);assertNotEquals(password,hash);assertTrue(encoder.matches(password,hash));
        assertEquals(tag,login(tag,password).getUsername());assertThrows(org.springframework.security.core.AuthenticationException.class,()->login(tag,"wrong-password"));
    }
    @Test void missingShortOverlongAndMultibyteOversizePasswordsCreateNoAccountsAndDoNotLeak() throws Exception {
        List<StudentImportRow> rows=new ArrayList<>();String[] passwords={null,"tiny","x".repeat(73),"密".repeat(25),"        "};
        for(int i=0;i<passwords.length;i++){StudentImportRow r=row(tag+i,passwords[i]);r.setExcelRowNo(i+2);rows.add(r);}
        AccountService.ImportResult result=accounts.importStudents(rows);assertEquals(0,result.getSuccess());assertEquals(5,result.getSkipped());
        assertEquals(0L,db.queryForObject("SELECT COUNT(*) FROM sys_user WHERE username LIKE ?",Long.class,tag+"%"));
        String output=json.writeValueAsString(result);assertFalse(output.contains("tiny"));assertFalse(output.contains("密".repeat(25)));assertEquals(6,result.getErrors().get(4).getRowNo());
    }
    @Test void duplicateExistingStudentNeverResetsPasswordAndFailedEarlierRowCanBeCorrected(){
        accounts.importStudents(Collections.singletonList(row(tag,"Original123")));String before=db.queryForObject("SELECT password FROM sys_user WHERE username=?",String.class,tag);
        assertEquals(1,accounts.importStudents(Collections.singletonList(row(tag,"Different123"))).getSkipped());assertEquals(before,db.queryForObject("SELECT password FROM sys_user WHERE username=?",String.class,tag));assertNotNull(login(tag,"Original123"));
        AccountService.ImportResult corrected=accounts.importStudents(Arrays.asList(row(tag+"b","bad"),row(tag+"b","Correct123")));assertEquals(1,corrected.getSuccess());assertEquals(1,corrected.getSkipped());assertNotNull(login(tag+"b","Correct123"));
    }
    @Test void exactWhitespaceAnd72BytePasswordsAreUsableWithoutNormalization(){
        for(String password:Arrays.asList("  Abc12345  ","x".repeat(72),"密".repeat(24))){String no=tag+UUID.randomUUID().toString().substring(0,4);assertEquals(1,accounts.importStudents(Collections.singletonList(row(no,password))).getSuccess());assertNotNull(login(no,password));}
    }
    @Test void formulaPasswordIsSkippedWithoutCreatingAnAccountOrReturningFormula(){
        StudentImportRow r=row(tag,"DANGEROUS_FORMULA");r.setPasswordFormula(true);AccountService.ImportResult result=accounts.importStudents(Collections.singletonList(r));assertEquals(1,result.getSkipped());assertFalse(result.getErrors().get(0).getMessage().contains("DANGEROUS"));
    }
    @Test void downloadedWorkbookMultipartImportAndStudentLoginRoundTrip() throws Exception {
        String password="00123456";ByteArrayOutputStream template=new ByteArrayOutputStream();excel.writeTemplate(template);ByteArrayOutputStream filled=new ByteArrayOutputStream();
        try(Workbook book=WorkbookFactory.create(new ByteArrayInputStream(template.toByteArray()))){Row r=book.getSheetAt(0).createRow(1);String[] values={tag,"Student","",klass,"13800000000","",password};for(int i=0;i<values.length;i++)r.createCell(i).setCellValue(values[i]);book.write(filled);}
        String admin=jwt.createToken(1L,"admin","ADMIN",db.queryForObject("SELECT password FROM sys_user WHERE id=1",String.class));SecurityContextHolder.clearContext();
        String output=http.perform(multipart("/api/students/import").file(new MockMultipartFile("file","students.xlsx","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",filled.toByteArray())).header("Authorization","Bearer "+admin)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertEquals(1,json.readTree(output).path("data").path("success").asInt());assertFalse(output.contains(password));
        http.perform(post("/api/auth/login").contentType("application/json").content(json.writeValueAsBytes(Map.of("username",tag,"password",password)))).andExpect(status().isOk());
    }
}
