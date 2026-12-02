package com.z4greed.auth.service.impl;

import com.z4greed.auth.dto.*;
import com.z4greed.auth.entity.*;
import com.z4greed.auth.enums.*;
import com.z4greed.shared.core.exception.BusinessException;
import com.z4greed.auth.repository.*;
import com.z4greed.auth.service.AuthService;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class AuthServiceImpl implements AuthService {
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtEncoder jwtEncoder;
    private final Long tokenTimeToLive;

    public AuthServiceImpl(
            UserRepository userRepository,
            RoleRepository roleRepository,
            PasswordEncoder passwordEncoder,
            JwtEncoder jwtEncoder,
            @Value("${app.jwt.ttl}") Long tokenTimeToLive) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtEncoder = jwtEncoder;
        this.tokenTimeToLive = tokenTimeToLive;
    }

    @Override
    public void register(RegisterRequestDto requestDto) {
        String email = requestDto.email();

        this.validateAvailableEmail(email);
        this.createUser(requestDto);
    }

    private void validateAvailableEmail(String email) {
        boolean emailAlreadyRegistered = this.userRepository.findByEmailIgnoreCase(email).isPresent();
        if (emailAlreadyRegistered) {
            throw new BusinessException(ErrorCodeEnum.EMAIL_ALREADY_REGISTERED);
        }
    }

    private void createUser(RegisterRequestDto requestDto) {
        RoleEntity roleEntity = this.roleRepository.findByCode("CUSTOMER").orElseThrow();
        String email = requestDto.email().toLowerCase();
        String password = requestDto.password();
        String passwordHash = this.passwordEncoder.encode(password);

        UserEntity userEntity = UserEntity.builder()
                .email(email)
                .passwordHash(passwordHash)
                .firstName(requestDto.firstName())
                .lastName(requestDto.lastName())
                .status(UserStatusEnum.ACTIVE)
                .roles(Set.of(roleEntity))
                .createdAt(LocalDateTime.now())
                .build();

        this.userRepository.save(userEntity);
    }

    @Override
    public TokenResponseDto login(LoginRequestDto requestDto) {
        String email = requestDto.email();
        String password = requestDto.password();
        UserEntity userEntity = this.findUser(email);
        this.validateCredentials(userEntity, password);
        return this.createToken(userEntity);
    }

    private UserEntity findUser(String email) {
        return this.userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new BusinessException(ErrorCodeEnum.INVALID_CREDENTIALS));
    }

    private void validateCredentials(UserEntity userEntity, String password) {
        Boolean invalidStatus = userEntity.getStatus() != UserStatusEnum.ACTIVE;
        String passwordHash = userEntity.getPasswordHash();
        Boolean invalidPassword = !this.passwordEncoder.matches(password, passwordHash);
        if (invalidStatus || invalidPassword) {
            throw new BusinessException(ErrorCodeEnum.INVALID_CREDENTIALS);
        }
    }

    private TokenResponseDto createToken(UserEntity userEntity) {
        Instant issuedAt = Instant.now();
        Instant expiresAt = issuedAt.plusSeconds(this.tokenTimeToLive);

        JwtClaimsSet claims = this.createClaims(userEntity, issuedAt, expiresAt);

        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        JwtEncoderParameters parameters = JwtEncoderParameters.from(header, claims);

        String accessToken = this.jwtEncoder.encode(parameters).getTokenValue();

        return TokenResponseDto.builder()
                .accessToken(accessToken)
                .tokenType("Bearer")
                .expiresIn(this.tokenTimeToLive)
                .build();
    }

    private JwtClaimsSet createClaims(UserEntity userEntity, Instant issuedAt, Instant expiresAt) {
        List<String> listRoleCodes = userEntity.getRoles().stream()
                .map(RoleEntity::getCode)
                .sorted()
                .toList();

        return JwtClaimsSet.builder()
                .subject(userEntity.getId().toString())
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .claim("email", userEntity.getEmail())
                .claim("roles", listRoleCodes)
                .build();
    }

}
