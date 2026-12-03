package com.exam.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.exam.entity.Exam;
import org.apache.ibatis.annotations.Mapper;

@Mapper
/** 考试任务表。 */
public interface ExamMapper extends BaseMapper<Exam> {
    @org.apache.ibatis.annotations.Select("SELECT * FROM exam WHERE id = #{id} FOR UPDATE")
    Exam selectForUpdate(@org.apache.ibatis.annotations.Param("id") Long id);
}
