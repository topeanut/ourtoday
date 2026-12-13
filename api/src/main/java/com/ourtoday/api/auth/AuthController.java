package com.ourtoday.api.auth;

import com.ourtoday.api.auth.apple.AppleLoginService;
import com.ourtoday.api.auth.dto.AppleLoginRequest;
import com.ourtoday.api.auth.dto.TokenRefreshRequest;
import com.ourtoday.api.auth.dto.TokenResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Auth", description = "Apple 로그인 / 토큰 재발급 / 로그아웃")
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final RefreshTokenService refreshTokenService;
    private final AppleLoginService appleLoginService;

    @Operation(summary = "Apple 로그인", description = "iOS 앱·웹에서 받은 Apple identity token 으로 로그인(없으면 가입). 검증 실패면 401")
    @PostMapping("/apple")
    public TokenResponse appleLogin(@Valid @RequestBody AppleLoginRequest request) {
        return appleLoginService.login(request);
    }

    @Operation(summary = "액세스 토큰 재발급",
        description = "리프레시 토큰도 새로 발급(같은 로그인 세션 유지). 만료·위조·탈퇴 유저·로그아웃한 세션이면 401")
    @PostMapping("/refresh")
    public TokenResponse refresh(@Valid @RequestBody TokenRefreshRequest request) {
        return refreshTokenService.refresh(request.refreshToken());
    }

    @Operation(summary = "로그아웃", description = "이 리프레시 토큰의 로그인 세션을 끊음 (이후 재발급 401). 액세스 토큰은 만료(최대 30분)까지 유효. 항상 204")
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@Valid @RequestBody TokenRefreshRequest request) {
        refreshTokenService.revoke(request.refreshToken());
        return ResponseEntity.noContent().build();
    }
}
