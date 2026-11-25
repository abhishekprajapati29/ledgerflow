package dev.ledgerflow.identity;

import dev.ledgerflow.common.Role;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Creates the first operator from configuration (OPERATOR_USERNAME / OPERATOR_PASSWORD) if it does not exist. */
@Component
class OperatorBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(OperatorBootstrap.class);

    private final AuthService auth;
    private final String username;
    private final String password;

    OperatorBootstrap(AuthService auth,
                      @Value("${ledgerflow.bootstrap.operator-username:}") String username,
                      @Value("${ledgerflow.bootstrap.operator-password:}") String password) {
        this.auth = auth;
        this.username = username;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (username.isBlank() || password.isBlank()) {
            log.info("No bootstrap operator configured");
            return;
        }
        auth.ensureUser(username, password, Role.OPERATOR);
    }
}
