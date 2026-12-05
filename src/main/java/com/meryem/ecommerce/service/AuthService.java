package com.meryem.ecommerce.service;

import com.meryem.ecommerce.dto.AuthResponseDto;
import com.meryem.ecommerce.dto.LoginRequestDto;
import com.meryem.ecommerce.dto.RegisterRequestDto;
import com.meryem.ecommerce.dto.RegisterResponseDto;
import com.meryem.ecommerce.dto.UserResponseDto;
import com.meryem.ecommerce.entity.user;
import com.meryem.ecommerce.repository.UserRepository;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final UserService userService;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final String dummyHash;

    public AuthService(UserRepository userRepository, UserService userService,
                       PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.userRepository = userRepository;
        this.userService = userService;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    public RegisterResponseDto register(RegisterRequestDto request) {
        UserResponseDto saved = userService.createUser(request);
        return new RegisterResponseDto(saved.getId(), saved.getFirstName(), saved.getLastName(), saved.getEmail());
    }

    @Transactional(readOnly = true)
    public AuthResponseDto login(LoginRequestDto request) {
        if (!PasswordPolicy.canVerify(request.getPassword())) {
            throw invalidCredentials();
        }
        user account = userRepository.findByEmail(request.getEmail()).orElse(null);
        boolean hasHash = account != null && PasswordPolicy.isBcryptHash(account.getPassword());
        boolean matches = passwordEncoder.matches(request.getPassword(), hasHash ? account.getPassword() : dummyHash);
        if (!hasHash || !matches) {
            throw invalidCredentials();
        }
        return new AuthResponseDto(jwtService.generateToken(account), "Bearer");
    }

    private static BadCredentialsException invalidCredentials() {
        return new BadCredentialsException("Invalid email or password");
    }
}
