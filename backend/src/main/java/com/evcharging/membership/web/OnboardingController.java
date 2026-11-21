package com.evcharging.membership.web;

import com.evcharging.common.ApiResponse;
import com.evcharging.membership.dto.PageResult;
import com.evcharging.membership.dto.VerificationView;
import com.evcharging.membership.service.OnboardingService;
import com.evcharging.membership.service.facade.IdentityFacade;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class OnboardingController {
    private final OnboardingService service;
    private final IdentityFacade identity;

    public OnboardingController(OnboardingService service, IdentityFacade identity) { this.service = service; this.identity = identity; }

    @PostMapping("/auth/register")
    ResponseEntity<ApiResponse<java.util.Map<String, String>>> register(@RequestBody JsonNode body) {
        MembershipWeb.fields(body, "username", "password");
        var password = body.get("password");
        if (password == null || !password.isTextual()) throw com.evcharging.common.BusinessException.invalid("password 无效");
        Long id = service.register(MembershipWeb.text(body, "username", 50), password.textValue());
        return ResponseEntity.status(HttpStatus.CREATED).body(ok(java.util.Map.of("userId", id.toString())));
    }

    @PostMapping("/me/verifications")
    ResponseEntity<ApiResponse<VerificationView>> submit(@RequestBody JsonNode body) {
        MembershipWeb.fields(body, "name", "documentNumber");
        var result = service.submit(identity.currentActor(), MembershipWeb.text(body, "name", 50), MembershipWeb.text(body, "documentNumber", 32));
        return ResponseEntity.status(HttpStatus.CREATED).body(ok(result));
    }

    @GetMapping("/verifications")
    ApiResponse<PageResult<VerificationView>> pending(@RequestParam MultiValueMap<String, String> query) {
        MembershipWeb.query(query, "page", "pageSize"); var page = MembershipWeb.page(query);
        return ok(service.pending(identity.currentActor(), page.page(), page.pageSize(), page.offset()));
    }

    @PostMapping("/verifications/{id}/review")
    ApiResponse<VerificationView> review(@PathVariable Long id, @RequestBody JsonNode body) {
        MembershipWeb.fields(body, "decision", "note");
        var note = body.get("note");
        if (note != null && !note.isNull() && (!note.isTextual() || note.textValue().length() > 255))
            throw com.evcharging.common.BusinessException.invalid("note 无效");
        return ok(service.review(identity.currentActor(), id, MembershipWeb.text(body, "decision", 20),
                note == null || note.isNull() ? null : note.textValue()));
    }

    @GetMapping("/welcome-activity")
    ApiResponse<java.util.Map<String, String>> welcome() {
        Long id = service.welcomeActivity(identity.currentActor());
        var result = new java.util.HashMap<String, String>(); result.put("activityId", id == null ? null : id.toString());
        return ok(result);
    }

    @PatchMapping("/welcome-activity")
    ApiResponse<java.util.Map<String, String>> welcome(@RequestBody JsonNode body) {
        MembershipWeb.fields(body, "activityId");
        return ok(java.util.Map.of("activityId", service.setWelcomeActivity(identity.currentActor(), MembershipWeb.positiveId(body, "activityId")).toString()));
    }

    private static <T> ApiResponse<T> ok(T data) { return new ApiResponse<>("OK", "成功", data); }
}
