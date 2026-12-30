package com.tearoom.controller;

import com.tearoom.common.AuthContext;
import com.tearoom.common.BizException;
import com.tearoom.common.LoginUser;
import com.tearoom.common.Params;
import com.tearoom.common.Result;
import com.tearoom.service.StoreTeaService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/store-tea")
@RequiredArgsConstructor
public class StoreTeaController {
    private final StoreTeaService storeTeaService;

    /** 店内茶品与库存（顾客仅见上架；员工见全部） */
    @GetMapping("/items")
    public Result<List<Map<String, Object>>> items() {
        return Result.ok(storeTeaService.items(AuthContext.get()));
    }

    @PostMapping("/items")
    public Result<Map<String, Object>> add(@RequestBody Map<String, Object> body) {
        return Result.ok(storeTeaService.addItem(body, AuthContext.get()));
    }

    @PutMapping("/items/{id}")
    public Result<Map<String, Object>> update(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        return Result.ok(storeTeaService.updateItem(id, body, AuthContext.get()));
    }

    @PostMapping("/items/{id}/stock-in")
    public Result<Map<String, Object>> stockIn(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        return Result.ok(storeTeaService.stockIn(id, Params.toDec(body.get("grams")),
                body.get("remark") == null ? null : String.valueOf(body.get("remark")), AuthContext.get()));
    }

    @PostMapping("/items/{id}/inventory")
    public Result<Map<String, Object>> inventory(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        return Result.ok(storeTeaService.inventory(id, Params.toDec(body.get("actualGrams")),
                body.get("remark") == null ? null : String.valueOf(body.get("remark")), AuthContext.get()));
    }

    @PostMapping("/items/{id}/loss")
    public Result<Map<String, Object>> loss(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        return Result.ok(storeTeaService.loss(id, Params.toDec(body.get("grams")),
                body.get("remark") == null ? null : String.valueOf(body.get("remark")), AuthContext.get()));
    }

    @GetMapping("/items/{id}/logs")
    public Result<List<com.tearoom.entity.TeaStockLog>> logs(@PathVariable Long id) {
        return Result.ok(storeTeaService.stockLogs(id, AuthContext.get()));
    }

    /** 自助选茶下单（仅顾客） */
    @PostMapping("/orders")
    public Result<Map<String, Object>> order(@RequestBody Map<String, Object> body) {
        return Result.ok(storeTeaService.placeOrder(AuthContext.get(), body));
    }

    /** 选茶订单：顾客返回本人订单；员工返回全部订单 */
    @GetMapping("/orders")
    public Result<List<Map<String, Object>>> orders() {
        return Result.ok(storeTeaService.orders(AuthContext.get()));
    }

    @PostMapping("/orders/{id}/serve")
    public Result<Map<String, Object>> serve(@PathVariable Long id) {
        return Result.ok(storeTeaService.serve(id, AuthContext.get()));
    }

    @PostMapping("/orders/{id}/cancel")
    public Result<Map<String, Object>> cancel(@PathVariable Long id, @RequestBody(required = false) Map<String, Object> body) {
        String reason = body == null || body.get("reason") == null ? null : String.valueOf(body.get("reason"));
        return Result.ok(storeTeaService.cancel(id, reason, AuthContext.get()));
    }
}
