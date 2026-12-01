package com.tidewise.web;

import com.tidewise.common.ApiException;
import com.tidewise.service.UssdService;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** An error in a USSD menu must end the session politely, never show a broken screen (29 Nov demo-hardening note). */
class UssdControllerSafetyTest {

    final UssdService ussd = mock(UssdService.class);
    final UssdController controller = new UssdController(ussd);

    @Test
    void anUnexpectedErrorEndsWithAShortSorryScreen() {
        when(ussd.handle(any(), any())).thenThrow(new IllegalStateException("database is down"));
        String screen = controller.handle("s1", "*384*7788#", "+233241000101", "4*1234");
        assertThat(screen).isEqualTo(UssdController.SORRY).startsWith("END ");
        assertThat(screen).doesNotContain("database").doesNotContain("1234");
        assertThat(screen.length()).isLessThanOrEqualTo(182);   // the USSD screen limit
    }

    @Test
    void aBusinessErrorShowsItsSafeMessageAndEnds() {
        when(ussd.handle(any(), any())).thenThrow(ApiException.tooMany("Too many attempts. Try again in 15 minutes."));
        assertThat(controller.handle("s1", "*384*7788#", "+233241000101", "4"))
                .isEqualTo("END Too many attempts. Try again in 15 minutes.");
    }

    @Test
    void aNormalScreenPassesThroughUnchanged() {
        when(ussd.handle(any(), any())).thenReturn("CON TideWise Susu - Fatima\n1. My savings");
        assertThat(controller.handle("s1", "*384*7788#", "+233241000101", "")).isEqualTo("CON TideWise Susu - Fatima\n1. My savings");
    }
}
