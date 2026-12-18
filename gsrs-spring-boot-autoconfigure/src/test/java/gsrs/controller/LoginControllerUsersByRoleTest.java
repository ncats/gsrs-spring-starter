package gsrs.controller;

import gsrs.repository.UserProfileRepository;
import gsrs.security.canManageUsers;
import ix.core.models.Role;
import ix.core.models.UserProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LoginControllerUsersByRoleTest {
    private final UserProfileRepository repository = mock(UserProfileRepository.class);
    private final LoginController controller = new LoginController();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(controller, "repository", repository);
    }

    @Test
    void groupsProfileIdsByAssignedRoleWithoutDuplicates() {
        UserProfile first = profile(2L, "Admin", "Approver", "Admin");
        UserProfile second = profile(5L, "Admin");
        UserProfile inactive = profile(8L, "Approver");
        inactive.active = false;
        UserProfile withoutRoles = profile(9L);
        when(repository.findAll()).thenReturn(List.of(first, second, inactive, withoutRoles));

        var response = controller.getUsersByRole();
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(Map.of("Admin", List.of(2, 5), "Approver", List.of(2, 8)), response.getBody());
    }

    @Test
    void returnsEmptyMapWhenNoRolesAreAssigned() {
        UserProfile withoutRoles = profile(1L);
        when(repository.findAll()).thenReturn(List.of(withoutRoles));
        var response = controller.getUsersByRole();
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(Map.of(), response.getBody());
    }

    @Test
    void rejectsIdsOutsideIntegerRange() {
        UserProfile largeId = profile((long) Integer.MAX_VALUE + 1, "Admin");
        when(repository.findAll()).thenReturn(List.of(largeId));
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, controller.getUsersByRole().getStatusCode());
    }

    @Test
    void returnsInternalServerErrorForDatabaseFailure() {
        when(repository.findAll()).thenThrow(new DataAccessResourceFailureException("Database unavailable"));
        var response = controller.getUsersByRole();
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertNotNull(response.getBody());
    }

    @Test
    void returnsOkWithEmptyMapWhenThereAreNoProfiles() {
        when(repository.findAll()).thenReturn(List.of());
        var response = controller.getUsersByRole();
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(Map.of(), response.getBody());
    }

    @Test
    void endpointRequiresManageUsers() throws Exception {
        var method = LoginController.class.getMethod("getUsersByRole");
        assertNotNull(method.getAnnotation(canManageUsers.class));
        assertArrayEquals(new String[]{"api/v1/usersbyrole"}, method.getAnnotation(GetMapping.class).value());
    }

    private UserProfile profile(long id, String... roles) {
        UserProfile profile = new UserProfile();
        profile.id = id;
        profile.setRoles(java.util.Arrays.stream(roles).map(Role::of).toList());
        return profile;
    }
}
