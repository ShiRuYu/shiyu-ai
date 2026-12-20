package com.shiyu.ai.iam.implementation.web;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.iam.implementation.request.SetTimezoneRequest;
import com.shiyu.ai.iam.implementation.service.TimezoneService;
import com.shiyu.ai.iam.implementation.vo.TimezoneOptionVO;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 时区端点，前缀 {@code /api/iam/timezone}：提供可选时区列表，并查询、设置当前登录用户的时区；未标注权限码，查询与设置以当前登录上下文识别用户。
 */
@RestController
@RequestMapping("/api/iam/timezone")
@RequiredArgsConstructor
public class TimezoneController {

    /**
     * 服务，表示当前对象中的对应属性。
     */
    private final TimezoneService service;

    /**
     * GET {@code /options}：列出可选时区，供设置界面下拉选择。
     *
     * @return 时区选项列表，每项含展示标签与时区值
     */
    @GetMapping("/options")
    public Result<List<TimezoneOptionVO>> getTimezoneOptions() {
        return Result.success(service.getTimezoneOptions());
    }

    /**
     * GET {@code /current}：查询当前登录用户已设置的时区。
     *
     * @return 当前用户的时区标识字符串
     */
    @GetMapping("/current")
    public Result<String> getTimezone() {
        return Result.success(service.getTimezone(ActorContextHttpAdapter.currentActor()));
    }

    /**
     * POST {@code /set}：设置当前登录用户的时区。
     *
     * @param request 含待设置的时区标识 {@code timezone}
     * @return 成功返回空数据；设置未生效时返回失败
     */
    @PostMapping("/set")
    public Result<Void> setTimezone(@Valid @RequestBody SetTimezoneRequest request) {
        return service.setTimezone(ActorContextHttpAdapter.currentActor(), request)
                ? Result.success()
                : Result.fail("时区设置失败");
    }
}
