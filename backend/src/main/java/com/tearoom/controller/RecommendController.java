package com.tearoom.controller;

import com.tearoom.common.AuthContext;
import com.tearoom.common.Result;
import com.tearoom.service.RecommendService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/recommendations")
@RequiredArgsConstructor
public class RecommendController {
    private final RecommendService recommendService;

    /**
     * 注意力机制包厢推荐。
     * 顾客：始终推荐本人；员工：需传 memberId 指定会员。
     * startTime：可选的意向到店时间（yyyy-MM-dd HH:mm[:ss]），用于计算场景匹配的注意力权重。
     */
    @GetMapping("/rooms")
    public Result<Map<String, Object>> rooms(@RequestParam(required = false) Long memberId,
                                            @RequestParam(required = false) String startTime,
                                            @RequestParam(required = false) Integer limit) {
        return Result.ok(recommendService.recommend(AuthContext.get(), memberId, startTime, limit));
    }
}
