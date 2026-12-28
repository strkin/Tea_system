package com.tearoom.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tearoom.common.LoginUser;
import com.tearoom.entity.OperationLog;
import com.tearoom.mapper.OperationLogMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class OperationLogService {
    private final OperationLogMapper mapper;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void log(LoginUser user, String operationType, String targetType, Object targetId, String detail) {
        try {
            OperationLog l = new OperationLog();
            l.setOperatorId(user == null ? 0L : user.id());
            l.setOperatorRole(user == null ? "SYSTEM" : user.role());
            l.setOperationType(operationType);
            l.setTargetType(targetType);
            l.setTargetId(targetId == null ? null : String.valueOf(targetId));
            l.setDetail(detail == null ? null : detail.length() > 900 ? detail.substring(0, 900) : detail);
            l.setCreatedAt(LocalDateTime.now());
            mapper.insert(l);
        } catch (Exception e) {
            log.warn("写入操作日志失败：{}", e.getMessage());
        }
    }

    public List<OperationLog> list(int limit) {
        int n = Math.min(Math.max(limit, 1), 200);
        return mapper.selectList(new LambdaQueryWrapper<OperationLog>().orderByDesc(OperationLog::getId).last("limit " + n));
    }
}
