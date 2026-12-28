package com.tearoom.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tearoom.common.AuthContext;
import com.tearoom.common.BizException;
import com.tearoom.common.Params;
import com.tearoom.common.Result;
import com.tearoom.entity.PackageRule;
import com.tearoom.entity.PriceRule;
import com.tearoom.entity.Room;
import com.tearoom.mapper.PackageRuleMapper;
import com.tearoom.mapper.PriceRuleMapper;
import com.tearoom.mapper.RoomMapper;
import com.tearoom.service.BillingService;
import com.tearoom.service.OperationLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class RoomController {
    private final RoomMapper roomMapper;
    private final PriceRuleMapper priceRuleMapper;
    private final PackageRuleMapper packageRuleMapper;
    private final BillingService billingService;
    private final OperationLogService logService;

    private void requireManager() {
        if (!AuthContext.get().isManager()) throw new BizException(403, "仅店长可进行该操作");
    }

    @GetMapping("/rooms")
    public Result<Object> list() {
        return Result.ok(roomMapper.selectList(new LambdaQueryWrapper<Room>().orderByAsc(Room::getSortNo)));
    }

    @PostMapping("/rooms")
    public Result<Room> add(@RequestBody Map<String, Object> body) {
        requireManager();
        if (body.get("roomNo") == null || body.get("roomName") == null) throw new BizException("请填写包厢编号与名称");
        Room r = new Room();
        r.setRoomNo(String.valueOf(body.get("roomNo")).trim());
        r.setRoomName(String.valueOf(body.get("roomName")).trim());
        r.setRoomType(body.get("roomType") == null ? "标准包" : String.valueOf(body.get("roomType")));
        r.setCapacity(Params.toInt(body.get("capacity")) == null ? 4 : Params.toInt(body.get("capacity")));
        r.setEquipment(body.get("equipment") == null ? null : String.valueOf(body.get("equipment")));
        r.setStatus(0);
        r.setSortNo(Params.toInt(body.get("sortNo")) == null ? 99 : Params.toInt(body.get("sortNo")));
        r.setRemark(body.get("remark") == null ? null : String.valueOf(body.get("remark")));
        roomMapper.insert(r);
        logService.log(AuthContext.get(), "ROOM_ADD", "ROOM", r.getId(), "新增包厢「" + r.getRoomName() + "」编号 " + r.getRoomNo());
        return Result.ok(roomMapper.selectById(r.getId()));
    }

    @PutMapping("/rooms/{id}")
    public Result<Room> update(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        requireManager();
        Room r = roomMapper.selectById(id);
        if (r == null) throw new BizException("包厢不存在");
        if (body.get("roomName") != null) r.setRoomName(String.valueOf(body.get("roomName")).trim());
        if (body.get("roomType") != null) r.setRoomType(String.valueOf(body.get("roomType")));
        if (body.get("capacity") != null) r.setCapacity(Params.toInt(body.get("capacity")));
        if (body.containsKey("equipment")) r.setEquipment(body.get("equipment") == null ? null : String.valueOf(body.get("equipment")));
        if (body.containsKey("remark")) r.setRemark(body.get("remark") == null ? null : String.valueOf(body.get("remark")));
        if (body.get("sortNo") != null) r.setSortNo(Params.toInt(body.get("sortNo")));
        roomMapper.updateById(r);
        logService.log(AuthContext.get(), "ROOM_UPDATE", "ROOM", id, "修改包厢「" + r.getRoomName() + "」信息");
        return Result.ok(roomMapper.selectById(id));
    }

    @PutMapping("/rooms/{id}/status")
    public Result<Room> setStatus(@PathVariable Long id, @RequestParam Integer status) {
        requireManager();
        if (status != 0 && status != 3) throw new BizException("仅支持设置为空闲(0)或维护中(3)");
        Room r = roomMapper.selectById(id);
        if (r == null) throw new BizException("包厢不存在");
        int old = r.getStatus() == null ? 0 : r.getStatus();
        r.setStatus(status);
        roomMapper.updateById(r);
        logService.log(AuthContext.get(), "ROOM_STATUS", "ROOM", id, "包厢「" + r.getRoomName() + "」状态 " + old + " → " + status + (status == 3 ? "（设为维护）" : "（恢复营业）"));
        return Result.ok(r);
    }

    @GetMapping("/rooms/{id}/price")
    public Result<Map<String, Object>> price(@PathVariable Long id) {
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("rules", billingService.getPriceRules(id));
        PackageRule pkg = billingService.getPackageRule(id);
        if (pkg == null) {
            pkg = new PackageRule();
            pkg.setRoomId(id);
            pkg.setPackageHours(new BigDecimal("4.0"));
            pkg.setPackagePrice(BigDecimal.ZERO);
            pkg.setStepMinutes(30);
            pkg.setStepPrice(BigDecimal.ZERO);
            pkg.setStartPrice(BigDecimal.ZERO);
            pkg.setMinSpend(BigDecimal.ZERO);
            pkg.setStatus(1);
        }
        res.put("packageRule", pkg);
        res.put("allRules", priceRuleMapper.selectList(new LambdaQueryWrapper<PriceRule>().eq(PriceRule::getRoomId, id).orderByAsc(PriceRule::getDayType, PriceRule::getStartTime)));
        return Result.ok(res);
    }

    @PostMapping("/rooms/{id}/rules")
    public Result<PriceRule> addRule(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        requireManager();
        if (roomMapper.selectById(id) == null) throw new BizException("包厢不存在");
        PriceRule r = new PriceRule();
        r.setRoomId(id);
        r.setDayType(Params.toInt(body.get("dayType")) == null ? 1 : Params.toInt(body.get("dayType")));
        r.setPeriodType(Params.toInt(body.get("periodType")) == null ? 1 : Params.toInt(body.get("periodType")));
        r.setStartTime(Params.toTime(body.get("startTime")));
        r.setEndTime(Params.toTime(body.get("endTime")));
        if (r.getStartTime() == null || r.getEndTime() == null) throw new BizException("请填写起止时间");
        r.setUnitPrice(Params.toDec(body.get("unitPrice")));
        if (r.getUnitPrice() == null || r.getUnitPrice().compareTo(BigDecimal.ZERO) < 0) throw new BizException("请填写正确的单价");
        r.setEffectiveFrom(LocalDate.now());
        r.setStatus(1);
        priceRuleMapper.insert(r);
        logService.log(AuthContext.get(), "PRICE_RULE_ADD", "PRICE_RULE", r.getId(), "包厢 " + id + " 新增分时规则：星期类型 " + r.getDayType() + "，时段 " + r.getStartTime() + "-" + r.getEndTime() + "，单价 " + r.getUnitPrice());
        return Result.ok(r);
    }

    @DeleteMapping("/price-rules/{ruleId}")
    public Result<Void> deleteRule(@PathVariable Long ruleId) {
        requireManager();
        PriceRule old = priceRuleMapper.selectById(ruleId);
        priceRuleMapper.deleteById(ruleId);
        logService.log(AuthContext.get(), "PRICE_RULE_DELETE", "PRICE_RULE", ruleId,
                old == null ? "删除分时规则" : "删除包厢 " + old.getRoomId() + " 分时规则：" + old.getStartTime() + "-" + old.getEndTime() + "，单价 " + old.getUnitPrice());
        return Result.ok();
    }

    @PutMapping("/rooms/{id}/package")
    public Result<PackageRule> savePackage(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        requireManager();
        if (roomMapper.selectById(id) == null) throw new BizException("包厢不存在");
        PackageRule p = packageRuleMapper.selectOne(new LambdaQueryWrapper<PackageRule>().eq(PackageRule::getRoomId, id).last("limit 1"));
        boolean isNew = p == null;
        if (isNew) p = new PackageRule();
        p.setRoomId(id);
        p.setPackageHours(Params.toDec(body.get("packageHours")) == null ? new BigDecimal("4.0") : Params.toDec(body.get("packageHours")));
        p.setPackagePrice(Params.toDec(body.get("packagePrice")) == null ? BigDecimal.ZERO : Params.toDec(body.get("packagePrice")));
        p.setStepMinutes(Params.toInt(body.get("stepMinutes")) == null ? 30 : Params.toInt(body.get("stepMinutes")));
        p.setStepPrice(Params.toDec(body.get("stepPrice")) == null ? BigDecimal.ZERO : Params.toDec(body.get("stepPrice")));
        p.setStartPrice(Params.toDec(body.get("startPrice")) == null ? BigDecimal.ZERO : Params.toDec(body.get("startPrice")));
        p.setMinSpend(Params.toDec(body.get("minSpend")) == null ? BigDecimal.ZERO : Params.toDec(body.get("minSpend")));
        p.setEffectiveFrom(LocalDate.now());
        p.setStatus(1);
        if (isNew) packageRuleMapper.insert(p); else packageRuleMapper.updateById(p);
        logService.log(AuthContext.get(), "PACKAGE_RULE_SAVE", "PACKAGE_RULE", p.getId(),
                "包厢 " + id + " 包段规则：包段 " + p.getPackageHours() + " 小时 / " + p.getPackagePrice() + " 元，阶梯 " + p.getStepMinutes() + " 分钟 / " + p.getStepPrice() + " 元，起步价 " + p.getStartPrice() + "，最低消费 " + p.getMinSpend());
        return Result.ok(p);
    }
}
