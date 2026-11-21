package com.evcharging.membership.web;

import com.evcharging.common.ApiResponse;
import com.evcharging.common.BusinessException;
import com.evcharging.membership.dto.PageResult;
import com.evcharging.membership.dto.*;
import com.evcharging.membership.service.FleetLifecycleService;
import com.evcharging.membership.service.facade.IdentityFacade;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api")
public class FleetLifecycleController {
    private final FleetLifecycleService service;
    private final IdentityFacade identity;
    public FleetLifecycleController(FleetLifecycleService service, IdentityFacade identity) { this.service = service; this.identity = identity; }

    @GetMapping("/fleets")
    ApiResponse<PageResult<FleetView>> list(@RequestParam MultiValueMap<String, String> query) {
        MembershipWeb.query(query, "page", "pageSize"); var page = MembershipWeb.page(query);
        return ok(service.list(identity.currentActor(), page.page(), page.pageSize(), page.offset()));
    }

    @PostMapping("/fleets")
    ResponseEntity<ApiResponse<FleetView>> create(@RequestBody JsonNode body) {
        MembershipWeb.fields(body, "accountId", "fleetName", "creditLimit");
        Long accountId = body.hasNonNull("accountId") ? MembershipWeb.positiveId(body, "accountId") : null;
        var result = service.create(identity.currentActor(), accountId, MembershipWeb.text(body, "fleetName", 100), MembershipWeb.amount(body, "creditLimit", 12, 2));
        return ResponseEntity.status(HttpStatus.CREATED).body(ok(result));
    }

    @PostMapping("/fleets/{fleetId}/cards")
    ResponseEntity<ApiResponse<java.util.Map<String, List<String>>>> cards(@PathVariable Long fleetId, @RequestBody JsonNode body) {
        MembershipWeb.fields(body, "members");
        var members = body.get("members");
        if (members == null || !members.isArray() || members.isEmpty() || members.size() > 100) throw BusinessException.invalid("members 数量须为 1–100");
        var cards = new ArrayList<FleetLifecycleService.Card>();
        for (var item : members) {
            MembershipWeb.fields(item, "username", "password"); var password = item.get("password");
            if (password == null || !password.isTextual()) throw BusinessException.invalid("password 无效");
            cards.add(new FleetLifecycleService.Card(MembershipWeb.text(item, "username", 50), password.textValue()));
        }
        var ids = service.openCards(identity.currentActor(), fleetId, cards);
        return ResponseEntity.status(HttpStatus.CREATED).body(ok(java.util.Map.of("userIds", ids)));
    }

    @PostMapping("/fleets/{fleetId}/invitations")
    ResponseEntity<ApiResponse<FleetInvitation>> invite(@PathVariable Long fleetId, @RequestBody JsonNode body) {
        MembershipWeb.fields(body, "userId");
        return ResponseEntity.status(HttpStatus.CREATED).body(ok(service.invite(identity.currentActor(), fleetId, MembershipWeb.positiveId(body, "userId"))));
    }
    @GetMapping("/me/fleet-invitations")
    ApiResponse<List<FleetInvitation>> invitations() { return ok(service.invitations(identity.currentActor())); }
    @PostMapping("/me/fleet-invitations/{id}/response")
    ApiResponse<FleetInvitation> respond(@PathVariable Long id, @RequestBody JsonNode body) {
        MembershipWeb.fields(body, "decision"); return ok(service.respond(identity.currentActor(), id, MembershipWeb.text(body, "decision", 20)));
    }
    @PostMapping("/fleets/{fleetId}/members/{userId}/remove")
    ApiResponse<Void> remove(@PathVariable Long fleetId, @PathVariable Long userId, @RequestBody JsonNode body) {
        MembershipWeb.fields(body); service.remove(identity.currentActor(), fleetId, userId); return ok(null);
    }
    @PostMapping("/fleets/{fleetId}/members/{userId}/transfer")
    ApiResponse<Void> transfer(@PathVariable Long fleetId, @PathVariable Long userId, @RequestBody JsonNode body) {
        MembershipWeb.fields(body, "targetFleetId"); service.transfer(identity.currentActor(), fleetId, userId, MembershipWeb.positiveId(body, "targetFleetId")); return ok(null);
    }
    @GetMapping("/fleets/{fleetId}/members/{userId}/vehicles")
    ApiResponse<PageResult<VehicleView>> vehicles(@PathVariable Long fleetId, @PathVariable Long userId,
                                                 @RequestParam MultiValueMap<String, String> query) {
        MembershipWeb.query(query, "page", "pageSize"); var page = MembershipWeb.page(query);
        return ok(service.driverVehicles(identity.currentActor(), fleetId, userId, page.page(), page.pageSize(), page.offset()));
    }
    @PostMapping("/fleets/{fleetId}/members/{userId}/vehicles")
    ResponseEntity<ApiResponse<VehicleView>> bind(@PathVariable Long fleetId, @PathVariable Long userId, @RequestBody JsonNode body) {
        MembershipWeb.fields(body, "plateNo", "model", "batteryCapacityKwh", "maxChargePowerKw", "fastChargeSupported");
        var fast = body.get("fastChargeSupported"); if (fast == null || !fast.isBoolean()) throw BusinessException.invalid("fastChargeSupported 无效");
        var result = service.bindVehicle(identity.currentActor(), fleetId, userId, MembershipWeb.text(body, "plateNo", 20), MembershipWeb.text(body, "model", 50),
                MembershipWeb.amount(body, "batteryCapacityKwh", 6, 2), MembershipWeb.amount(body, "maxChargePowerKw", 6, 2), fast.booleanValue());
        return ResponseEntity.status(HttpStatus.CREATED).body(ok(result));
    }
    @PostMapping("/fleets/{fleetId}/members/{userId}/vehicles/{bindingId}/unbind")
    ApiResponse<VehicleUnboundView> unbind(@PathVariable Long fleetId, @PathVariable Long userId, @PathVariable Long bindingId, @RequestBody JsonNode body) {
        MembershipWeb.fields(body); return ok(service.unbindVehicle(identity.currentActor(), fleetId, userId, bindingId));
    }
    @PostMapping("/fleets/{fleetId}/members/{userId}/vehicles/{bindingId}/transfer")
    ApiResponse<VehicleView> transferVehicle(@PathVariable Long fleetId, @PathVariable Long userId,
                                             @PathVariable Long bindingId, @RequestBody JsonNode body) {
        MembershipWeb.fields(body, "targetUserId");
        return ok(service.transferVehicle(identity.currentActor(), fleetId, userId, MembershipWeb.positiveId(body, "targetUserId"), bindingId));
    }
    private static <T> ApiResponse<T> ok(T data) { return new ApiResponse<>("OK", "成功", data); }
}
