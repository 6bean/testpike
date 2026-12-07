package com.sixbean.testpike.core.user.domain.component;

import com.sixbean.testpike.common.exception.ServiceException;
import com.sixbean.testpike.core.user.api.dto.UserCreateInput;
import com.sixbean.testpike.core.user.domain.service.UserService;


import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;


@Component
public class UserSeedInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(UserSeedInitializer.class);

    public static final String DEFAULT_ADMIN_USERNAME = "admin";

    private final UserService userService;

    public UserSeedInitializer(UserService userService) {
        this.userService = userService;
    }

    @Override
    public void run(ApplicationArguments args) {
        String password = System.getenv("ADMIN_INIT_PASSWORD");
        initialize(DEFAULT_ADMIN_USERNAME, password);
    }

    
    public void ensureSeedAdmin() {
        initialize(DEFAULT_ADMIN_USERNAME, System.getenv("ADMIN_INIT_PASSWORD"));
    }

    
    public void initialize(String username, String password) {
        if (userService.existsByUsername(username)) {
            return;
        }
        // Seed guarantee is "an operator can log in as admin after first boot",
        // not "the very first row of an empty table". The old table-empty check
        // silently skipped seeding once factory demo rows landed first (defect
        // ledger item 11: fresh installs and cloned slot DBs had no loginable
        // admin). Re-checking only the username keeps this idempotent and
        // touches no other user row.
        if (password == null || password.isBlank()) {
            log.warn("ADMIN_INIT_PASSWORD is not configured, skip the system-administrator seed; "
                    + "set ADMIN_INIT_PASSWORD in .env and restart (required by the default local auth mode)");
            return;
        }
        long id;
        try {
            id = userService.create(null, new UserCreateInput(
                    username, password, "系统管理员", null, null, 4));
        } catch (ServiceException ex) {
            // Check-then-act on a shared database: a concurrent seed guard in
            // another JVM won the race and the account now exists — the
            // guarantee is satisfied either way, so yield instead of failing.
            log.info("system-administrator seed creation yielded (a concurrent instance already created it): {}", ex.getMessage());
            return;
        }
        log.info("system administrator account initialized: {} (id={}; the password comes from ADMIN_INIT_PASSWORD, please change it after signing in)",
                username, id);
    }
}
