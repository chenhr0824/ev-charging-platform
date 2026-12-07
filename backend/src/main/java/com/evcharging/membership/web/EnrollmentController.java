package com.evcharging.membership.web;

import com.evcharging.common.ApiResponse;
import com.evcharging.common.BusinessException;
import com.evcharging.membership.service.EnrollmentService;
import com.evcharging.membership.service.facade.IdentityFacade;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class EnrollmentController {
    private final EnrollmentService service;
    private final IdentityFacade identity;

    public EnrollmentController(EnrollmentService service, IdentityFacade identity) {
        this.service = service;
        this.identity = identity;
    }

    record Name(String legalName) {}
    record Decision(Boolean approved, String reference) {}
    record Phone(String phone) {}
    record MemberLevel(String memberLevel) {}
    private static <T> ApiResponse<T> ok(T value) { return new ApiResponse<>("OK","成功",value); }

    @PostMapping("/auth/register")
    ApiResponse<String> register(@RequestBody EnrollmentService.Registration input) {
        return ok(Long.toString(service.register(input)));
    }

    @PostMapping("/me/identity")
    ApiResponse<Void> submit(@RequestBody Name input) {
        service.submitIdentity(identity.currentActor(),input.legalName());
        return ok(null);
    }

    @GetMapping("/membership/identity-reviews")
    ApiResponse<?> pending() { return ok(service.pending(identity.currentActor())); }

    @GetMapping("/membership/identity-reviews/history")
    ApiResponse<?> reviewHistory() { return ok(service.reviewHistory(identity.currentActor())); }

    @PostMapping("/membership/identity-reviews/{id}")
    ApiResponse<Void> review(@PathVariable long id,@RequestBody Decision input) {
        if (input.approved() == null) throw BusinessException.invalid("请选择核验结果");
        service.review(identity.currentActor(),id,input.approved(),input.reference());
        return ok(null);
    }

    @PostMapping("/me/welcome-coupon")
    ApiResponse<String> welcome() { return ok(service.claimWelcome(identity.currentActor())); }

    @GetMapping("/membership/member-search")
    ApiResponse<?> members(@RequestParam String prefix) { return ok(service.members(identity.currentActor(),prefix)); }

    @PostMapping("/membership/member-search")
    ApiResponse<?> membersByPhone(@RequestBody Phone input) {
        return ok(service.membersByPhone(identity.currentActor(), input.phone()));
    }

    @PatchMapping("/membership/members/{id}/level")
    ApiResponse<Void> memberLevel(@PathVariable long id, @RequestBody MemberLevel input) {
        service.updateMemberLevel(identity.currentActor(), id, input.memberLevel());
        return ok(null);
    }

    @GetMapping("/fleets")
    ApiResponse<?> fleets() { return ok(service.fleetDirectory(identity.currentActor())); }

    @PostMapping("/fleets")
    ApiResponse<String> create(@RequestBody EnrollmentService.FleetAccount input) {
        return ok(Long.toString(service.createFleet(identity.currentActor(),input)));
    }

    @PatchMapping("/fleets/{id}/contact")
    ApiResponse<Void> updateContact(@PathVariable long id, @RequestBody JsonNode input) {
        MembershipWeb.fields(input, "phone");
        var phone = input.get("phone");
        if (phone == null || (!phone.isNull() && !phone.isTextual())) {
            throw BusinessException.invalid("phone 必须是字符串或 null");
        }
        service.updateContactPhone(identity.currentActor(), id, phone.textValue());
        return ok(null);
    }

    @PostMapping("/fleets/{id}/drivers")
    ApiResponse<?> batch(@PathVariable long id,@RequestBody List<EnrollmentService.Driver> input) {
        return ok(service.addDrivers(identity.currentActor(),id,input));
    }

    record DriverLimit(java.math.BigDecimal limit) {}

    @PutMapping("/fleets/{id}/drivers/{userId}")
    ApiResponse<Void> transfer(@PathVariable long id, @PathVariable long userId, @RequestBody DriverLimit input) {
        service.transferDriver(identity.currentActor(),id,userId,input.limit());
        return ok(null);
    }

    @DeleteMapping("/fleets/{id}/drivers/{userId}")
    ApiResponse<Void> remove(@PathVariable long id,@PathVariable long userId) {
        service.removeDriver(identity.currentActor(),id,userId);
        return ok(null);
    }
}
