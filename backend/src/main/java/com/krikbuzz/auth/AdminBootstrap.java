package com.krikbuzz.auth;

import com.krikbuzz.user.Role;
import com.krikbuzz.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Creates the first ADMIN from ADMIN_EMAIL / ADMIN_PASSWORD if set and unused. Never overwrites a user. */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final SecurityProperties props;
    private final UserRepository users;
    private final AuthService authService;

    public AdminBootstrap(SecurityProperties props, UserRepository users, AuthService authService) {
        this.props = props;
        this.users = users;
        this.authService = authService;
    }

    @Override
    public void run(ApplicationArguments args) {
        SecurityProperties.BootstrapAdmin admin = props.bootstrapAdmin();
        if (admin == null || !admin.isConfigured()) {
            return;
        }
        if (users.existsByEmailIgnoreCase(admin.email()) || users.existsByUsernameIgnoreCase(admin.username())) {
            log.info("Bootstrap admin already exists; leaving it unchanged");
            return;
        }
        authService.createUser(admin.email(), admin.username(), admin.password(), "Administrator", Role.ADMIN);
        log.info("Created bootstrap admin '{}'", admin.username());
    }
}
