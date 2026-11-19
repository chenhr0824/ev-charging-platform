package com.evcharging.security;

import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

@Service
public class AccountDetailsService implements UserDetailsService {
    private static final int FAILURE_LIMIT = 5;
    private static final int LOCK_MINUTES = 15;

    private final AccountMapper accounts;

    AccountDetailsService(AccountMapper accounts) {
        this.accounts = accounts;
    }

    @Override
    public AccountPrincipal loadUserByUsername(String username) {
        var account = accounts.findByUsername(username);
        if (account == null) {
            throw new UsernameNotFoundException("Account not found");
        }
        return new AccountPrincipal(account, LocalDateTime.now(ZoneOffset.UTC));
    }

    @Transactional
    public void recordFailure(String username) {
        var account = accounts.findByUsernameForUpdate(username);
        var now = LocalDateTime.now(ZoneOffset.UTC);
        if (account == null || !account.canAttemptLogin(now)) {
            return;
        }
        int count = Math.min(account.failedLoginCount(), FAILURE_LIMIT - 1) + 1;
        accounts.updateFailure(account.id(), count, count == FAILURE_LIMIT ? now.plusMinutes(LOCK_MINUTES) : null);
    }

    public boolean recordSuccess(Long accountId) {
        return accounts.updateSuccess(accountId, LocalDateTime.now(ZoneOffset.UTC)) == 1;
    }

    static final class AccountPrincipal extends User {
        private final Long accountId;

        AccountPrincipal(AccountMapper.AccountRow account, LocalDateTime now) {
            super(account.username(), account.passwordHash(), "ACTIVE".equals(account.status()), true, true,
                    account.canAttemptLogin(now), List.of());
            this.accountId = account.id();
        }

        Long accountId() {
            return accountId;
        }
    }
}
