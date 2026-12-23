package com.fulfillops.identity;

import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Creates synthetic accounts for local use. The password must come from the environment. */
@Component
@ConditionalOnProperty(name = "fulfillops.demo-data.enabled", havingValue = "true")
public class DemoUserSeeder implements ApplicationRunner {

    private static final List<DemoUser> DEMO_USERS = List.of(
            new DemoUser("admin@fulfillops.example", "Avery Morgan", Role.OPERATIONS_ADMIN),
            new DemoUser("inventory@fulfillops.example", "Jordan Ellis", "INVENTORY_MANAGER"),
            new DemoUser("operator@fulfillops.example", "Riley Chen", "FULFILLMENT_OPERATOR"),
            new DemoUser("purchasing@northwind.example", "Sam Patel", Role.CUSTOMER),
            new DemoUser("supplies@contoso.example", "Taylor Brooks", Role.CUSTOMER));

    private final UserRepository users;
    private final UserService userService;
    private final String password;

    public DemoUserSeeder(UserRepository users, UserService userService,
                          @Value("${fulfillops.demo-data.password}") String password) {
        if (password.isBlank()) {
            throw new IllegalStateException("DEMO_USER_PASSWORD is required when SEED_DEMO_DATA is true");
        }
        this.users = users;
        this.userService = userService;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        DEMO_USERS.stream()
                .filter(user -> users.findByEmail(user.email()).isEmpty())
                .forEach(user -> userService.createUser(user.email(), password, user.fullName(), Set.of(user.role())));
    }

    private record DemoUser(String email, String fullName, String role) {
    }
}
