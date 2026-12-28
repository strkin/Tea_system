package com.tearoom.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tearoom.common.BizException;
import com.tearoom.common.LoginUser;
import com.tearoom.entity.SysConfig;
import com.tearoom.mapper.SysConfigMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 业务规则配置（对应论文中的“规则可配置化”思路）：
 * 待支付超时、退改档位、提醒提前量、迟到保留与爽约限制均由后台配置，改后立即生效。
 */
@Service
@RequiredArgsConstructor
public class SysConfigService {
    private final SysConfigMapper configMapper;
    private final OperationLogService logService;

    /** 代码兜底默认值，即使表里缺行也能运行 */
    private static final Map<String, Integer> DEFAULTS = new LinkedHashMap<>();
    static {
        DEFAULTS.put("unpaid_timeout_minutes", 15);
        DEFAULTS.put("cancel_free_hours", 4);
        DEFAULTS.put("cancel_half_hours", 2);
        DEFAULTS.put("cancel_half_ratio", 50);
        DEFAULTS.put("start_remind_minutes", 30);
        DEFAULTS.put("release_remind_minutes", 15);
        DEFAULTS.put("noshow_grace_minutes", 30);
        DEFAULTS.put("noshow_limit", 3);
        DEFAULTS.put("noshow_block_days", 7);
    }

    public List<SysConfig> list() {
        return configMapper.selectList(new LambdaQueryWrapper<SysConfig>().orderByAsc(SysConfig::getSortNo));
    }

    public int intVal(String key, int fallback) {
        SysConfig c = configMapper.selectOne(new LambdaQueryWrapper<SysConfig>().eq(SysConfig::getCfgKey, key).last("limit 1"));
        if (c != null) {
            try { return Integer.parseInt(c.getCfgValue().trim()); } catch (Exception ignored) { }
        }
        return fallback;
    }

    public int intVal(String key) {
        Integer def = DEFAULTS.get(key);
        return intVal(key, def == null ? 0 : def);
    }

    @Transactional
    public List<SysConfig> update(Map<String, Object> body, LoginUser user) {
        if (body == null || body.isEmpty()) throw new BizException("没有需要保存的配置");
        List<SysConfig> rows = list();
        Map<String, SysConfig> byKey = new LinkedHashMap<>();
        for (SysConfig c : rows) byKey.put(c.getCfgKey(), c);

        Map<String, Integer> parsed = new LinkedHashMap<>();
        Map<String, Integer> olds = new LinkedHashMap<>();
        StringBuilder detail = new StringBuilder();
        for (Map.Entry<String, Object> e : body.entrySet()) {
            SysConfig cfg = byKey.get(e.getKey());
            if (cfg == null) continue;
            int val;
            try {
                val = Integer.parseInt(String.valueOf(e.getValue()).trim());
            } catch (Exception ex) {
                throw new BizException("「" + cfg.getCfgName() + "」需为整数");
            }
            int min = cfg.getMinValue() == null ? Integer.MIN_VALUE : cfg.getMinValue();
            int max = cfg.getMaxValue() == null ? Integer.MAX_VALUE : cfg.getMaxValue();
            if (val < min || val > max) {
                throw new BizException("「" + cfg.getCfgName() + "」需在 " + min + " ~ " + max + " 之间");
            }
            parsed.put(cfg.getCfgKey(), val);
            try { olds.put(cfg.getCfgKey(), Integer.parseInt(cfg.getCfgValue().trim())); } catch (Exception ignored) { olds.put(cfg.getCfgKey(), null); }
        }
        if (parsed.isEmpty()) throw new BizException("没有有效的配置项");

        Map<String, Integer> merged = new LinkedHashMap<>();
        for (SysConfig c : rows) {
            Integer old = olds.get(c.getCfgKey());
            merged.put(c.getCfgKey(), parsed.containsKey(c.getCfgKey()) ? parsed.get(c.getCfgKey()) : (old == null ? null : old));
        }
        Integer freeH = merged.get("cancel_free_hours");
        Integer halfH = merged.get("cancel_half_hours");
        if (freeH != null && halfH != null && freeH <= halfH) {
            throw new BizException("全额退款提前时长必须大于半额退款提前时长");
        }

        for (Map.Entry<String, Integer> e : parsed.entrySet()) {
            SysConfig cfg = byKey.get(e.getKey());
            Integer old = olds.get(e.getKey());
            if (old != null && old.equals(e.getValue())) continue;
            String oldText = old == null ? cfg.getCfgValue() : String.valueOf(old);
            cfg.setCfgValue(String.valueOf(e.getValue()));
            configMapper.updateById(cfg);
            detail.append(cfg.getCfgName()).append("：").append(oldText).append(" → ").append(e.getValue()).append("；");
        }
        if (detail.length() > 0) {
            logService.log(user, "CONFIG_UPDATE", "SYS_CONFIG", null, "修改运营规则：" + detail);
        }
        return list();
    }
}
