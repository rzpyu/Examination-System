package com.exam.dto;

import com.exam.common.BizException;
import lombok.Data;
import java.util.*;

@Data
public class BatchDeleteRequest {
    private List<Long> ids;

    public List<Long> checkedIds() {
        if (ids == null || ids.isEmpty() || ids.size() > 200)
            throw new BizException("请选择1至200条记录");
        if (ids.stream().anyMatch(id -> id == null || id <= 0))
            throw new BizException("记录编号无效");
        return new ArrayList<>(new TreeSet<>(ids));
    }
}
