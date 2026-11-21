package com.evcharging.membership.web;

import com.evcharging.common.ApiResponse;
import com.evcharging.membership.service.EnrollmentService;
import com.evcharging.membership.service.facade.IdentityFacade;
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
    record Decision(boolean approved, String reference) {}
    private static <T> ApiResponse<T> ok(T value) { return new ApiResponse<>("OK","成功",value); }

    @PostMapping("/auth/register")
    ApiResponse<String> register(@RequestBody EnrollmentService.Login input) {
        return ok(Long.toString(service.register(input)));
    }

    @PostMapping("/me/identity")
    ApiResponse<Void> submit(@RequestBody Name input) {
        service.submitIdentity(identity.currentActor(),input.legalName());
        return ok(null);
    }

    @GetMapping("/membership/identity-reviews")
    ApiResponse<?> pending() { return ok(service.pending(identity.currentActor())); }

    @PostMapping("/membership/identity-reviews/{id}")
    ApiResponse<Void> review(@PathVariable long id,@RequestBody Decision input) {
        service.review(identity.currentActor(),id,input.approved(),input.reference());
        return ok(null);
    }

    @PostMapping("/me/welcome-coupon")
    ApiResponse<String> welcome() { return ok(service.claimWelcome(identity.currentActor())); }

    @GetMapping("/membership/member-search")
    ApiResponse<?> members(@RequestParam String prefix) { return ok(service.members(identity.currentActor(),prefix)); }

    @GetMapping("/fleets")
    ApiResponse<?> fleets() { return ok(service.fleetDirectory(identity.currentActor())); }

    @PostMapping("/fleets")
    ApiResponse<String> create(@RequestBody EnrollmentService.FleetAccount input) {
        return ok(Long.toString(service.createFleet(identity.currentActor(),input)));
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
