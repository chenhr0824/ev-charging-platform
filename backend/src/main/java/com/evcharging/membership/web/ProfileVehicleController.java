package com.evcharging.membership.web;

import com.evcharging.common.ApiResponse;
import com.evcharging.common.BusinessException;
import com.evcharging.membership.dto.PageResult;
import com.evcharging.membership.dto.MemberProfile;
import com.evcharging.membership.dto.VehicleUnboundView;
import com.evcharging.membership.dto.VehicleView;
import com.evcharging.membership.service.ProfileVehicleService;
import com.evcharging.membership.service.facade.IdentityFacade;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/me")
public class ProfileVehicleController {
    private final IdentityFacade identity;
    private final ProfileVehicleService service;

    public ProfileVehicleController(IdentityFacade identity, ProfileVehicleService service) {
        this.identity = identity;
        this.service = service;
    }

    @GetMapping("/profile")
    ApiResponse<MemberProfile> profile(@RequestParam MultiValueMap<String, String> query) {
        MembershipWeb.query(query);
        return ok(service.profile(MembershipWeb.owner(identity)));
    }

    @PatchMapping("/profile")
    ApiResponse<MemberProfile> updateProfile(@RequestBody JsonNode body) {
        var actor = MembershipWeb.owner(identity);
        MembershipWeb.fields(body, "phone");
        var node = body.get("phone");
        if (node != null && !node.isNull() && !node.isTextual()) {
            throw BusinessException.invalid("phone 必须是字符串或 null");
        }
        return ok(service.updateProfile(actor, body.has("phone"), node == null || node.isNull() ? null : node.textValue()));
    }

    @GetMapping("/vehicles")
    ApiResponse<PageResult<VehicleView>> vehicles(@RequestParam MultiValueMap<String, String> query) {
        var actor = MembershipWeb.owner(identity);
        MembershipWeb.query(query, "page", "pageSize");
        var page = MembershipWeb.page(query);
        return ok(service.vehicles(actor, page.page(), page.pageSize(), page.offset()));
    }

    @PostMapping("/vehicle-bindings")
    ResponseEntity<ApiResponse<VehicleView>> bind(@RequestBody JsonNode body) {
        var actor = MembershipWeb.owner(identity);
        MembershipWeb.fields(body, "plateNo", "model", "batteryCapacityKwh", "maxChargePowerKw", "fastChargeSupported");
        var fast = body.get("fastChargeSupported");
        if (fast == null || !fast.isBoolean()) {
            throw BusinessException.invalid("fastChargeSupported 必须是布尔值");
        }
        var vehicle = service.bind(actor, MembershipWeb.text(body, "plateNo", 20), MembershipWeb.text(body, "model", 50),
                MembershipWeb.amount(body, "batteryCapacityKwh", 6, 2),
                MembershipWeb.amount(body, "maxChargePowerKw", 6, 2), fast.booleanValue());
        return ResponseEntity.status(HttpStatus.CREATED).body(ok(vehicle));
    }

    @PostMapping("/vehicle-bindings/{bindingId}/unbind")
    ApiResponse<VehicleUnboundView> unbind(@PathVariable Long bindingId, @RequestBody JsonNode body) {
        var actor = MembershipWeb.owner(identity);
        MembershipWeb.fields(body);
        return ok(service.unbind(actor, bindingId));
    }

    private static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>("OK", "成功", data);
    }
}
