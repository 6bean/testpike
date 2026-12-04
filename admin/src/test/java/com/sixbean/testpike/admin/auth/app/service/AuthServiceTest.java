package com.sixbean.testpike.admin.auth.app.service;

import com.sixbean.testpike.admin.core.api.dto.UserProjectInfo;

import com.sixbean.testpike.admin.auth.api.dto.CurrentUser;
import com.sixbean.testpike.admin.auth.api.dto.LoginResult;
import com.sixbean.testpike.admin.auth.api.dto.MeResult;
import com.sixbean.testpike.admin.auth.app.component.JwtTokenService;
import com.sixbean.testpike.admin.auth.app.component.RotateOutcome;
import com.sixbean.testpike.admin.auth.app.component.SessionTokenService;
import com.sixbean.testpike.admin.auth.app.component.MockUserCatalog;
import com.sixbean.testpike.admin.auth.app.service.AuthService;
import com.sixbean.testpike.admin.auth.config.AuthProperties;
import com.sixbean.testpike.admin.auth.infrastructure.remote.client.ConfigValueClient;
import com.sixbean.testpike.admin.auth.infrastructure.remote.client.MockSsoClient;
import com.sixbean.testpike.admin.notification.api.dto.NotificationCreateRequest;
import com.sixbean.testpike.admin.program.api.dto.UserProgramView;
import com.sixbean.testpike.admin.program.infrastructure.remote.client.StubCoreProgramClient;
import com.sixbean.testpike.admin.notification.infrastructure.remote.client.CoreNotificationClient;
import com.sixbean.testpike.admin.core.infrastructure.remote.client.CoreUserProjectClient;
import com.sixbean.testpike.admin.imports.api.dto.ImportResultView;
import com.sixbean.testpike.admin.project.api.dto.PageView;
import com.sixbean.testpike.admin.rbac.api.dto.RoleView;
import com.sixbean.testpike.admin.user.api.dto.UserCreateRequest;
import com.sixbean.testpike.admin.user.api.dto.UserUpdateRequest;
import com.sixbean.testpike.admin.user.api.dto.UserView;
import com.sixbean.testpike.admin.user.infrastructure.remote.client.CoreUserClient;
import com.sixbean.testpike.common.exception.BizErrorCode;


import com.sixbean.testpike.common.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;


class AuthServiceTest {

    private static final String SECRET = "test-secret-for-auth-service-test-0123456789";

    private final JwtTokenService jwt = new JwtTokenService(SECRET, 7200);
    private final TestCoreUserClient users = new TestCoreUserClient();

    private AuthService service(String mode) {
        return new AuthServiceImpl(
                new MockSsoClient("http://localhost:8081", new MockUserCatalog()),
                jwt, userProjects, users, new AuthProperties(mode),
                sessionTokens, configValues, notifications, passwordPolicy, programs);
    }

    /** MP2b boundary stand-in for the program lens (records the systemManager flag). */
    private final StubCoreProgramClient programs = new StubCoreProgramClient();

 
    private final TestCoreUserProjectClient userProjects = new TestCoreUserProjectClient();

 
    private final com.sixbean.testpike.admin.auth.app.component.PasswordPolicyService passwordPolicy =
            mock(com.sixbean.testpike.admin.auth.app.component.PasswordPolicyService.class);

    
    private final SessionTokenService sessionTokens = mock(SessionTokenService.class);
    
    private final ConfigValueClient configValues = (key, def) -> def;
    private final CoreNotificationClient notifications = mock(CoreNotificationClient.class);

    
    private static final class TestCoreUserClient implements CoreUserClient {
        @Override
        public UserView authenticate(String username, String password) {
            if ("admin".equals(username) && "Admin@12345".equals(password)) {
                return new UserView(1L, "admin", "System Admin", "admin@testpike.local", null,
                        "https://avatar.example.com/tester.png", 4, 1, 0, null, LocalDateTime.now(), LocalDateTime.now(),
                        0, null, null);
            }
            if ("tester01".equals(username) && "Tester@12345".equals(password)) {
                return new UserView(2L, "tester01", "Tester Li", null, null,
                        null, 1, 1, 0, 1L, LocalDateTime.now(), LocalDateTime.now(),
                        0, null, null);
            }
            throw new ServiceException("Incorrect username or password", BizErrorCode.UNAUTHORIZED);
        }

        @Override
        public UserView updateProfile(long userId, String displayName, String avatar) {
            String nick = displayName == null || displayName.isBlank() ? "System Admin" : displayName;
            return new UserView(userId, "admin", nick, "admin@testpike.local", null,
                    avatar, 4, 1, 0, null, LocalDateTime.now(), LocalDateTime.now(),
                    0, null, null);
        }

        @Override
        public UserView changePassword(long userId, String oldPassword, String newPassword) {
            if (!"Admin@12345".equals(oldPassword)) {
                throw new ServiceException("Old password is incorrect", BizErrorCode.VALIDATION_ERROR);
            }
            return new UserView(userId, "admin", "System Admin", "admin@testpike.local", null,
                    null, 4, 1, 0, null, LocalDateTime.now(), LocalDateTime.now(),
                    0, null, null);
        }

        @Override
        public UserView unlock(long userId) {
            throw new UnsupportedOperationException("User unlock is not exercised by this unit test");
        }

        @Override
        public com.sixbean.testpike.admin.user.api.dto.PasswordStatusView passwordStatus(long userId) {
            throw new UnsupportedOperationException("Password status lookup is not exercised by this unit test (policy verdicts ride the PasswordPolicyService mock)");
        }

        @Override
        public PageView<UserView> listUsers(String keyword, Integer role, Integer status, int page, int size,
                                            String sortBy, String sortDir) {
            throw new UnsupportedOperationException("User management is not exercised by this unit test");
        }

        @Override
        public UserView getUser(long userId) {
            if (userId == 1L) {
                return new UserView(1L, "admin", "System Admin", "admin@testpike.local", null,
                        null, 4, 1, 0, null, LocalDateTime.now(), LocalDateTime.now(),
                        0, null, null);
            }
            if (userId == 2L) {
                return new UserView(2L, "tester01", "Tester Li", null, null,
                        null, 1, 1, 0, 1L, LocalDateTime.now(), LocalDateTime.now(),
                        0, null, null);
            }
            throw new ServiceException("User not found", BizErrorCode.NOT_FOUND);
        }

        @Override
        public long createUser(UserCreateRequest request) {
            throw new UnsupportedOperationException("User management is not exercised by this unit test");
        }

        @Override
        public UserView updateUser(long userId, UserUpdateRequest request) {
            throw new UnsupportedOperationException("User management is not exercised by this unit test");
        }

        @Override
        public UserView deleteUser(long userId) {
            throw new UnsupportedOperationException("User management is not exercised by this unit test");
        }

        @Override
        public UserView resetPassword(long userId, String newPassword) {
            throw new UnsupportedOperationException("Password reset is not exercised by this unit test");
        }

        @Override
        public ImportResultView importUsers(byte[] file, String fileName) {
            throw new UnsupportedOperationException("User import is not exercised by this unit test");
        }

        @Override
        public ImportResultView retryFailedUsers(byte[] file, String fileName, List<Integer> retryRows) {
            throw new UnsupportedOperationException("User import is not exercised by this unit test");
        }

        @Override
        public byte[] userTemplate() {
            throw new UnsupportedOperationException("The user template download is not exercised by this unit test");
        }

        @Override
        public List<RoleView> roles() {
            throw new UnsupportedOperationException("User management is not exercised by this unit test");
        }
    }

    
    private static final class TestCoreUserProjectClient implements CoreUserProjectClient {
        private final java.util.Map<Long, Boolean> lastSystemManagerByUser = new java.util.HashMap<>();

        @Override
        public List<UserProjectInfo> listUserProjects(long userId, boolean systemManager) {
            lastSystemManagerByUser.put(userId, systemManager);
            if (systemManager) {
                return List.of(
                        new UserProjectInfo(10L, "Commerce Hub", "PSHOP", 2, "Project owner", "zh-CN"),
                        new UserProjectInfo(11L, "Foreign Project", "OTHER", 0, "Visible via system role", "zh-CN"));
            }
            return List.of(new UserProjectInfo(10L, "Commerce Hub", "PSHOP", 2, "Project owner", "zh-CN"));
        }
    }


    @Test
    void localLogin_issuesJwtAndMapsAdminRole() {
        LoginResult result = service("local").localLogin("admin", "Admin@12345");
        assertNotNull(result.accessToken());
        assertEquals(7200, result.expiresIn());
        assertEquals(1L, result.user().userId());
        assertEquals(List.of("ADMIN"), result.user().roles(), "numeric role 4 maps to the ADMIN principal");

        CurrentUser parsed = jwt.parse(result.accessToken());
        assertEquals(1L, parsed.userId());
        assertEquals("admin", parsed.username());
        assertEquals(List.of("ADMIN"), parsed.roles(), "JWT payload roles share the SSO-mode semantics");
    }

    @Test
    void localLogin_mapsTesterRole() {
        LoginResult result = service("local").localLogin("tester01", "Tester@12345");
        assertEquals(List.of("TESTER"), result.user().roles(), "numeric role 1 maps to the TESTER principal");
    }

    @Test
    void localLogin_wrongPasswordReturnsUnified401() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service("local").localLogin("admin", "wrong-password"));
        assertEquals(BizErrorCode.UNAUTHORIZED, ex.getCode());
        assertEquals("Incorrect username or password", ex.getMessage());
    }

    @Test
    void localLogin_unknownUserReturnsUnified401() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service("local").localLogin("ghost", "AnyPass123"));
        assertEquals(BizErrorCode.UNAUTHORIZED, ex.getCode());
    }

    @Test
    void localLogin_disabledInSsoModeNeverFallsBackToLocal() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service("sso").localLogin("admin", "Admin@12345"));
        assertEquals(BizErrorCode.NOT_FOUND, ex.getCode(), "sso mode disables /auth/login with 404 semantics");
        assertEquals("The platform is in SSO login mode; sign in through single sign-on", ex.getMessage());
    }


    @Test
    void login_disabledInLocalMode() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service("local").login("mock-tester"));
        assertEquals(BizErrorCode.NOT_FOUND, ex.getCode(), "local mode disables the SSO endpoint (mode mutex prevents bypass)");
    }

    @Test
    void authorizeUrl_disabledInLocalMode() {
        assertThrows(ServiceException.class,
                () -> service("local").authorizeUrl("http://localhost:5173/sso-callback"));
    }

    @Test
    void login_ssoModeReturnsJwtWithCorrectPayload() {
        LoginResult result = service("sso").login("mock-tester");
        assertNotNull(result.accessToken());
        assertEquals(7200, result.expiresIn());
        assertEquals(1L, result.user().userId());
 assertEquals("Tester", result.user().nickName());

        CurrentUser parsed = jwt.parse(result.accessToken());
        assertEquals(1L, parsed.userId());
        assertEquals("tester", parsed.username());
    }

    @Test
    void ssoMode_logoutNotifiesRemoteWithoutThrowing() {
        String token = service("sso").login("mock-tester01").accessToken();
        service("sso").logout(token, null);
    }


    @Test
    void me_returnsUserAndProjectList() {
        programs.userPrograms(List.of(
                new UserProgramView(7L, "Program-A", List.of(10L, 11L)),
                new UserProgramView(8L, "Program-B", List.of())));
        String token = service("local").localLogin("admin", "Admin@12345").accessToken();
        MeResult me = service("local").me(token);

        assertEquals(1L, me.user().userId());
        assertEquals(Boolean.TRUE, userProjects.lastSystemManagerByUser.get(1L),
                "ADMIN session must resolve the visible-domain lens (systemManager=true)");
        assertEquals(2, me.projects().size(), "system role sees every active project including the non-owned lens");
        assertEquals("PSHOP", me.projects().get(0).projectCode());
        assertEquals("Project owner", me.projects().get(0).roleLabel());
        assertEquals(0, me.projects().get(1).role(), "non-owned projects carry an honest role=0");
        assertEquals("Visible via system role", me.projects().get(1).roleLabel());
        // MP2b: same flag drives the program lens; snapshot passes through untouched
        assertEquals(2, me.programs().size(), "me() must carry the program lens snapshot");
        assertEquals(7L, me.programs().get(0).programId());
        assertEquals(List.of(10L, 11L), me.programs().get(0).projectIds());
        assertEquals(List.of(), me.programs().get(1).projectIds(), "empty lens stays an empty list");
        assertEquals(Boolean.TRUE, programs.lastProgramsSystemManager(),
                "ADMIN session resolves systemManager=true once from a single source");
        assertEquals(1L, programs.lastProgramsUserId());
    }

 
    @Test
    void me_regularMemberUsesMembershipScope() {
        String token = service("local").localLogin("tester01", "Tester@12345").accessToken();
        MeResult me = service("local").me(token);

        assertEquals(Boolean.FALSE, userProjects.lastSystemManagerByUser.get(2L),
                "TESTER session must resolve the membership lens (systemManager=false)");
        assertEquals(1, me.projects().size(), "regular member sees only own projects (isolation never relaxed)");
        // MP2b: member scope forwards systemManager=false to the program lens as well
        assertEquals(Boolean.FALSE, programs.lastProgramsSystemManager());
        assertEquals(List.of(), me.programs(), "user without any lens gets an honest empty snapshot");
    }

    @Test
    void me_rejectsInvalidToken() {
        assertThrows(Exception.class, () -> service("local").me("bad-token"), "an invalid token must be rejected when loading the user");
        assertThrows(Exception.class, () -> service("local").me(""), "an empty token must be rejected");
    }

    @Test
    void localMode_logoutIsIdempotentWithoutSsoNotice() {
        String token = service("local").localLogin("admin", "Admin@12345").accessToken();
        service("local").logout(token, null);
        CurrentUser parsed = jwt.parse(token);
        assertEquals(1L, parsed.userId(), "stateless JWT: logout drops the token client-side, server stays idempotent");
    }


 
    @Test
    void logout_blacklistsJtiAndDeletesRefresh() {
        when(sessionTokens.issueRefresh(1L, 7)).thenReturn("R".repeat(43));
        LoginResult login = service("local").localLogin("admin", "Admin@12345");
        assertNotNull(login.refreshToken(), "local login must return a refresh token");
        assertEquals(43, login.refreshToken().length(), "refresh is a 256-bit base64url token of 43 chars");
        verify(sessionTokens).issueRefresh(eq(1L), eq(7L));

        String jti = jwt.jtiOf(login.accessToken());
        assertNotNull(jti, "issued access tokens must carry a jti claim");
        service("local").logout(login.accessToken(), login.refreshToken());
        verify(sessionTokens).revokeJti(eq(jti), anyLong());
        verify(sessionTokens).deleteRefresh(login.refreshToken());
    }

 
    @Test
    void logout_withoutCredentialsIsIdempotent() {
        service("local").logout(null, null);
        verify(sessionTokens, never()).revokeJti(any(), anyLong());
        verify(sessionTokens, never()).deleteRefresh(any());
    }

 
    @Test
    void ssoLogin_issuesNoRefreshToken() {
        LoginResult result = service("sso").login("mock-tester");
        assertNull(result.refreshToken(), "SSO mode must not issue a refresh token");
        verify(sessionTokens, never()).issueRefresh(anyLong(), anyLong());
    }

 
    @Test
    void refresh_validRotationReturnsNewPair() {
        when(sessionTokens.rotateRefresh("valid-refresh", 7))
                .thenReturn(new RotateOutcome(1L, false));
        when(sessionTokens.issueRefresh(1L, 7)).thenReturn("new-refresh");
        LoginResult result = service("local").refresh("valid-refresh");
        assertNotNull(result.accessToken());
        assertEquals("new-refresh", result.refreshToken());
        verify(notifications, never()).create(any());
    }

 
    @Test
    void refresh_replayRevokesAllSessionsAndNotifies() {
        when(sessionTokens.rotateRefresh("replayed", 7))
                .thenReturn(new RotateOutcome(1L, true));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service("local").refresh("replayed"));
        assertEquals(BizErrorCode.UNAUTHORIZED, ex.getCode());
        assertTrue(ex.getMessage().contains("every login session"), "replay refusal states every session was revoked: " + ex.getMessage());
        // Guidance contract: refusal names the affected account and the literal retry entry
        assertTrue(ex.getMessage().contains("admin"), "refusal must name the affected account: " + ex.getMessage());
        assertTrue(ex.getMessage().contains("sign in again"), "refusal must give the literal re-login entry: " + ex.getMessage());
        var captor = org.mockito.ArgumentCaptor.forClass(NotificationCreateRequest.class);
        verify(notifications).create(captor.capture());
        assertEquals("LOGIN_SESSION_REVOKE", captor.getValue().eventType());
        assertEquals(1L, captor.getValue().userId());
    }

 
    @Test
    void refresh_forwardsStorageLayer401And503() {
        when(sessionTokens.rotateRefresh("x", 7))
                .thenThrow(new ServiceException("Session expired, please sign in again", BizErrorCode.UNAUTHORIZED));
        ServiceException ex = assertThrows(ServiceException.class, () -> service("local").refresh("x"));
        assertEquals(BizErrorCode.UNAUTHORIZED, ex.getCode());
        verify(sessionTokens, never()).revokeAllSessions(anyLong());

        when(sessionTokens.rotateRefresh("y", 7))
                .thenThrow(new ServiceException("Service is busy, please retry later", BizErrorCode.SERVICE_UNAVAILABLE));
        ServiceException ex2 = assertThrows(ServiceException.class, () -> service("local").refresh("y"));
        assertEquals(BizErrorCode.SERVICE_UNAVAILABLE, ex2.getCode());
    }

    @Test
    void refresh_profileReadFailurePointsToLogin() {
        // userId 99 is unknown to the test user client -> profile read fails -> expired-session refusal
        when(sessionTokens.rotateRefresh("stale", 7)).thenReturn(new RotateOutcome(99L, false));
        ServiceException ex = assertThrows(ServiceException.class, () -> service("local").refresh("stale"));
        assertEquals(BizErrorCode.UNAUTHORIZED, ex.getCode());
        assertTrue(ex.getMessage().contains("expired"), "refusal must state the session expiry: " + ex.getMessage());
        assertTrue(ex.getMessage().contains("sign in again"), "refusal must give the literal re-login entry: " + ex.getMessage());
        assertTrue(ex.getMessage().contains("login page"), "refusal must point at an actionable page: " + ex.getMessage());
    }

    @Test
    void requireValid_missingCredentialPointsToLogin() {
        ServiceException missing = assertThrows(ServiceException.class,
                () -> service("local").requireValid(null), "a missing credential must be rejected");
        assertEquals(BizErrorCode.UNAUTHORIZED, missing.getCode());
        assertTrue(missing.getMessage().contains("no access token"), "refusal must name the missing access credential: " + missing.getMessage());
        assertTrue(missing.getMessage().contains("sign in again"), "refusal must give the literal re-login entry: " + missing.getMessage());

        ServiceException blank = assertThrows(ServiceException.class,
                () -> service("local").requireValid("   "), "a blank credential must be rejected");
        assertTrue(blank.getMessage().contains("no access token"), "the blank branch names the missing value too: " + blank.getMessage());
    }

 
    @Test
    void changePassword_signsOutEverySession() {
        String token = service("local").localLogin("admin", "Admin@12345").accessToken();
        service("local").changePassword(token, "Admin@12345", "NewPass@98765");
        verify(sessionTokens).revokeAllSessions(1L);
    }

 
    @Test
    void ssoMode_refreshDisabled() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service("sso").refresh("whatever"));
        assertEquals(BizErrorCode.NOT_FOUND, ex.getCode());
    }

    @Test
    void authorizeUrl_buildsMockCallback() {
        String url = service("sso").authorizeUrl("http://localhost:5173/sso-callback");
        assertTrue(url.contains("code=mock-"), "authorize URL should embed the mock code: " + url);
    }


 
    @Test
    void updateProfile_reissuesTokenWithNewPayload() {
        String token = service("local").localLogin("admin", "Admin@12345").accessToken();

        LoginResult result = service("local").updateProfile(token, "NewNick-K5", "https://avatar.example.com/new.png");

        assertNotNull(result.accessToken());
        assertNotEquals(token, result.accessToken(), "profile updates must re-sign the token");
        assertEquals("NewNick-K5", result.user().nickName());
        assertEquals("https://avatar.example.com/new.png", result.user().avatar());

        CurrentUser parsed = jwt.parse(result.accessToken());
        assertEquals("NewNick-K5", parsed.nickName(), "re-signed token carries the new nickname (stable after reload)");
        assertEquals("https://avatar.example.com/new.png", parsed.avatar(), "re-signed token carries the new avatar");
    }

    
    @Test
    void updateProfile_rejectsInvalidToken() {
        assertThrows(Exception.class,
                () -> service("local").updateProfile("bad-token", "Nickname", null));
    }

 
    @Test
    void changePassword_forwards400AndSucceeds() {
        String token = service("local").localLogin("admin", "Admin@12345").accessToken();

        ServiceException wrong = assertThrows(ServiceException.class,
                () -> service("local").changePassword(token, "WrongOld!1", "NewPass!2b"));
        assertEquals(BizErrorCode.VALIDATION_ERROR, wrong.getCode(), "wrong old password stays 400 (passed through from core)");
        assertEquals("Old password is incorrect", wrong.getMessage());

        service("local").changePassword(token, "Admin@12345", "NewPass!2b");
    }
}
