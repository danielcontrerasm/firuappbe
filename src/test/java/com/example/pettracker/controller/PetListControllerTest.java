package com.example.pettracker.controller;

import com.example.pettracker.service.HttpRequestMetricsService;
import com.example.pettracker.service.PetListService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(OutputCaptureExtension.class)
class PetListControllerTest {
    @Test
    void dashboardGeofenceFailureHidesDatabaseDetails(CapturedOutput output) throws Exception {
        PetListService lists = mock(PetListService.class);
        when(lists.dashboardGeofences(null)).thenThrow(new DataAccessResourceFailureException("sensitive-query"));
        var mvc = MockMvcBuilders.standaloneSetup(new DashboardGeofenceController(lists))
                .addFilters(new HttpRequestMetricsService()).build();
        mvc.perform(get("/api/geofences/dashboard?extra=private-value"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value("Unable to load pet data"));
        assertThat(output.getAll()).contains("pet_list path=/api/geofences/dashboard compact=false status=500 elapsedMs=")
                .doesNotContain("private-value", "sensitive-query");
    }

    @Test
    void failureLogsDurationAndStatusWithoutSqlOrQueryString(CapturedOutput output) throws Exception {
        PetListService lists = mock(PetListService.class);
        when(lists.points(null)).thenThrow(new DataAccessResourceFailureException("sensitive-query"));
        var mvc = MockMvcBuilders.standaloneSetup(new PetListController(lists))
                .addFilters(new HttpRequestMetricsService()).build();
        mvc.perform(get("/api/pets/locations?view=compact&extra=private-value"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value("Unable to load pet data"));
        assertThat(output.getAll()).contains("pet_list path=/api/pets/locations compact=true status=500 elapsedMs=")
                .doesNotContain("private-value", "sensitive-query");
    }
}
