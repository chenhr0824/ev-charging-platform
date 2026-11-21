package com.evcharging.membership.web;

import com.evcharging.common.ApiResponse;
import com.evcharging.common.BusinessException;
import com.evcharging.membership.dto.PageResult;
import com.evcharging.membership.dto.AccountTransactionView;
import com.evcharging.membership.dto.WalletView;
import com.evcharging.membership.service.WalletService;
import com.evcharging.membership.service.facade.IdentityFacade;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;

@RestController
@RequestMapping("/api/me/wallet")
public class WalletController {
    private final IdentityFacade identity;
    private final WalletService service;

    public WalletController(IdentityFacade identity, WalletService service) {
        this.identity = identity;
        this.service = service;
    }

    @GetMapping
    ApiResponse<WalletView> wallet(@RequestParam MultiValueMap<String, String> query) {
        var actor = MembershipWeb.owner(identity);
        MembershipWeb.query(query);
        return new ApiResponse<>("OK", "成功", service.wallet(actor.memberUserId()));
    }

    @GetMapping("/transactions")
    ApiResponse<PageResult<AccountTransactionView>> transactions(@RequestParam MultiValueMap<String, String> query) {
        var actor = MembershipWeb.owner(identity);
        MembershipWeb.query(query, "page", "pageSize", "bizType", "from", "to");
        var page = MembershipWeb.page(query);
        var data = service.transactions(actor.memberUserId(), query.getFirst("bizType"),
                instant(query.getFirst("from")), instant(query.getFirst("to")), page.page(), page.pageSize(), page.offset());
        return new ApiResponse<>("OK", "成功", data);
    }

    @PostMapping("/recharges")
    ResponseEntity<ApiResponse<AccountTransactionView>> recharge(@RequestBody JsonNode body) {
        var actor = MembershipWeb.owner(identity);
        MembershipWeb.fields(body, "idempotencyKey", "amount");
        var keyNode = body.get("idempotencyKey");
        var key = keyNode == null ? null : keyNode.textValue();
        var result = service.recharge(actor.memberUserId(), MembershipWeb.amount(body, "amount", 12, 2), key);
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(new ApiResponse<>("OK", "演示充值，未收取真实款项", result.transaction()));
    }

    private static Instant instant(String value) {
        if (value == null) {
            return null;
        }
        try {
            var date = OffsetDateTime.parse(value);
            if (date.getYear() < 1000 || date.getYear() > 9999 || date.getNano() % 1_000_000 != 0) {
                throw new DateTimeException("Time is outside the supported range or precision");
            }
            return date.toInstant();
        } catch (DateTimeException failure) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_TIME_RANGE", "时间须带偏移且精确到毫秒");
        }
    }
}
