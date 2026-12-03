package com.exam.dto;

import com.exam.common.BizException;
import lombok.Data;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

@Data
public class UserBatchStatusRequest {
    private List<Long> ids;
    private Integer status;

    public List<Long> checkedIds() {
        if (status == null || (status != 0 && status != 1)) throw new BizException("账号状态必须为启用或停用");
        if (ids == null || ids.isEmpty() || ids.size() > 200) throw new BizException("请选择1至200个账号");
        if (ids.stream().anyMatch(id -> id == null || id <= 0)) throw new BizException("账号编号无效");
        return new ArrayList<>(new TreeSet<>(ids));
    }
}
