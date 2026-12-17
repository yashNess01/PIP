package com.company.catalogsync.exception;

import com.company.catalogsync.dto.request.ApiClientCreateRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DisplayName("Request errors name the wrong field, the value sent and why, and are logged")
@ExtendWith(OutputCaptureExtension.class)
class GlobalExceptionHandlerTest {

    private MockMvc mvc;

    @RestController
    static class Probe {
        @PostMapping("/probe/clients")
        String create(@Valid @RequestBody ApiClientCreateRequest r) {
            return "ok";
        }

        @GetMapping("/probe/page")
        String page(@RequestParam @Max(500) Integer size, @RequestParam(required = false) com.company.catalogsync.enums.Role role) {
            return "ok";
        }
    }

    @BeforeEach
    void setUp() {
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mvc = MockMvcBuilders.standaloneSetup(new Probe()).setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(validator).build();
    }

    @Test
    void invalidBodyFieldIsNamedWithValueAndReadableMessageAndLogged(CapturedOutput log) throws Exception {
        mvc.perform(post("/probe/clients").contentType("application/json")
                        .content("{\"clientId\":\"YOUSTA-local\",\"name\":\"YOUSTA\",\"role\":\"PARTNER\",\"partnerCode\":\"YOUSTA\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("clientId"))
                .andExpect(jsonPath("$.errors[0].rejectedValue").value("YOUSTA-local"))
                .andExpect(jsonPath("$.errors[0].message").value(
                        "must be 3-100 characters: lowercase letters a-z, digits 0-9 and hyphens (for example yousta-local)"))
                .andExpect(jsonPath("$.detail").value("clientId: must be 3-100 characters: lowercase letters a-z, digits 0-9 "
                        + "and hyphens (for example yousta-local) (sent \"YOUSTA-local\")"));
        assertThat(log.getOut()).contains("WARN").contains("Request rejected: POST /probe/clients -> 400 VALIDATION_FAILED: clientId:");
    }

    @Test
    void everyWrongFieldIsListed() throws Exception {
        mvc.perform(post("/probe/clients").contentType("application/json").content("{\"clientId\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(3))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("role: is required: ADMIN, OPERATOR, VIEWER or PARTNER")));
    }

    @Test
    void unknownEnumValueListsTheAllowedValues() throws Exception {
        mvc.perform(post("/probe/clients").contentType("application/json").content("{\"clientId\":\"yousta-local\",\"role\":\"PARTNERX\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("role"))
                .andExpect(jsonPath("$.errors[0].rejectedValue").value("PARTNERX"))
                .andExpect(jsonPath("$.errors[0].message").value("must be one of ADMIN, OPERATOR, VIEWER, PARTNER"));
    }

    @Test
    void wrongTypeInTheBodyNamesTheField() throws Exception {
        mvc.perform(post("/probe/clients").contentType("application/json")
                        .content("{\"clientId\":\"yousta-local\",\"role\":\"PARTNER\",\"expiresAt\":\"tomorrow\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("expiresAt"))
                .andExpect(jsonPath("$.errors[0].message").value(org.hamcrest.Matchers.startsWith("must be an ISO-8601 timestamp")));
    }

    @Test
    void malformedJsonSaysWhere() throws Exception {
        mvc.perform(post("/probe/clients").contentType("application/json").content("{\"clientId\":\"yousta-local\","))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_JSON"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("not valid JSON at line 1")));
        mvc.perform(post("/probe/clients").contentType("application/json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("The request body is missing; send a JSON object"));
    }

    @Test
    void queryParametersAreNamedToo() throws Exception {
        mvc.perform(get("/probe/page").param("size", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("size"))
                .andExpect(jsonPath("$.errors[0].message").value("must be a whole number"));
        mvc.perform(get("/probe/page").param("size", "900"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("size"))
                .andExpect(jsonPath("$.errors[0].rejectedValue").value("900"));
        mvc.perform(get("/probe/page"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("size"))
                .andExpect(jsonPath("$.errors[0].message").value(org.hamcrest.Matchers.startsWith("is required")));
        mvc.perform(get("/probe/page").param("size", "10").param("role", "BOSS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value("must be one of ADMIN, OPERATOR, VIEWER, PARTNER"));
    }

    @Test
    void frameworkErrorsUseTheSameFormat() throws Exception {
        mvc.perform(put("/probe/clients").contentType("application/json").content("{}"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
        mvc.perform(post("/probe/clients").contentType("text/plain").content("x"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }
}
