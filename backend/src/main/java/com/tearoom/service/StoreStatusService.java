package com.tearoom.service;

import com.tearoom.common.BizException;
import com.tearoom.common.BusinessHours;
import com.tearoom.common.LoginUser;
import com.tearoom.entity.StoreStatus;
import com.tearoom.mapper.StoreStatusMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 店铺营业状态：店长可让整个店铺进入休息状态（暂停新预订/改约/开台），也可随时恢复营业。
 * 营业时间固定为每日 08:00–22:00（见 BusinessHours）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StoreStatusService {
    private static final long ROW_ID = 1L;
    private final StoreStatusMapper mapper;
    private final OperationLogService logService;

    public StoreStatus get() {
        StoreStatus s = mapper.selectById(ROW_ID);
        if (s == null) {
            s = new StoreStatus();
            s.setId(ROW_ID);
            s.setIsOpen(1);
            s.setUpdatedAt(LocalDateTime.now());
            try {
                mapper.insert(s);
            } catch (Exception e) {
                StoreStatus again = mapper.selectById(ROW_ID);
                if (again != null) return again;
            }
        }
        return s;
    }

    public boolean isOpen() {
        StoreStatus s = get();
        return s.getIsOpen() == null || s.getIsOpen() == 1;
    }

    /** 供订厢/改约/开台等写操作调用：休息中直接抛出业务异常 */
    public void requireOpen() {
        if (!isOpen()) {
            StoreStatus s = get();
            String reason = s.getRestReason() == null || s.getRestReason().isBlank() ? "" : "（" + s.getRestReason() + "）";
            throw new BizException("店铺当前休息中" + reason + "，暂停预订，恢复营业后再来预订吧");
        }
    }

    public Map<String, Object> publicStatus() {
        StoreStatus s = get();
        boolean open = s.getIsOpen() == null || s.getIsOpen() == 1;
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("open", open);
        res.put("resting", !open);
        res.put("reason", open ? null : s.getRestReason());
        res.put("openTime", BusinessHours.OPEN_TEXT);
        res.put("closeTime", BusinessHours.CLOSE_TEXT);
        res.put("hoursText", BusinessHours.TEXT);
        res.put("updatedAt", s.getUpdatedAt());
        res.put("updatedByName", s.getUpdatedByName());
        return res;
    }

    @Transactional
    public Map<String, Object> update(LoginUser user, boolean open, String reason) {
        if (user == null || !user.isManager()) throw new BizException(403, "仅店长可设置店铺营业/休息状态");
        StoreStatus s = get();
        boolean wasOpen = s.getIsOpen() == null || s.getIsOpen() == 1;
        s.setIsOpen(open ? 1 : 0);
        String cleanReason = reason == null ? null : reason.trim();
        if (cleanReason != null && cleanReason.isEmpty()) cleanReason = null;
        if (cleanReason != null && cleanReason.length() > 200) cleanReason = cleanReason.substring(0, 200);
        s.setRestReason(open ? null : cleanReason);
        s.setUpdatedBy(user.id());
        s.setUpdatedByName(user.name());
        s.setUpdatedAt(LocalDateTime.now());
        mapper.updateById(s);
        if (wasOpen != open) {
            logService.log(user, open ? "STORE_OPEN" : "STORE_REST", "STORE", ROW_ID,
                    open ? "恢复店铺营业" : "店铺进入休息状态（暂停新预订）" + (cleanReason == null ? "" : "，原因：" + cleanReason));
        }
        return publicStatus();
    }
}
