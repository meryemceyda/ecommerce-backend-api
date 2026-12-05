package com.meryem.ecommerce.config;

import com.meryem.ecommerce.dto.RegisterRequestDto;
import com.meryem.ecommerce.service.UserService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.admin-bootstrap.enabled", havingValue = "true")
public class AdminBootstrap implements ApplicationRunner {

    private final UserService userService;
    private final Environment environment;

    public AdminBootstrap(UserService userService, Environment environment) {
        this.userService = userService;
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        RegisterRequestDto request = new RegisterRequestDto();
        request.setFirstName(environment.getProperty("app.admin-bootstrap.first-name"));
        request.setLastName(environment.getProperty("app.admin-bootstrap.last-name"));
        request.setEmail(environment.getProperty("app.admin-bootstrap.email"));
        request.setPassword(environment.getProperty("app.admin-bootstrap.password"));
        userService.bootstrapAdmin(request);
    }
}
