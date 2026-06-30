package com.example.devopsdemo.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class GreetingServiceTest {

    private final GreetingService service = new GreetingService();

    @Test
    void returnsGreetingForValidName() {
        String result = service.getGreeting("Azure");
        assertEquals("Hello, Azure! Welcome to your first Azure DevOps pipeline.", result);
    }

    @Test
    void throwsExceptionForBlankName() {
        assertThrows(IllegalArgumentException.class, () -> service.getGreeting(" "));
    }
}
