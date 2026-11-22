package com.evcharging.assets.controller;

import com.evcharging.assets.security.*;
import com.evcharging.assets.service.*;
import com.evcharging.common.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class AssetController {
    private final AssetCatalogService catalog;
    private final AssetWorkflowService workflow;
    private final AssetIdentityProvider identity;
    private final AssetDtoMapper dto;

    public AssetController(AssetCatalogService catalog, AssetWorkflowService workflow,
                           AssetIdentityProvider identity, AssetDtoMapper dto) {
        this.catalog = catalog;
        this.workflow = workflow;
        this.identity = identity;
        this.dto = dto;
    }
    private ApiResponse<?> ok(Object data) { return new ApiResponse<>("OK", "成功", data); }
    private ResponseEntity<?> created(String type, Map<String,Object> row) {
        return ResponseEntity.status(201).body(ok(dto.dto(type, row)));
    }

    @GetMapping("/operators")
    public Object operators(@RequestParam Map<String,String> query, HttpServletRequest request) {
        return ok(dto.page("OPERATOR", catalog.page("OPERATOR", null, query, identity.currentActor(request))));
    }
    @GetMapping("/operators/{id}")
    public Object operator(@PathVariable long id, HttpServletRequest request) {
        return ok(dto.dto("OPERATOR", catalog.detail("OPERATOR", id, identity.currentActor(request))));
    }
    @PostMapping("/operators")
    public Object createOperator(@RequestBody Map<String,Object> body, HttpServletRequest request) {
        return created("OPERATOR", catalog.create("OPERATOR", body, identity.currentActor(request)));
    }
    @PatchMapping("/operators/{id}")
    public Object updateOperator(@PathVariable long id, @RequestBody Map<String,Object> body, HttpServletRequest request) {
        return ok(dto.dto("OPERATOR", catalog.updateOperator(id, body, identity.currentActor(request))));
    }
    @GetMapping("/stations")
    public Object stations(@RequestParam Map<String,String> query, HttpServletRequest request) {
        return ok(dto.page("STATION", catalog.page("STATION", null, query, identity.currentActor(request))));
    }
    @GetMapping("/stations/{id}")
    public Object station(@PathVariable long id, HttpServletRequest request) {
        return ok(dto.dto("STATION", catalog.detail("STATION", id, identity.currentActor(request))));
    }
    @PostMapping("/stations")
    public Object createStation(@RequestBody Map<String,Object> body, HttpServletRequest request) {
        return created("STATION", catalog.create("STATION", body, identity.currentActor(request)));
    }
    @GetMapping("/stations/{id}/piles")
    public Object piles(@PathVariable long id, @RequestParam Map<String,String> query, HttpServletRequest request) {
        return ok(dto.page("PILE", catalog.page("PILE", id, query, identity.currentActor(request))));
    }
    @GetMapping("/stations/{id}/guns")
    public Object guns(@PathVariable long id, @RequestParam Map<String,String> query, HttpServletRequest request) {
        return ok(dto.page("GUN", catalog.page("GUN", id, query, identity.currentActor(request))));
    }
    @PostMapping("/piles")
    public Object createPile(@RequestBody Map<String,Object> body, HttpServletRequest request) {
        return created("PILE", catalog.create("PILE", body, identity.currentActor(request)));
    }
    @GetMapping("/piles/{id}")
    public Object pile(@PathVariable long id, HttpServletRequest request) {
        return ok(dto.dto("PILE", catalog.detail("PILE", id, identity.currentActor(request))));
    }
    @PostMapping("/guns")
    public Object createGun(@RequestBody Map<String,Object> body, HttpServletRequest request) {
        return created("GUN", catalog.create("GUN", body, identity.currentActor(request)));
    }
    @GetMapping("/guns/{id}")
    public Object gun(@PathVariable long id, HttpServletRequest request) {
        return ok(dto.dto("GUN", catalog.detail("GUN", id, identity.currentActor(request))));
    }
    @GetMapping("/piles/{id}/status-history")
    public Object pileHistory(@PathVariable long id, @RequestParam Map<String,String> query, HttpServletRequest request) {
        return ok(dto.page("HISTORY", workflow.pageHistory("PILE", id, query, identity.currentActor(request))));
    }
    @GetMapping("/guns/{id}/status-history")
    public Object gunHistory(@PathVariable long id, @RequestParam Map<String,String> query, HttpServletRequest request) {
        return ok(dto.page("HISTORY", workflow.pageHistory("GUN", id, query, identity.currentActor(request))));
    }
    @PostMapping("/piles/{id}/acceptances")
    public Object accept(@PathVariable long id, @RequestBody Map<String,Object> body, HttpServletRequest request) {
        return created("ACCEPTANCE", workflow.createAcceptance(id, body, identity.currentActor(request)));
    }
    @GetMapping("/piles/{id}/acceptances")
    public Object acceptances(@PathVariable long id, @RequestParam Map<String,String> query, HttpServletRequest request) {
        return ok(dto.page("ACCEPTANCE", workflow.pageAcceptances(id, query, identity.currentActor(request))));
    }
    @PostMapping("/asset-change-requests")
    public Object change(@RequestBody Map<String,Object> body, HttpServletRequest request) {
        return created("CHANGE", workflow.createChange(body, identity.currentActor(request)));
    }
    @GetMapping("/asset-change-requests")
    public Object changes(@RequestParam Map<String,String> query, HttpServletRequest request) {
        return ok(dto.page("CHANGE", workflow.pageChanges(query, identity.currentActor(request))));
    }
    @GetMapping("/asset-change-requests/{id}")
    public Object changeDetail(@PathVariable long id, HttpServletRequest request) {
        return ok(dto.dto("CHANGE", workflow.detailChange(id, identity.currentActor(request))));
    }
    @PostMapping("/asset-change-requests/{id}/review")
    public Object review(@PathVariable long id, @RequestBody Map<String,Object> body, HttpServletRequest request) {
        return ok(dto.dto("CHANGE", workflow.reviewChange(id, body, identity.currentActor(request))));
    }
    @GetMapping("/assets/summary")
    public Object summary(@RequestParam Map<String,String> query, HttpServletRequest request) {
        return ok(dto.summary(catalog.summary(query, identity.currentActor(request))));
    }
}
