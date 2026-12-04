package com.meryem.ecommerce.service;

import com.meryem.ecommerce.dto.ChangePasswordRequestDto;
import com.meryem.ecommerce.dto.RegisterRequestDto;
import com.meryem.ecommerce.dto.UserRequestDto;
import com.meryem.ecommerce.dto.UserResponseDto;
import com.meryem.ecommerce.entity.Role;
import com.meryem.ecommerce.entity.user;
import com.meryem.ecommerce.exception.EmailAlreadyExistsException;
import com.meryem.ecommerce.exception.InvalidPasswordException;
import com.meryem.ecommerce.exception.ResourceNotFoundException;
import com.meryem.ecommerce.repository.UserRepository;
import jakarta.validation.Validator;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;



@Service
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final Validator validator;

    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder, Validator validator) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.validator = validator;
    }

    @Transactional(readOnly = true)
    public Page<UserResponseDto> getAllUsers(Pageable pageable) {
        return userRepository.findAll(pageable).map(this::mapToResponseDto);
    }

    public UserResponseDto getUserById(Long id) {
        return mapToResponseDto(userRepository.findById(id).orElseThrow(UserService::userNotFound));
    }

    @Transactional
    public UserResponseDto createUser(RegisterRequestDto request) {
        return mapToResponseDto(createAccount(request, Role.USER));
    }

    @Transactional
    public void bootstrapAdmin(RegisterRequestDto request) {
        if (!validator.validate(request).isEmpty()) {
            throw new IllegalArgumentException("Admin bootstrap requires valid account configuration");
        }
        var existing = userRepository.findByEmail(request.getEmail());
        if (existing.isPresent()) {
            if (existing.get().getRole() != Role.ADMIN) {
                throw new IllegalStateException("Admin bootstrap email is already assigned to a non-admin account");
            }
            return;
        }
        createAccount(request, Role.ADMIN);
    }

    @Transactional
    public UserResponseDto updateUser(Long id, UserRequestDto dto) {
        user account = findForUpdate(id);
        if (!account.getEmail().equals(dto.getEmail()) && userRepository.existsByEmail(dto.getEmail())) {
            throw duplicateEmail();
        }
        updateProfile(account, dto);
        return mapToResponseDto(saveProfile(account));
    }

    @Transactional
    public void changePassword(Long id, ChangePasswordRequestDto dto) {
        user account = findForUpdate(id);
        String currentPassword = dto.getCurrentPassword();
        if (!PasswordPolicy.canVerify(currentPassword) || !PasswordPolicy.isBcryptHash(account.getPassword())
                || !passwordEncoder.matches(currentPassword, account.getPassword())) {
            throw new InvalidPasswordException("Current password is incorrect");
        }
        PasswordPolicy.validateNewPassword(dto.getNewPassword());
        account.setPassword(passwordEncoder.encode(dto.getNewPassword()));
    }

    @Transactional
    public void deleteUser(Long id) {
        userRepository.delete(findForUpdate(id));
    }

    private user createAccount(RegisterRequestDto request, Role role) {
        PasswordPolicy.validateNewPassword(request.getPassword());
        if (userRepository.existsByEmail(request.getEmail())) {
            throw duplicateEmail();
        }
        user account = new user();
        updateProfile(account, request);
        account.setRole(role);
        account.setPassword(passwordEncoder.encode(request.getPassword()));
        return saveProfile(account);
    }

    private user saveProfile(user account) {
        try {
            return userRepository.saveAndFlush(account);
        } catch (DataIntegrityViolationException failure) {
            if (failure.getCause() instanceof ConstraintViolationException violation
                    && "23505".equals(violation.getSQLState())
                    && !"users_pkey".equals(violation.getConstraintName())) {
                // Email is the only non-primary unique field written by this operation.
                throw duplicateEmail();
            }
            throw failure;
        }
    }

    private user findForUpdate(Long id) {
        return userRepository.findForUpdate(id).orElseThrow(UserService::userNotFound);
    }

    private static ResourceNotFoundException userNotFound() {
        return new ResourceNotFoundException("User not found");
    }

    private static EmailAlreadyExistsException duplicateEmail() {
        return new EmailAlreadyExistsException("Email address is already registered");
    }

    private void updateProfile(user account, UserRequestDto dto) {
        account.setFirstName(dto.getFirstName());
        account.setLastName(dto.getLastName());
        account.setEmail(dto.getEmail());
    }

    private UserResponseDto mapToResponseDto(user account) {
        UserResponseDto response = new UserResponseDto();
        response.setId(account.getId());
        response.setFirstName(account.getFirstName());
        response.setLastName(account.getLastName());
        response.setEmail(account.getEmail());
        return response;
    }
}
