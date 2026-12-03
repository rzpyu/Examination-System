package com.exam.service;

import com.exam.common.BizException;
import com.exam.security.SecurityUtils;
import com.exam.util.QuestionExtras;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;

/** Immutable image bytes in MySQL: DB backups and historical answer snapshots retain images. */
@Service @RequiredArgsConstructor
public class QuestionMediaService {
    public static final int MAX_BYTES=5*1024*1024;
    private final JdbcTemplate jdbc;
    @Transactional public Map<String,Object> upload(MultipartFile file) {
        if(file==null || file.isEmpty() || file.getSize()>MAX_BYTES)throw new BizException("请选择非空且不超过5MB的图片");
        String name=Optional.ofNullable(file.getOriginalFilename()).orElse("").toLowerCase(Locale.ROOT);
        String mime=Optional.ofNullable(file.getContentType()).orElse("").toLowerCase(Locale.ROOT);
        String format;
        if((name.endsWith(".jpg") || name.endsWith(".jpeg")) && "image/jpeg".equals(mime))format="JPEG";
        else if(name.endsWith(".png") && "image/png".equals(mime))format="PNG";
        else throw new BizException("只支持PNG、JPG/JPEG，文件扩展名与格式须一致");
        byte[] clean;int width,height;
        try(InputStream source=file.getInputStream(); ImageInputStream input=ImageIO.createImageInputStream(source)) {
            Iterator<ImageReader> readers=ImageIO.getImageReaders(input);
            if(!readers.hasNext())throw new BizException("图片内容无效或损坏");
            ImageReader reader=readers.next();
            try {
                reader.setInput(input,true,true);
                if(!format.equalsIgnoreCase(reader.getFormatName()))throw new BizException("图片实际格式与声明不一致");
                width=reader.getWidth(0);height=reader.getHeight(0);
                if(width<1 || height<1 || width>4096 || height>4096 || (long)width*height>12000000)throw new BizException("图片边长最多4096像素，总像素不超过1200万");
                BufferedImage decoded=reader.read(0);ByteArrayOutputStream output=new ByteArrayOutputStream();
                if(!ImageIO.write(decoded,format,output))throw new BizException("图片无法转换，请重新导入");
                clean=output.toByteArray();if(clean.length>MAX_BYTES)throw new BizException("转换后的图片超过5MB，请压缩后导入");
            } finally {reader.dispose();}
        } catch(BizException e){throw e;} catch(IOException | RuntimeException e){throw new BizException("图片读取失败或内容损坏");}
        String id=UUID.randomUUID().toString();
        jdbc.update("INSERT INTO question_media(id,created_by,content_type,byte_size,width,height,photo) VALUES (?,?,?,?,?,?,?)",id,SecurityUtils.requireUser().getUserId(),mime,clean.length,width,height,clean);
        Map<String,Object> result=new LinkedHashMap<>();result.put("id",id);result.put("contentType",mime);result.put("size",clean.length);result.put("width",width);result.put("height",height);result.put("status","READY");return result;
    }
    public void validate(List<String> ids, Set<String> existing) {
        if(ids==null)return;
        if(ids.size()>5 || new HashSet<>(ids).size()!=ids.size())throw new BizException("每处最多5张图片，不能重复");
        for(String id:ids) {
            if(!validId(id))throw new BizException("图片编号无效");
            List<Long> owners=jdbc.queryForList("SELECT created_by FROM question_media WHERE id=?",Long.class,id);
            if(owners.isEmpty())throw new BizException("图片尚未导入成功或已不存在，请重新导入");
            if(!SecurityUtils.isAdmin() && !owners.get(0).equals(SecurityUtils.requireUser().getUserId()) && !existing.contains(id))throw new BizException(403,"不能关联无权使用的图片");
        }
    }
    public boolean own(String id) {return validId(id) && jdbc.queryForObject("SELECT COUNT(*) FROM question_media WHERE id=? AND created_by=?",Long.class,id,SecurityUtils.requireUser().getUserId())>0;}
    public ResponseEntity<byte[]> read(String id) {
        byte[] bytes=bytes(id);String mime=jdbc.queryForObject("SELECT content_type FROM question_media WHERE id=?",String.class,id);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(mime)).contentLength(bytes.length).cacheControl(CacheControl.noStore()).header("X-Content-Type-Options","nosniff").body(bytes);
    }
    public byte[] bytes(String id) {
        if(!validId(id))throw new BizException(404,"图片不存在");
        List<byte[]> found=jdbc.query("SELECT photo FROM question_media WHERE id=?",(rs,n)->rs.getBytes(1),id);
        if(found.isEmpty())throw new BizException(404,"图片不存在");return found.get(0);
    }
    public static boolean validId(String id) {return id!=null && id.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");}
    public static boolean contains(String json,String id) {return QuestionExtras.ids(json).contains(id);}
}
