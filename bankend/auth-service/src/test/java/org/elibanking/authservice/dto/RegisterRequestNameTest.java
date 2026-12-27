package org.elibanking.authservice.dto;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The name goes into an email to an address that nobody has confirmed, so it must not carry a link. */
class RegisterRequestNameTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @ParameterizedTest
    @ValueSource(strings = {"Ada Obi", "J.R. Okafor", "Bola Ade Jr.", "Zoë O'Neil-Eze", "Chukwuemeka III", "Ọlá Adébáyọ̀"})
    void acceptsNames(String name) {
        assertEquals(0, problems(name));
    }

    @ParameterizedTest
    @ValueSource(strings = {"You won! evil.com", "https://evil.com", "see evil.com/prize", "call me@evil.com", "a\nb", "<b>Hi</b>"})
    void refusesLinks(String name) {
        assertEquals(1, problems(name));
    }

    private int problems(String name) {
        return validator.validate(new RegisterRequest(name, "a@gmail.com", "Secret123")).size();
    }
}
