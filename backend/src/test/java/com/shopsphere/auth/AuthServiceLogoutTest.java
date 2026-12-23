package com.shopsphere.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

import com.shopsphere.security.JwtService;
import com.shopsphere.user.User;
import com.shopsphere.user.UserRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

class AuthServiceLogoutTest
{
    @Test
    void logoutRevokesCurrentRefreshTokenVersion()
    {
        UserRepository users = mock(UserRepository.class);
        JwtService jwt = mock(JwtService.class);
        User user = new User();
        user.setEmail("customer@example.com");
        when(jwt.validRefresh("refresh-token")).thenReturn(true);
        when(jwt.email("refresh-token")).thenReturn(user.getEmail());
        when(jwt.tokenVersion("refresh-token")).thenReturn(0);
        when(users.findByEmailIgnoreCase(user.getEmail())).thenReturn(Optional.of(user));

        service(users, jwt).logout("refresh-token");

        assertEquals(1, user.getTokenVersion());
        verify(users).save(user);
    }

    @Test
    void logoutDoesNotRevokeNewerSessionVersion()
    {
        UserRepository users = mock(UserRepository.class);
        JwtService jwt = mock(JwtService.class);
        User user = new User();
        user.setEmail("customer@example.com");
        user.setTokenVersion(1);
        when(jwt.validRefresh("old-refresh-token")).thenReturn(true);
        when(jwt.email("old-refresh-token")).thenReturn(user.getEmail());
        when(jwt.tokenVersion("old-refresh-token")).thenReturn(0);
        when(users.findByEmailIgnoreCase(user.getEmail())).thenReturn(Optional.of(user));

        service(users, jwt).logout("old-refresh-token");

        assertEquals(1, user.getTokenVersion());
        verify(users, never()).save(any());
    }

    private AuthService service(UserRepository users, JwtService jwt)
    {
        return new AuthService(users, mock(PasswordEncoder.class), jwt,
                mock(TokenRepository.class), mock(EmailService.class));
    }
}
