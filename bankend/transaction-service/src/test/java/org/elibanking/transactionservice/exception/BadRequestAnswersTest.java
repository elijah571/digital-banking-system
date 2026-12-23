package org.elibanking.transactionservice.exception;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** A bad request is a 4xx, and only our own mistake is a 500 (ERR-1). */
class BadRequestAnswersTest {

    record Form(@NotBlank String name) {
    }

    @RestController
    static class Probe {
        @PostMapping("/probe")
        String save(@RequestHeader("Idempotency-Key") String key, @Valid @RequestBody Form form) {
            return form.name();
        }

        @GetMapping("/probe")
        String page(@RequestParam int page) {
            return "page " + page;
        }

        @GetMapping("/denied")
        String denied() {
            throw new AccessDeniedException("internal detail");
        }

        @GetMapping("/broken")
        String broken() throws Exception {
            throw new Exception("secret internal detail");
        }
    }

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Probe())
            .setControllerAdvice(new GlobalExceptionHandler(new tools.jackson.databind.ObjectMapper())).build();

    @Test
    void aMistakeOfTheCallerIsA4xx() throws Exception {
        assertEquals(200, status(form("{\"name\":\"Ada\"}")));
        assertEquals(400, status(form("{\"name\":\" \"}")), "a field that is not valid");
        assertEquals(400, status(form("{not json")));
        assertEquals(400, status(form("")), "no body");
        assertEquals(400, status(post("/probe").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Ada\"}")), "no Idempotency-Key");
        assertEquals(415, status(post("/probe").header("Idempotency-Key", "k").contentType(MediaType.TEXT_PLAIN).content("x")));
        assertEquals(400, status(get("/probe")), "a missing parameter");
        assertEquals(400, status(get("/probe?page=abc")), "a parameter of the wrong type");
        assertEquals(405, status(delete("/probe")));
        assertEquals(403, status(get("/denied")));
    }

    @Test
    void ourOwnMistakeIsA500WithoutDetails() throws Exception {
        MockHttpServletResponse response = mvc.perform(get("/broken")).andReturn().getResponse();
        assertEquals(500, response.getStatus());
        assertFalse(response.getContentAsString().contains("secret"), response.getContentAsString());
    }

    private static RequestBuilder form(String body) {
        return post("/probe").header("Idempotency-Key", "k").contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private int status(RequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse().getStatus();
    }
}
